"""Release smoke (PFT-H3c; plan slice H, HD12): does a signed release APK install, start and open its database?

    python3 -I tools/release/smoke.py --apk <path> --serial emulator-5554

Standard library only. Everything a tool or the device prints is untrusted: it is parsed strictly, never put into a
command, and anything missing or unreadable is a failure. Device commands run only when this is invoked by hand.
"""
import argparse
import os
import re
import secrets
import subprocess
import sys
import time
from collections import namedtuple
from pathlib import Path

PACKAGE = "dev.imagh.pft"
ACTIVITY = f"{PACKAGE}.app.MainActivity"
COMPONENT = f"{PACKAGE}/{ACTIVITY}"
PIN_PATH = Path(__file__).resolve().parents[2] / "config" / "release" / "signing-cert-sha256.txt"
FATAL_MARKERS = (
    "FATAL EXCEPTION",
    "ClassNotFoundException",
    "NoSuchMethodError",
    "NoSuchFieldError",
    "UnsatisfiedLinkError",
)
WAIT_SECONDS = 6
MARK_TAG = "pftsmoke"

SERIAL = re.compile(r"[A-Za-z0-9][A-Za-z0-9._:-]{0,63}")
# `logcat -v threadtime`: date, time, pid, tid, level, tag padded to a width, message.
LOG_LINE = re.compile(r"\d\d-\d\d \d\d:\d\d:\d\d\.\d{3} +(\d{1,7}) +\d{1,7} [VDIWEFA] (.*?) *: (.*)")
PROCESS_START = re.compile(rf"Start proc (\d{{1,7}}):{re.escape(PACKAGE)}/")
WINDOW_HEADER = re.compile(r"  Window #\d+ Window\{[0-9a-f]+ u\d+ (.*)\}:")
WINDOW_PACKAGE = re.compile(r"    mOwnerUid=\d+ .*\bpackage=(\S+) ")
# Exactly the depth of `mAttrs`' own flags: nested layout params are indented further.
WINDOW_FLAGS = re.compile(r" {6}(fl=.*)")
CERT_PHRASE = "certificate SHA-256 digest"
SIGNER_LINE = re.compile(r"Signer #1 certificate SHA-256 digest: ([0-9a-f]{64})")
PIN_TEXT = re.compile(rb"([0-9a-f]{64})\n?")

LogReport = namedtuple("LogReport", "started fatal opened")
Tools = namedtuple("Tools", "adb apksigner aapt2")


class SmokeFailure(Exception):
    """A check that did not pass. The message is fixed text and validated values, never raw tool output."""


def lines_of(text):
    """Splits on newlines only: `str.splitlines` also splits on characters a log message may contain, which would
    let a message pose as a line of its own."""
    return [line.rstrip("\r") for line in text.split("\n")]


def printable(line):
    """A line of device output made safe for a terminal."""
    return "".join(c if c.isprintable() else "?" for c in line)[:300]


def parse_logcat(text, nonce):
    """What this run's processes of the app logged after the line `nonce` marks. Fails without that line."""
    started, fatal, opened = [], [], []
    marked = False
    for line in lines_of(text):
        match = LOG_LINE.fullmatch(line)
        if not match:
            continue
        pid, tag, message = int(match[1]), match[2], match[3]
        if not marked:
            marked = tag == MARK_TAG and message == nonce
            continue
        start = PROCESS_START.match(message) if tag == "ActivityManager" else None
        if start:
            started.append(int(start[1]))
        elif pid in started:
            if any(marker in message for marker in FATAL_MARKERS):
                fatal.append(line)
            if tag == "pft" and message.split(" ", 1)[0] == "db_opened":
                opened.append(line)
    if not marked:
        raise SmokeFailure("logcat does not hold this run's marker line, so it cannot be trusted")
    return LogReport(tuple(started), tuple(fatal), tuple(opened))


def log_failures(report, running):
    """Why the log and the `running` pids do not show one healthy start."""
    failures = []
    if not report.started:
        failures.append("logcat shows no process start for the app")
    elif len(report.started) > 1:
        failures.append("the app process started more than once (it died and came back)")
    if not running:
        failures.append(f"the app is not running {WAIT_SECONDS} s after the start")
    elif report.started and tuple(running) != report.started[-1:]:
        failures.append("the running process is not the one this run started")
    if report.fatal:
        failures.append(f"fatal marker in the app's log ({len(report.fatal)} lines)")
    if len(report.opened) != 1:
        failures.append(f"expected exactly one db_opened, found {len(report.opened)}")
    return failures


def parse_pidof(code, out):
    """The pids `pidof` printed; none when it says so by exiting 1 in silence."""
    text = out.strip()
    if code == 1 and not text:
        return ()
    if code == 0 and re.fullmatch(r"\d{1,7}( \d{1,7})*", text):
        return tuple(int(pid) for pid in text.split(" "))
    raise SmokeFailure("pidof failed or printed something that is not a list of pids")


def check_windows(text):
    """The flag lines of the app's activity windows in `dumpsys window windows`, and why they do not show
    FLAG_SECURE."""
    windows = []
    current = None
    for line in lines_of(text):
        header = WINDOW_HEADER.fullmatch(line)
        if header:
            current = {"title": header[1], "package": None, "flags": []}
            windows.append(current)
            continue
        if current is None:
            continue
        package = WINDOW_PACKAGE.match(line)
        if package:
            current["package"] = package[1]
        flags = WINDOW_FLAGS.fullmatch(line)
        if flags:
            current["flags"].append(flags[1])
    ours = [w for w in windows if w["title"] == COMPONENT and w["package"] == PACKAGE]
    if not ours:
        return [], ["dumpsys shows no window of the app's activity"]
    lines = [flags for w in ours for flags in w["flags"]]
    if all(len(w["flags"]) == 1 and "SECURE" in w["flags"][0][3:].split() for w in ours):
        return lines, []
    return lines, ["FLAG_SECURE is not set on the app's window"]


def parse_signer_digest(text):
    """The certificate SHA-256 of the one signer in `apksigner verify --print-certs` output."""
    found = [line for line in lines_of(text) if CERT_PHRASE in line]
    match = SIGNER_LINE.fullmatch(found[0]) if len(found) == 1 else None
    if not match:
        raise SmokeFailure("apksigner did not report exactly one signer with a SHA-256 certificate digest")
    return match[1]


def read_pin(path):
    """The pinned digest, or None when there is no pin file. A file that is there but is not a pin fails."""
    if not os.path.lexists(path):
        return None
    try:
        match = PIN_TEXT.fullmatch(Path(path).read_bytes())
    except OSError:
        match = None
    if not match:
        raise SmokeFailure("the certificate pin file is not one line of 64 lowercase hex characters")
    return match[1].decode("ascii")


def check_certificate(digest, pin):
    """A warning when there is no pin; fails when `digest` is not the pinned certificate."""
    if pin is None:
        return f"WARNING: no certificate pin yet, so any signing key passes. Certificate SHA-256: {digest}"
    if digest != pin:
        raise SmokeFailure(f"the APK's certificate is not the pinned one. Certificate SHA-256: {digest}")
    return None


def find_tools(env, home):
    """adb from the SDK, and apksigner and aapt2 from its newest build-tools."""
    roots = [env.get("ANDROID_HOME"), env.get("ANDROID_SDK_ROOT"), home / "Library/Android/sdk", home / "Android/Sdk"]
    for root in (Path(r) for r in roots if r):
        versions = sorted(
            (p for p in root.glob("build-tools/*") if re.fullmatch(r"\d+(\.\d+)*", p.name)),
            key=lambda p: tuple(int(part) for part in p.name.split(".")),
        )
        if not versions:
            continue
        tools = Tools(root / "platform-tools/adb", versions[-1] / "apksigner", versions[-1] / "aapt2")
        if all(tool.is_file() for tool in tools):
            return Tools(*(str(tool) for tool in tools))
    raise SmokeFailure("no Android SDK with platform-tools and build-tools found; set ANDROID_HOME")


def run(argv, timeout=30):
    """(exit code, stdout) of one command, run without a shell. A command that hangs or cannot start fails."""
    name = Path(argv[0]).name
    try:
        done = subprocess.run(argv, capture_output=True, timeout=timeout, check=False)
    except subprocess.TimeoutExpired:
        raise SmokeFailure(f"{name} timed out") from None
    except OSError:
        raise SmokeFailure(f"{name} could not be run") from None
    return done.returncode, done.stdout.decode("utf-8", errors="replace")


def succeed(argv, what, timeout=30):
    """The stdout of a command that must exit 0."""
    code, out = run(argv, timeout)
    if code != 0:
        raise SmokeFailure(f"{what} failed (exit {code})")
    return out


def check_apk(apk, tools, pin_path):
    """Refuses an APK before it reaches the device: another app, a broken signature or another certificate."""
    # Another package would install beside the app, and the checks below would pass on the old install.
    if succeed([tools.aapt2, "dump", "packagename", apk], "reading the APK's package").strip() != PACKAGE:
        raise SmokeFailure(f"the APK is not {PACKAGE}")
    signature = succeed([tools.apksigner, "verify", "--print-certs", apk], "verifying the APK signature", timeout=60)
    warning = check_certificate(parse_signer_digest(signature), read_pin(pin_path))
    print(warning or "certificate: matches the pin")


def install_and_start(apk, adb):
    """Installs the APK and starts it cold, with the log empty but for this run's marker. Returns the marker."""
    installed = succeed([*adb, "install", "-r", apk], "adb install", timeout=180)
    if "Success" not in lines_of(installed):
        code = re.search(r"INSTALL_[A-Z_]+", installed)
        raise SmokeFailure(f"adb install did not succeed ({code[0] if code else 'no Success line'})")
    succeed([*adb, "shell", "am", "force-stop", PACKAGE], "stopping the app")
    if parse_pidof(*run([*adb, "shell", "pidof", PACKAGE])):
        raise SmokeFailure("the app is still running after force-stop")
    succeed([*adb, "logcat", "-c"], "clearing logcat")
    nonce = f"{MARK_TAG}-{secrets.token_hex(8)}"
    succeed([*adb, "shell", "log", "-t", MARK_TAG, nonce], "marking logcat")
    started = lines_of(succeed([*adb, "shell", "am", "start", "-n", COMPONENT], "am start"))
    refused = any(line.startswith(("Error", "Warning: Activity not started")) for line in started)
    if refused or not any(line.startswith("Starting: ") for line in started):
        raise SmokeFailure("am start did not start the activity")
    return nonce


def inspect(adb, nonce):
    """Prints the evidence from a started app and returns what is wrong with it."""
    running = parse_pidof(*run([*adb, "shell", "pidof", PACKAGE]))
    logcat = succeed([*adb, "logcat", "-d", "-v", "threadtime", "-b", "main,system,crash"], "reading logcat", 60)
    report = parse_logcat(logcat, nonce)
    for line in (*report.fatal, *report.opened):
        print(printable(line))
    dump = succeed([*adb, "shell", "dumpsys", "window", "windows"], "dumpsys window")
    flags, window_failures = check_windows(dump)
    for line in flags:
        print(printable(line))
    return log_failures(report, running) + window_failures


def main(argv=None, env=os.environ, sleep=time.sleep):
    """Runs the smoke and returns the exit code: 0 passed, 1 failed (argparse exits 2 on missing arguments)."""
    parser = argparse.ArgumentParser(description="Smoke-test a signed release APK on a device or emulator.")
    parser.add_argument("--apk", required=True)
    parser.add_argument("--serial", required=True, help="adb serial, for example emulator-5554")
    args = parser.parse_args(argv)
    try:
        if not SERIAL.fullmatch(args.serial):
            raise SmokeFailure("--serial is not a device serial")
        # Absolute, so a file name can never be read as an option.
        apk = str(Path(args.apk).resolve())
        if not Path(apk).is_file():
            raise SmokeFailure("--apk is not a file")
        tools = find_tools(env, Path.home())
        check_apk(apk, tools, PIN_PATH)
        adb = [tools.adb, "-s", args.serial]
        nonce = install_and_start(apk, adb)
        sleep(WAIT_SECONDS)
        failures = inspect(adb, nonce)
    except SmokeFailure as failure:
        failures = [str(failure)]
    for failure in failures:
        print(f"FAIL: {failure}")
    print("SMOKE FAILED" if failures else "SMOKE PASSED")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
