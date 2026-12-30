# Release certificate pin

`signing-cert-sha256.txt` in this folder holds the SHA-256 fingerprint of the certificate that signs
every release APK. The release smoke script (`tools/release/smoke.py`, plan
`docs/plans/2026-12-26-m1a-slice-h-hardening.md`, HD12) refuses an APK signed with any other
certificate. The signing key is permanent: an APK signed with another key cannot update the installed
app.

**The file does not exist yet.** It is added after the owner's first signed release. Until then the
smoke script warns, prints the certificate's SHA-256 and accepts any key; a file that is there but
malformed fails. Never commit a debug key's fingerprint.

- **Public, not a secret.** The fingerprint identifies the certificate; it cannot sign anything. The
  keystore and its passwords never go in the repository (`docs/TECHNICAL.md` §3).
- **Format.** One line: the 64 lowercase hex characters that `apksigner` prints after
  `Signer #1 certificate SHA-256 digest:`, with no colons or label.
- **Reading it** from a signed release:

  ```sh
  "$ANDROID_HOME"/build-tools/<version>/apksigner verify --print-certs \
    app/build/outputs/apk/release/app-release.apk
  ```

- **Changing it** means a new signing key, so the phones would have to uninstall the app and lose its
  data. Treat any change to this file as a mistake unless the owner says otherwise.

Signing a release is described in `docs/guides/release.md`.
