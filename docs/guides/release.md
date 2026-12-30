# Signing and releasing

How to build a release APK signed with your own key (PFT-H3b; plan
[slice H](../plans/2026-12-26-m1a-slice-h-hardening.md), HD11). This is the owner's job: agents never
read, create or move the keystore or its passwords (`docs/TECHNICAL.md` §3).

A plain `./gradlew :app:assembleRelease` stays **unsigned** (`app-release-unsigned.apk`), so `check`
works without the key, and an unsigned APK cannot be installed.

## 1. Create the keystore (once)

```sh
keytool -genkeypair -v -storetype PKCS12 \
  -keystore /ABSOLUTE/PATH/OUTSIDE/THE/REPO/pft-release.jks \
  -alias pft -keyalg RSA -keysize 4096 -validity 10000
```

`keytool` asks for the password; do not pass it on the command line.

- **The key is permanent.** An APK signed with another key cannot update the installed app; you would
  have to uninstall it and lose its data.
- **Back it up offline**, with its password, before the first install. If it is lost, no update can
  ever be installed.
- Keep it **outside the repository**. Git also ignores `.jks`, `.keystore`, `.p12`, `.pfx` and `.key`
  files, as a second guard.
- PKCS12 (the `keytool` default) has one password for the store and the key, so
  `ANDROID_KEY_PASSWORD` equals `ANDROID_KEYSTORE_PASSWORD`.

## 2. The four values

| Name | Value |
|---|---|
| `ANDROID_KEYSTORE_PATH` | Absolute path to the keystore. `~` is not expanded, and a relative path is resolved against `app/`. |
| `ANDROID_KEYSTORE_PASSWORD` | The keystore password. |
| `ANDROID_KEY_ALIAS` | The alias (`pft` above). It is a name, not a secret: never put a password here. |
| `ANDROID_KEY_PASSWORD` | The key password (the same as the store password for PKCS12). |

Each is read from the environment first, then from a Gradle property of the same name. An empty value
counts as missing.

- **Environment** (preferred): set them only for the build, as in the next section.
- **`~/.gradle/gradle.properties`** works too. It stores the passwords in plain text, outside the
  repository. A backslash must be doubled, and use an ASCII password with no leading space: the file
  format drops leading spaces and may misread other characters. Never the project's
  `gradle.properties`.
- Avoid `-PANDROID_...=` on the command line: it lands in the shell history.

## 3. Build

First raise `versionCode` in `app/build.gradle.kts` by one, **for every release that goes on a
phone**. Android refuses a lower code. An equal one installs over the old build and hides which build
is on the phone. Nothing automates this.

Then build in a subshell, so the values do not stay in your shell. `read -rs` waits for the password and
echoes nothing, which keeps it out of the shell history:

```sh
(
  export ANDROID_KEYSTORE_PATH=/ABSOLUTE/PATH/OUTSIDE/THE/REPO/pft-release.jks
  export ANDROID_KEY_ALIAS=pft
  read -rs ANDROID_KEYSTORE_PASSWORD && export ANDROID_KEYSTORE_PASSWORD
  export ANDROID_KEY_PASSWORD="$ANDROID_KEYSTORE_PASSWORD"
  ./gradlew :app:assembleRelease -Ppft.signRelease=true --no-configuration-cache
)
```

With the values in `~/.gradle/gradle.properties`, run only the `./gradlew` line. The APK is
`app/build/outputs/apk/release/app-release.apk`.
Use it only after `BUILD SUCCESSFUL`: a failed build can leave an older `app-release.apk` there.

**Never start an agent or any other tool from a shell that holds the passwords:** it inherits them.

The build enforces the rest, and its messages name variables only, never a value or the path:

- Signing is requested **on the command line only**. `pft.signRelease=true` in a `gradle.properties`
  or an `ORG_GRADLE_PROJECT_` variable, without the `-P`, stops every build.
- The configuration cache is refused, because it would store the passwords.
- A missing value, a keystore file that is not found, or a key that cannot be opened (wrong password
  or alias, or not a keystore) stops configuration.

## 4. Check, record, install

1. Check the signature and read the certificate:

   ```sh
   "$ANDROID_HOME"/build-tools/<version>/apksigner verify --print-certs \
     app/build/outputs/apk/release/app-release.apk
   ```

2. After the **first** signed release, record the certificate SHA-256 in
   `config/release/signing-cert-sha256.txt` as one line of 64 lowercase hex characters, and commit it.
   It is public ([about the pin](../../config/release/README.md)). On later releases, the printed
   value must equal the recorded one.
3. **Smoke test.** A script for this, `tools/release/smoke.py`, arrives in PFT-H3c; it does not exist
   yet.
4. **Before the first install on a phone**, complete the REL-1 review (`docs/PRD.md`, roadmap R-6).
   Then sideload the APK. Do not enable USB debugging on the primary phone.
