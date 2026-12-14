# Nuvio Updater for Android

This app checks the official Nuvio TV GitHub releases directly on Wi-Fi. It uses the LG TV Developer Mode pairing on the phone. No PC task or VPS connection is used after USB setup. Keep Developer Mode active and the TV address stable. If the TV gets a new address or pairing key the phone will fail closed.

For a missed update or an error, start with the [troubleshooting guide](TROUBLESHOOTING.md). It includes read-only checks and recovery steps that preserve pairing and backups.

## Before use

- Requires Android 15 or newer, a full-HD installation of `space.nuvio.webos`, and an active signed-in Nuvio profile. The phone must be able to reach the TV over Wi-Fi.
- Automatic installation is on by default for this personal build. The updater waits when the LG Developer Mode running-app list is occupied. LG does not report every input or built-in app there. Updates may briefly interrupt HDMI or other TV viewing.
- Android schedules checks roughly every three hours, subject to Wi-Fi, battery and standby limits. A known pending update that cannot proceed gets an extra retry starting after 30 minutes. Android can delay or defer both.
- Turn **Install automatically** off to review updates first. **Check on Wi-Fi** controls scheduled checks. **Check now** follows the current automatic installation setting. When a new release is known, the install button asks for confirmation.
- An install opens the player, saves and decrypts a new encrypted snapshot, closes the player, uploads and checks the package, installs in place and verifies launch, version, profile and preference groups. An interrupted or failed install pauses automatic updates. Review the TV and tap the status message to resume.
- **Back up now** requires the TV player to be open. It saves selected settings, excluding session tokens. Settings can contain private provider information. Backups and pairing are encrypted with Android Keystore and stored only in this app. Clearing app data or uninstalling removes them. There is no automatic settings restore, rollback or Developer Mode renewal.

## Build and pair on Windows

Use PowerShell, JDK 17+ compatible with Gradle 9.6, Android SDK 36, Node.js, ADB and a globally installed LG CLI. Run commands in this directory. Use a private signing store containing an alias named updater. Supply its path via NUVIO_SIGNING_STORE and its password via NUVIO_SIGNING_PASSWORD outside the repository. Keep the same signing identity for future in-place upgrades.

```powershell
./gradlew.bat :app:testReleaseUnitTest :app:assembleRelease
adb -d install -r app/build/outputs/apk/release/app-release.apk
adb -d shell am start -n dev.beterer.nuvio/.MainActivity
```

Allow notifications for status updates. Only pair your own trusted build and phone. Confirm the TV's IP on a trusted home network. Wait for the USB setup screen. You need an existing Windows LG CLI pairing with an RSA TV host key. Substitute the correct local device alias.

```powershell
ares-device -i -d lg-tv
node pair-usb.mjs lg-tv (npm root -g)
adb -d shell cmd jobscheduler get-job-state dev.beterer.nuvio 2961
```

The USB tool reads the selected LG credential from the local CLI configuration, verifies it can authenticate, and captures the TV host key on first use. It encrypts the credential for the Android app before USB transfer. It does not configure a server. Confirm the TV version in the app before relying on scheduled checks. The production app accepts initial pairing only. Do not clear storage to troubleshoot if you need to keep existing snapshots.

## Tests

Version, digest and retry tests run offline. The instrumentation tests are opt-in. The connected player test downloads the real package for verification without installing it. The fixture tests require locally generated disposable IPKs under androidTest assets, excluded from Git. Never run them against a pre-existing non-test package. Test APKs must be removed after validation.
