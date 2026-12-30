# tools/release

## Purpose

The release smoke (PFT-H3c; plan `docs/plans/2026-12-26-m1a-slice-h-hardening.md`, HD12): a quick proof
that a signed, minified release APK installs, starts, opens its encrypted database and keeps
`FLAG_SECURE`. The unit tests run on unminified JVM code, so they cannot show any of that.

## Responsibilities and boundaries

`smoke.py` checks, in this order, and stops before touching the device if the first fails:

1. **The APK:** its package is `dev.imagh.pft`, its signature verifies, it has exactly one signer, and
   that certificate equals the pin in `config/release/signing-cert-sha256.txt`. With no pin file it
   warns and prints the certificate's SHA-256; a pin file that is there but malformed fails.
2. **A cold start:** `adb install -r`, `am force-stop` (the app must then be gone), `logcat -c`, a
   one-off marker line, `am start` of `MainActivity`, then a 6 s wait.
3. **The process:** started exactly once (the `ActivityManager: Start proc` line) and still running under
   that pid.
4. **Its log**, after the marker: no `FATAL EXCEPTION`, `ClassNotFoundException`, `NoSuchMethodError`,
   `NoSuchFieldError` or `UnsatisfiedLinkError`, and exactly one `pft: db_opened`. The pid comes from the
   start line, so the crash of a process that has already died is still reported.
5. **Its window:** `dumpsys window windows` shows `SECURE` in the flags of every `MainActivity` window.

The database opens at launch, before the lock screen, so the smoke needs no unlock.

It builds and signs nothing, and never touches a keystore. It does **not** check the screens themselves,
upgrades from an older version, or `hiddenapi` warnings.

## Public interface

```sh
python3 -I tools/release/smoke.py --apk app/build/outputs/apk/release/app-release.apk --serial emulator-5554
```

It prints the matched log lines and the window's flag line, one `FAIL:` line per problem, then
`SMOKE PASSED` (exit 0) or `SMOKE FAILED` (exit 1); missing arguments exit 2. It never prints the whole
log or the whole `dumpsys`.

`--serial` is required, so it never picks a device by itself. It **clears that device's logcat** and
replaces the installed app (keeping its data). Use an emulator or a spare phone, not the primary phone,
and have the screen on and unlocked. An APK signed with another key than the installed app fails at
`adb install`; uninstalling it first erases its data.

## Data it owns

None. It writes no files.

## Configuration

| Setting | Where |
|---|---|
| Certificate pin | `config/release/signing-cert-sha256.txt` ([format](../../config/release/README.md)) |
| Android SDK | `ANDROID_HOME`, then `ANDROID_SDK_ROOT`, `~/Library/Android/sdk`, `~/Android/Sdk` |

## Dependencies

Python standard library; `adb` from platform-tools; `apksigner` (needs Java) and `aapt2` from the newest
installed build-tools.

Everything those tools and the device print is untrusted: it is parsed strictly, no command goes through
a shell or contains device output, every command has a timeout, and an error, a timeout or unreadable
output fails the smoke.

## How to test

```sh
python3 -I -m unittest discover -s tools/release
```

No device or SDK is needed: the fixtures are trimmed from real output (API 35) and a fake stands in for
the tools. The pre-push hook `tests-release-tools` runs them. After a new Android version, re-run the
smoke on it: the `logcat` and `dumpsys` formats are not a stable interface, and a changed one fails the
smoke rather than passing it.
