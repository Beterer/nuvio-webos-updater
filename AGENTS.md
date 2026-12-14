# Working on Nuvio webOS Updater

This repository is standalone. The player source checkout is not required. The target is the official full-HD `space.nuvio.webos` app.

If `CONTEXT.local.md` exists in the repository root, read it at the start of the session for local setup, prior tests and open issues. It is optional and Git-ignored. Keep its contents private. Verify time-sensitive details before acting.

For a missed update, pairing error or settings problem, read [Android troubleshooting](android/TROUBLESHOOTING.md) first. The phone is the automatic installer. The VPS monitor is independent. Use `tools/Get-UpdaterStatus.ps1` with only the authorized sources for read-only diagnostics. Capture current state before any retry. Check now, Resume and forced jobs can start an installation.

## Entry points

- `tools/Update-Nuvio.ps1` owns the Windows CLI workflow. Keep every CLI operation on the selected device, defaulting to `lg-tv`. Respect the existing backup path for compatibility.
- `tools/nuvio-settings.mjs` uses the paired inspector. Its capture output is private and belongs only in the updater pipe. Keep the allowlist narrow and exclude session tokens.
- `tools/compare.mjs` compares groups without emitting values. Keep schema additions distinct from missing or modified fields.
- `tools/check-release.py` independently validates the official IPK on Linux. Keep this check read-only.
- `monitor/watch_release.py` runs the optional Linux release monitor. It tracks upstream metadata only. Keep the service independent of TV pairing, with no inbound ports. Run `python3 -m unittest discover -s tests -p test_monitor.py` offline to exercise the monitor.

The optional Linux installer in `tools/update_linux.py` requires a separately paired device. Without --approve-version it only verifies a release. Keep it separate from the monitor and never use a real TV as a test fixture. Run `python3 -m unittest discover -s tests -p test_linux.py` with cryptography installed.

## Android

See `android/README.md`. The app uses a persisted Wi-Fi job and a separate pending-release retry. Use the same release signing identity for upgrades. Never commit signing material, private credentials, generated test packages or local device logs. Keep USB enrollment encrypted and TV host verification enabled. Prevent unattended installation if the TV reports a running app or if backup validation fails. Keep any credentials and OTA scheduling separate from the public VPS release monitor.

Run `./gradlew.bat --offline :app:testReleaseUnitTest :app:assembleRelease` from android for offline application checks with a populated Gradle cache. Instrumentation is opt-in. Check job registration and player state independently. A completed Android job may reflect an offline TV. When using disposable fixtures verify the ID is unused and clean up both test packages afterwards.

## Offline validation

Run these commands at the repository root. The PowerShell tests require Windows and simulate the CLI and release endpoint.

```powershell
node --check tools/nuvio-settings.mjs
node --test tests/compare.test.mjs
pwsh -NoProfile -File tests/update.ps1
pwsh -NoProfile -File tests/status.ps1
```

Use synthetic fixtures only. Do not exercise a live TV, install a release, schedule a task or change a server as a side effect of development tests. For an explicitly requested live update, follow README.md. Verify the app ID, version, launch and preference comparison separately. Launch alone does not verify playback.

## Release and privacy safeguards

Preserve the stable release and checksum checks, verified encrypted backup before closing the player, and in-place installation. Never uninstall as a fallback. Avoid automatic overwrites when settings differ. Keep credentials, connection details, backups, logs, pairing files and device-specific configuration outside Git. Review the staged diff and filenames before publishing. Report limitations of any checks that could not be run.
