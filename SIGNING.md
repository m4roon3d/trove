# Signing trove with a private key

trove, Meter Mate and Radar are signed with the committed `app/debug.keystore` until a private key is set up. Anyone can
read that key in this public repo, so a private key matters before others install the app.

## One-time setup

1. **Back up first.** In trove: Settings → Backup → export. Android will make you uninstall the old app once, because the
   signature changes. Restore the backup after installing the newly signed build.
2. Create the key on your computer (any JDK, or Android Studio's bundled one):
   ```
   keytool -genkeypair -v -keystore trove-release.jks -alias trove -keyalg RSA -keysize 4096 -validity 36500
   ```
   Keep `trove-release.jks` and its password somewhere safe (a password manager). If you lose them, updates need another uninstall.
3. Turn it into one line of text:
   - Windows PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("trove-release.jks")) | Set-Clipboard`
   - macOS / Linux: `base64 -w0 trove-release.jks` (macOS: `base64 -i trove-release.jks`)
4. GitHub → the repo → Settings → Secrets and variables → Actions → New repository secret. Add:
   - `TROVE_KEYSTORE_BASE64`: the text from step 3
   - `TROVE_KEYSTORE_PASSWORD`: the keystore password
   - `TROVE_KEY_ALIAS`: `trove`
   - `TROVE_KEY_PASSWORD`: the key password (same as the keystore password if you only set one)
5. Run "Build Android APK" (or push to main). The run's summary says **Signing: private release key**.
6. Uninstall trove, Meter Mate and Radar, install the three new APKs, and restore your backup in trove.

Builds made before step 4 keep the debug key, so nothing changes until the secrets exist.
