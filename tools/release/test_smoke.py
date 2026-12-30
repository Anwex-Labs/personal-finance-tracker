"""Tests for smoke.py. Run: python3 -I -m unittest discover -s tools/release

No device and no SDK: the fixtures are lines trimmed from real `apksigner`, `adb logcat`, `dumpsys window` and `am`
output (API 35 emulator, debug build; the certificate digest is replaced), and `FakeDevice` stands in for the tools.
"""
import ast
import contextlib
import io
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import smoke  # noqa: E402

DIGEST = "0123456789abcdef" * 4
OTHER_DIGEST = DIGEST[:-1] + "0"

APKSIGNER = f"""Signer #1 certificate DN: C=US, O=Android, CN=Android Debug
Signer #1 certificate SHA-256 digest: {DIGEST}
Signer #1 certificate SHA-1 digest: 4b0f99577c7758dfb5016bd4b2907f7c3484283e
Signer #1 certificate MD5 digest: c2d54fb6b89d83002c7ce04846d9f5ac
"""

NONCE = "pftsmoke-0123456789abcdef"
MARKER = f"12-30 05:12:12.971  3617  3617 I pftsmoke: {NONCE}"
START = (
    "12-30 05:12:13.010   572   609 I ActivityManager: Start proc 3624:dev.imagh.pft/u0a207 for "
    "next-top-activity {dev.imagh.pft/dev.imagh.pft.app.MainActivity}"
)
OPENED = "12-30 05:12:14.370  3624  3644 I pft     : db_opened schema=11 ms=748"
FATAL = "12-30 05:12:23.721  3624  3624 E AndroidRuntime: FATAL EXCEPTION: main"
FATAL_PROCESS = "12-30 05:12:23.721  3624  3624 E AndroidRuntime: Process: dev.imagh.pft, PID: 3624"
FATAL_CAUSE = (
    "12-30 05:12:23.721  3624  3624 E AndroidRuntime: "
    "android.app.RemoteServiceException$CrashedByAdbException: shell-induced crash"
)


def log(*lines):
    return "\n".join(("--------- beginning of main", *lines, ""))


def line(msg, pid=3624, tag="AndroidRuntime", level="E"):
    return f"12-30 05:12:15.000  {pid}  {pid} {level} {tag}: {msg}"


def window(number, title, package, flags):
    return f"""  Window #{number} Window{{9676986 u0 {title}}}:
    mDisplayId=0 rootTaskId=12 mSession=Session{{bdf1a6b 3624:u0a10207}} mClient=android.os.BinderProxy@5f84a61
    mOwnerUid=10207 showForAllUsers=false package={package} appop=NONE
    mAttrs={{(0,0)(fillxfill) sim={{adjust=pan forwardNavigation}} ty=BASE_APPLICATION wanim=0x1030309
      fl={flags}
      pfl=NO_MOVE_ANIMATION EDGE_TO_EDGE_ENFORCED FORCE_DRAW_STATUS_BAR_BACKGROUND FIT_INSETS_CONTROLLED
      bhv=DEFAULT}}
    Requested w=1080 h=2400 mLayoutSeq=88
    isOnScreen=true
"""


APP_TITLE = "dev.imagh.pft/dev.imagh.pft.app.MainActivity"
LAUNCHER = "com.google.android.apps.nexuslauncher"
SECURE_FLAGS = "LAYOUT_IN_SCREEN SECURE LAYOUT_INSET_DECOR SPLIT_TOUCH HARDWARE_ACCELERATED"
OPEN_FLAGS = "LAYOUT_IN_SCREEN LAYOUT_INSET_DECOR SHOW_WALLPAPER SPLIT_TOUCH HARDWARE_ACCELERATED"


def dumpsys(*windows):
    return "WINDOW MANAGER WINDOWS (dumpsys window windows)\n" + "".join(windows) + "  mSystemBooted=true\n"


APP_WINDOW = window(7, APP_TITLE, "dev.imagh.pft", SECURE_FLAGS)
LAUNCHER_WINDOW = window(8, f"{LAUNCHER}/{LAUNCHER}.NexusLauncherActivity", LAUNCHER, OPEN_FLAGS)
DUMPSYS = dumpsys(APP_WINDOW, LAUNCHER_WINDOW)


class LogcatTest(unittest.TestCase):
    def failures(self, *lines, running=(3624,)):
        return smoke.log_failures(smoke.parse_logcat(log(MARKER, *lines), NONCE), running)

    def test_a_clean_start_passes(self):
        report = smoke.parse_logcat(log(MARKER, START, OPENED), NONCE)
        self.assertEqual((3624,), report.started)
        self.assertEqual((), report.fatal)
        self.assertEqual((OPENED,), report.opened)
        self.assertEqual([], smoke.log_failures(report, (3624,)))

    def test_finds_each_fatal_marker_from_the_started_process(self):
        for marker in (
            "FATAL EXCEPTION",
            "ClassNotFoundException",
            "NoSuchMethodError",
            "NoSuchFieldError",
            "UnsatisfiedLinkError",
        ):
            with self.subTest(marker):
                bad = line(f"java.lang.{marker}: x")
                report = smoke.parse_logcat(log(MARKER, START, OPENED, bad), NONCE)
                self.assertEqual((bad,), report.fatal)
                self.assertIn("fatal", " ".join(smoke.log_failures(report, (3624,))))

    def test_ignores_fatal_markers_and_db_opened_of_other_processes(self):
        report = smoke.parse_logcat(
            log(
                MARKER,
                START,
                OPENED,
                line("FATAL EXCEPTION: main", pid=999),
                line("db_opened schema=11 ms=1", pid=999, tag="pft     ", level="I"),
            ),
            NONCE,
        )
        self.assertEqual((), report.fatal)
        self.assertEqual((OPENED,), report.opened)

    def test_a_process_of_another_package_is_not_the_app(self):
        other = START.replace("dev.imagh.pft/u0a207", "dev.imagh.pft.test/u0a208")
        self.assertEqual((), smoke.parse_logcat(log(MARKER, other), NONCE).started)

    def test_only_the_activity_manager_can_report_a_process_start(self):
        forged = START.replace("I ActivityManager:", "I OtherApp:")
        self.assertEqual((), smoke.parse_logcat(log(MARKER, forged), NONCE).started)

    def test_lines_before_the_marker_are_stale(self):
        report = smoke.parse_logcat(log(START, OPENED, FATAL, MARKER), NONCE)
        self.assertEqual(((), (), ()), (report.started, report.fatal, report.opened))

    def test_a_dump_without_the_marker_fails(self):
        with self.assertRaisesRegex(smoke.SmokeFailure, "marker"):
            smoke.parse_logcat(log(START, OPENED), NONCE)

    def test_requires_db_opened(self):
        self.assertIn("db_opened", " ".join(self.failures(START)))

    def test_requires_db_opened_exactly_once(self):
        self.assertIn("db_opened", " ".join(self.failures(START, OPENED, OPENED)))

    def test_db_opened_is_the_apps_event_and_nothing_like_it(self):
        for near in (
            OPENED.replace("db_opened ", "db_opened_late "),
            OPENED.replace("I pft     :", "I pftx    :"),
            OPENED.replace("db_opened schema", "saw db_opened schema"),
        ):
            with self.subTest(near):
                self.assertEqual((), smoke.parse_logcat(log(MARKER, START, near), NONCE).opened)

    def test_a_carriage_return_cannot_forge_a_line(self):
        sneaky = line(f"text\r{OPENED}", pid=999, tag="Other")
        self.assertEqual((), smoke.parse_logcat(log(MARKER, START, sneaky), NONCE).opened)

    def test_a_dead_process_fails_and_its_crash_is_still_reported(self):
        report = smoke.parse_logcat(log(MARKER, START, OPENED, FATAL, FATAL_PROCESS, FATAL_CAUSE), NONCE)
        self.assertEqual((FATAL,), report.fatal)
        joined = " ".join(smoke.log_failures(report, ()))
        self.assertIn("not running", joined)
        self.assertIn("fatal", joined)

    def test_a_running_process_that_this_run_did_not_start_fails(self):
        self.assertIn("not the one", " ".join(self.failures(START, OPENED, running=(111,))))

    def test_a_restarted_app_fails(self):
        again = START.replace("Start proc 3624:", "Start proc 3700:")
        self.assertIn("more than once", " ".join(self.failures(START, OPENED, again)))

    def test_no_process_start_fails(self):
        self.assertIn("no process start", " ".join(self.failures(OPENED)))


class PidofTest(unittest.TestCase):
    def test_reads_the_pids(self):
        self.assertEqual((3624,), smoke.parse_pidof(0, "3624\n"))
        self.assertEqual((3624, 12), smoke.parse_pidof(0, "3624 12\r\n"))

    def test_exit_1_with_no_output_means_not_running(self):
        self.assertEqual((), smoke.parse_pidof(1, ""))

    def test_anything_else_fails(self):
        for code, out in ((0, ""), (0, "3624; reboot"), (1, "3624"), (2, ""), (255, "error: device offline")):
            with self.subTest(code=code, out=out), self.assertRaises(smoke.SmokeFailure):
                smoke.parse_pidof(code, out)


class WindowTest(unittest.TestCase):
    def test_secure_on_the_apps_window_passes(self):
        lines, failures = smoke.check_windows(DUMPSYS)
        self.assertEqual(([f"fl={SECURE_FLAGS}"], []), (lines, failures))

    def test_secure_on_another_apps_window_does_not_count(self):
        dump = dumpsys(
            window(7, APP_TITLE, "dev.imagh.pft", OPEN_FLAGS),
            window(8, f"{LAUNCHER}/Home", LAUNCHER, SECURE_FLAGS),
        )
        self.assertIn("FLAG_SECURE", " ".join(smoke.check_windows(dump)[1]))

    def test_secure_must_be_a_whole_flag(self):
        dump = dumpsys(window(7, APP_TITLE, "dev.imagh.pft", "LAYOUT_IN_SCREEN NOT_SECURE SECURE_X"))
        self.assertTrue(smoke.check_windows(dump)[1])

    def test_every_window_of_the_activity_must_be_secure(self):
        dump = dumpsys(APP_WINDOW, window(9, APP_TITLE, "dev.imagh.pft", OPEN_FLAGS))
        self.assertTrue(smoke.check_windows(dump)[1])

    def test_only_the_windows_own_attributes_count(self):
        nested = window(7, APP_TITLE, "dev.imagh.pft", OPEN_FLAGS) + f"          fl={SECURE_FLAGS}\n"
        self.assertTrue(smoke.check_windows(dumpsys(nested))[1])

    def test_nested_layout_params_do_not_unsettle_a_secure_window(self):
        nested = APP_WINDOW + "          fl=NOT_FOCUSABLE SPLIT_TOUCH\n"
        self.assertEqual([], smoke.check_windows(dumpsys(nested))[1])

    def test_another_window_of_the_app_cannot_stand_in_for_the_activity(self):
        splash = window(3, "Splash Screen dev.imagh.pft", "dev.imagh.pft", SECURE_FLAGS)
        self.assertIn("no window", " ".join(smoke.check_windows(dumpsys(splash))[1]))

    def test_no_window_of_the_app_fails(self):
        for dump in ("", dumpsys(LAUNCHER_WINDOW), dumpsys(window(7, APP_TITLE, LAUNCHER, SECURE_FLAGS))):
            with self.subTest(dump[:80]):
                self.assertIn("no window", " ".join(smoke.check_windows(dump)[1]))

    def test_a_window_with_no_readable_flags_fails(self):
        dump = dumpsys(APP_WINDOW.replace("      fl=", "      flags="))
        self.assertTrue(smoke.check_windows(dump)[1])


class CertificateTest(unittest.TestCase):
    def test_reads_the_sha256_digest(self):
        self.assertEqual(DIGEST, smoke.parse_signer_digest(APKSIGNER))

    def test_output_without_one_well_formed_digest_fails(self):
        second = f"Signer #2 certificate SHA-256 digest: {OTHER_DIGEST}\n"
        for name, text in (
            ("empty", ""),
            ("no digest", "Signer #1 certificate DN: CN=Android Debug\n"),
            ("short", APKSIGNER.replace(DIGEST, DIGEST[:-2])),
            ("long", APKSIGNER.replace(DIGEST, DIGEST + "00")),
            ("prefixed", APKSIGNER.replace("Signer #1 certificate SHA", "Old Signer #1 certificate SHA")),
            ("two signers", APKSIGNER + second),
            ("another shape", APKSIGNER + f"Source Stamp Signer certificate SHA-256 digest: {DIGEST}\n"),
        ):
            with self.subTest(name), self.assertRaises(smoke.SmokeFailure):
                smoke.parse_signer_digest(text)

    def test_the_pin_passes_on_equal_values_and_fails_on_a_different_one(self):
        self.assertIsNone(smoke.check_certificate(DIGEST, DIGEST))
        with self.assertRaisesRegex(smoke.SmokeFailure, "pin"):
            smoke.check_certificate(DIGEST, OTHER_DIGEST)

    def test_no_pin_warns_and_does_not_fail(self):
        warning = smoke.check_certificate(DIGEST, None)
        self.assertIn("WARNING", warning)
        self.assertIn(DIGEST, warning)


class PinFileTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.path = Path(folder.name) / "pin.txt"

    def test_an_absent_file_is_no_pin(self):
        self.assertIsNone(smoke.read_pin(self.path))

    def test_one_line_of_64_lowercase_hex_is_the_pin(self):
        for text in (DIGEST, DIGEST + "\n"):
            self.path.write_text(text)
            self.assertEqual(DIGEST, smoke.read_pin(self.path))

    def test_a_present_file_of_any_other_shape_fails(self):
        for name, data in (
            ("empty", b""),
            ("upper case", DIGEST.upper().encode()),
            ("colons", ":".join(["ab"] * 32).encode()),
            ("labelled", f"SHA-256: {DIGEST}\n".encode()),
            ("two lines", f"{DIGEST}\n{OTHER_DIGEST}\n".encode()),
            ("too long", (DIGEST + "0\n").encode()),
            ("binary", b"\xff" * 64),
        ):
            with self.subTest(name), self.assertRaises(smoke.SmokeFailure):
                self.path.write_bytes(data)
                smoke.read_pin(self.path)

    def test_a_directory_or_a_dangling_link_fails(self):
        self.path.mkdir()
        with self.assertRaises(smoke.SmokeFailure):
            smoke.read_pin(self.path)
        self.path.rmdir()
        self.path.symlink_to(self.path.parent / "gone")
        with self.assertRaises(smoke.SmokeFailure):
            smoke.read_pin(self.path)

    def test_the_committed_pin_lives_in_config_release(self):
        self.assertEqual(("config", "release", "signing-cert-sha256.txt"), smoke.PIN_PATH.parts[-3:])


class ToolsTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.home = Path(folder.name)

    def sdk(self, root, *versions):
        files = [root / "platform-tools" / "adb"]
        for version in versions:
            files += [root / "build-tools" / version / name for name in ("apksigner", "aapt2")]
        for file in files:
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text("")
        return root

    def test_takes_android_home_and_the_newest_build_tools_by_number(self):
        sdk = self.sdk(self.home / "sdk", "9.0.0", "36.0.0", "34.0.0")
        self.sdk(self.home / "Library/Android/sdk", "99.0.0")
        tools = smoke.find_tools({"ANDROID_HOME": str(sdk)}, self.home)
        self.assertEqual(sdk / "platform-tools" / "adb", Path(tools.adb))
        self.assertEqual(sdk / "build-tools/36.0.0/apksigner", Path(tools.apksigner))
        self.assertEqual(sdk / "build-tools/36.0.0/aapt2", Path(tools.aapt2))

    def test_falls_back_to_the_default_sdk_folder(self):
        sdk = self.sdk(self.home / "Library/Android/sdk", "36.0.0")
        tools = smoke.find_tools({"ANDROID_HOME": str(self.home / "missing")}, self.home)
        self.assertEqual(sdk / "platform-tools" / "adb", Path(tools.adb))

    def test_no_sdk_fails(self):
        with self.assertRaises(smoke.SmokeFailure):
            smoke.find_tools({}, self.home)


class FakeDevice:
    """Answers each command smoke.py runs, keyed by what it asks for. `replies[step]` is (exit code, output) or an
    exception to raise."""

    def __init__(self):
        self.calls = []
        self.nonce = None
        self.replies = {
            "package": (0, "dev.imagh.pft\n"),
            "apksigner": (0, APKSIGNER),
            "install": (0, "Performing Streamed Install\nSuccess\n"),
            "force-stop": (0, ""),
            "pidof-before": (1, ""),
            "clear": (0, ""),
            "mark": (0, ""),
            "start": (0, "Starting: Intent { cmp=dev.imagh.pft/.app.MainActivity }\n"),
            "pidof-after": (0, "3624\n"),
            "logcat": (0, log("@MARKER", START, OPENED)),
            "dumpsys": (0, DUMPSYS),
        }

    def step(self, argv):
        words = " ".join(argv[1:])
        if argv[0].endswith("aapt2"):
            return "package"
        if argv[0].endswith("apksigner"):
            return "apksigner"
        for needle, name in (
            (" install -r ", "install"),
            (" am force-stop ", "force-stop"),
            (" logcat -c", "clear"),
            (" logcat -d ", "logcat"),
            (" shell log -t ", "mark"),
            (" am start ", "start"),
            (" dumpsys window ", "dumpsys"),
        ):
            if needle in f" {words} ":
                return name
        if "pidof" in argv:
            return "pidof-after" if "start" in self.steps() else "pidof-before"
        raise AssertionError(f"unexpected command: {argv}")

    def steps(self):
        return [name for name, _, _ in self.calls]

    def run(self, argv, **kwargs):
        name = self.step(argv)
        self.calls.append((name, argv, kwargs))
        reply = self.replies[name]
        if isinstance(reply, BaseException):
            raise reply
        if name == "mark":
            self.nonce = argv[-1]
        code, out = reply
        out = out.replace("@MARKER", MARKER.replace(NONCE, str(self.nonce)))
        return subprocess.CompletedProcess(argv, code, out.encode(), b"")


class MainTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.apk = self.root / "app.apk"
        self.apk.write_bytes(b"apk")
        sdk = self.root / "sdk"
        for name in ("platform-tools/adb", "build-tools/36.0.0/apksigner", "build-tools/36.0.0/aapt2"):
            (sdk / name).parent.mkdir(parents=True, exist_ok=True)
            (sdk / name).write_text("")
        self.env = {"ANDROID_HOME": str(sdk)}
        self.pin = self.root / "pin.txt"
        self.pin.write_text(DIGEST + "\n")
        self.device = FakeDevice()
        self.slept = []

    def smoke(self, serial="emulator-5554", apk=None):
        out = io.StringIO()
        with mock.patch.object(smoke.subprocess, "run", self.device.run), mock.patch.object(
            smoke, "PIN_PATH", self.pin
        ), contextlib.redirect_stdout(out):
            code = smoke.main(["--apk", str(apk or self.apk), f"--serial={serial}"], env=self.env, sleep=self.slept.append)
        return code, out.getvalue()

    def test_a_good_release_passes_and_prints_the_evidence(self):
        code, out = self.smoke()
        self.assertEqual(0, code, out)
        for wanted in ("SMOKE PASSED", OPENED, f"fl={SECURE_FLAGS}", "matches the pin"):
            self.assertIn(wanted, out)
        self.assertNotIn("Start proc", out)
        self.assertEqual([6], self.slept)

    def test_the_app_is_stopped_and_the_log_cleared_before_it_is_started(self):
        self.smoke()
        steps = self.device.steps()
        self.assertEqual(
            ["package", "apksigner", "install", "force-stop", "pidof-before", "clear", "mark", "start"], steps[:8]
        )

    def test_without_a_pin_it_warns_and_passes(self):
        self.pin.unlink()
        code, out = self.smoke()
        self.assertEqual(0, code, out)
        self.assertIn("WARNING", out)

    def test_nothing_is_installed_when_the_apk_is_refused(self):
        refusals = {
            "another certificate": ("apksigner", (0, APKSIGNER.replace(DIGEST, OTHER_DIGEST))),
            "no signature": ("apksigner", (1, "DOES NOT VERIFY\n")),
            "no signature but a digest": ("apksigner", (1, APKSIGNER)),
            "another package": ("package", (0, "dev.imagh.pft.test\n")),
            "unreadable package": ("package", (1, "dev.imagh.pft\n")),
        }
        for name, (step, reply) in refusals.items():
            with self.subTest(name):
                self.device = FakeDevice()
                self.device.replies[step] = reply
                code, out = self.smoke()
                self.assertEqual(1, code, out)
                self.assertIn("SMOKE FAILED", out)
                self.assertNotIn("install", self.device.steps())

    def test_a_bad_signature_fails_even_without_a_pin(self):
        self.pin.unlink()
        self.device.replies["apksigner"] = (1, APKSIGNER)
        self.assertEqual(1, self.smoke()[0])

    def test_a_malformed_pin_fails(self):
        self.pin.write_text("not a digest\n")
        self.assertEqual(1, self.smoke()[0])

    def test_any_command_that_fails_or_times_out_fails_the_smoke(self):
        for step in FakeDevice().replies:
            for name, reply in (
                ("exit 2", (2, FakeDevice().replies[step][1])),
                ("timeout", subprocess.TimeoutExpired("x", 1)),
                ("not found", FileNotFoundError("x")),
            ):
                with self.subTest(step=step, failure=name):
                    self.device = FakeDevice()
                    self.device.replies[step] = reply
                    code, out = self.smoke()
                    self.assertEqual(1, code, out)

    def test_empty_output_is_never_a_pass(self):
        for step in ("package", "apksigner", "install", "start", "pidof-after", "logcat", "dumpsys"):
            with self.subTest(step):
                self.device = FakeDevice()
                self.device.replies[step] = (0, "")
                self.assertEqual(1, self.smoke()[0])

    def test_a_tool_that_reports_failure_with_exit_0_fails(self):
        for step, output in (
            ("install", "Performing Streamed Install\nFailure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]\n"),
            ("start", "Starting: Intent { x }\nError type 3\nError: Activity class does not exist.\n"),
            ("start", "Starting: Intent { x }\nWarning: Activity not started, intent has been delivered\n"),
        ):
            with self.subTest(output):
                self.device = FakeDevice()
                self.device.replies[step] = (0, output)
                self.assertEqual(1, self.smoke()[0])

    def test_a_process_left_running_from_before_fails(self):
        self.device.replies["pidof-before"] = (0, "3624\n")
        code, out = self.smoke()
        self.assertEqual(1, code, out)
        self.assertNotIn("start", self.device.steps())

    def test_a_crashed_app_fails_and_prints_only_the_matched_lines(self):
        private = line("unrelated private text", tag="Other")
        self.device.replies["pidof-after"] = (1, "")
        self.device.replies["logcat"] = (0, log("@MARKER", START, private, FATAL, FATAL_PROCESS, FATAL_CAUSE))
        self.device.replies["dumpsys"] = (0, dumpsys(LAUNCHER_WINDOW))
        code, out = self.smoke()
        self.assertEqual(1, code, out)
        for wanted in (FATAL, "not running", "db_opened", "no window"):
            self.assertIn(wanted, out)
        self.assertNotIn("private text", out)
        self.assertNotIn(FATAL_CAUSE, out)
        self.assertNotIn(LAUNCHER, out)

    def test_control_characters_in_device_output_are_not_printed(self):
        self.device.replies["logcat"] = (0, log("@MARKER", START, OPENED, line("FATAL EXCEPTION \x1b]0;x\x07")))
        out = self.smoke()[1]
        self.assertIn("FATAL EXCEPTION ?]0;x?", out)
        self.assertNotIn("\x1b", out)

    def test_a_serial_that_is_not_a_plain_name_runs_nothing(self):
        for serial in ("", "-e", "emulator-5554; reboot", "a b", "$(id)", "x" * 65, "emulator-5554\n"):
            with self.subTest(serial):
                code, out = self.smoke(serial=serial)
                self.assertEqual(1, code, out)
                self.assertIn("--serial is not a device serial", out)
                self.assertEqual([], self.device.calls)

    def test_a_missing_apk_runs_nothing(self):
        self.assertEqual(1, self.smoke(apk=self.root / "none.apk")[0])
        self.assertEqual([], self.device.calls)

    def test_every_command_is_a_list_with_a_timeout_and_no_shell(self):
        self.assertEqual(0, self.smoke()[0])
        self.assertEqual(len(FakeDevice().replies), len(self.device.calls))
        for name, argv, kwargs in self.device.calls:
            with self.subTest(name):
                self.assertIs(list, type(argv))
                self.assertTrue(all(type(word) is str for word in argv), argv)
                self.assertFalse(kwargs.get("shell", False))
                self.assertGreater(kwargs.get("timeout") or 0, 0)
                if argv[0].endswith("adb"):
                    self.assertEqual(["-s", "emulator-5554"], argv[1:3])


class SourceTest(unittest.TestCase):
    def test_subprocess_run_is_the_only_way_a_command_is_started(self):
        tree = ast.parse(Path(smoke.__file__).read_text())
        uses = [
            node.attr
            for node in ast.walk(tree)
            if isinstance(node, ast.Attribute)
            and isinstance(node.value, ast.Name)
            and node.value.id in ("subprocess", "os")
        ]
        allowed = {"run", "TimeoutExpired", "environ", "path"}
        self.assertEqual(set(), set(uses) - allowed)
        self.assertEqual(1, uses.count("run"))
        keywords = [k.arg for node in ast.walk(tree) if isinstance(node, ast.Call) for k in node.keywords]
        self.assertNotIn("shell", keywords)


if __name__ == "__main__":
    unittest.main()
