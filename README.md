# Nuvio webOS Updater

Independent Android, Windows and Linux tools for updating the full-HD [Nuvio TV webOS app](https://github.com/NuvioMedia/NuvioTVSmart) in place. The update tools save selected settings before installation and report changes after launch.

## Android automatic updates

The [Android app](android/README.md) runs directly on a paired phone over Wi-Fi. It checks stable releases, verifies the official IPK, backs up preferences using Android Keystore and installs in place. It can briefly interrupt HDMI viewing. The phone needs one-time USB setup using a paired Windows PC. See the [Android instructions](android/README.md) for limitations and build steps.

[Troubleshoot Android updates](android/TROUBLESHOOTING.md) before retrying. From PowerShell, `./tools/Get-UpdaterStatus.ps1 -Phone -TV -Release` checks the USB phone, paired TV and release metadata without starting an update.

## Windows quick start

Use Windows with PowerShell 7.2+, Node.js 22.4+ and the globally installed LG webOS CLI. The TV needs an active [Developer Mode session](https://webostv.developer.lge.com/develop/getting-started/developer-mode-app), a working CLI pairing and a signed-in Nuvio installation with an active profile. Keep the same profile selected throughout.

From the repository root in PowerShell, check your saved pairing and take a backup first. Substitute your CLI device name for `lg-tv` if needed.

```powershell
ares-config --profile-details
ares-device -i -d lg-tv
./tools/Update-Nuvio.ps1 -Device lg-tv -BackupOnly
```

The profile should be `tv`. When playback can be interrupted, run the updater.

```powershell
./tools/Update-Nuvio.ps1 -Device lg-tv
```

If the installed version is current, the updater exits before opening the player. Otherwise it downloads the latest stable full-HD IPK, checks its SHA-256 against the publisher's GitHub release digest, captures preferences through the paired inspector and verifies that the encrypted backup can be decrypted. It then closes Nuvio, installs in place without uninstalling, checks the installed version, launches the app and compares settings.

## Review a backup

```powershell
$backup = Get-ChildItem "$env:LOCALAPPDATA/NuvioTVSmart/Backups/lg-tv-*.dpapi" |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
./tools/Update-Nuvio.ps1 -Device lg-tv -CompareBackup $backup.FullName
```

Check `sameProfile` and `signedIn` before interpreting the results. The report lists groups by name.

| Field | Meaning |
| --- | --- |
| missing | A previously saved group was absent. |
| changed | An existing value changed or a field disappeared. |
| extended | New fields appeared without changing existing settings. |
| metadataOnly | Only update timestamps changed. |

If startup sync is still running, repeat the comparison after it settles. A new release may intentionally migrate old defaults. The tool never automatically writes old values over a newer schema.

## Privacy and limits

- Backups use Windows DPAPI for the current Windows user. Keep them private. Provider settings and add-on URLs can contain credentials. Do not upload backups, raw inspector output or CLI configuration.
- The allowlist excludes login tokens, viewing history, library data, caches and IndexedDB. A settings snapshot cannot recover your account. There is no automatic restore or rollback.
- The Windows updater runs on demand. It configures no scheduled tasks or remote access.
- On Linux, `python3 tools/check-release.py` checks the stable release digest and package manifest with Python 3.9+ and `dpkg-deb`. This check never contacts a TV.

See [AGENTS.md](AGENTS.md) for offline checks and contribution guidance.

## Optional Linux release monitor

The monitor checks GitHub every six hours, including once at startup. For a new release it runs the full package verification described above. An unchanged tag and digest reuse the previous verification. A failure keeps the last known verified metadata, marks the check failed and retries in 30 minutes. A different checksum under the same tag or a version regression requires review.

Run these commands from the repository root with recent Docker Compose.

```sh
docker compose up --build -d --wait
docker compose ps
docker compose logs --tail 10 monitor
docker compose exec -T monitor cat /state/status.json
```

Check the latest result and checkedAt time before relying on the verified entry. The state volume holds metadata only. The monitor has no TV access, no inbound ports and no notification service. It cannot determine which version is installed. Stop with `docker compose down` to retain the volume. The standalone Windows updater does not depend on this optional service.

Run offline monitor tests with `python3 -m unittest discover -s tests -p test_monitor.py`.

## Optional Linux installer

The installer is separate from the release monitor. It runs once, on demand, and requires a **privately reachable TV already paired with the LG CLI on this Linux host**. A cloud server with only public Internet access cannot reach a TV on your home LAN by its private address. This tool provides no remote-control prompt, tunnel or scheduler. Keep the TV management port private.

Run from the repository root with Python 3.10+, the Python cryptography package, dpkg-deb and Node.js 22.4+. The following verifies the latest package without connecting to a TV.

```sh
python3 tools/update_linux.py
```

For an approved live update install the LG CLI locally, use the tv profile and check the paired device. Keep your CLI config and the backup key outside the repository. Create a 32-byte random key once, accessible only to your user, and keep it for later decryption. Do not reuse a pairing key. The example uses an existing key and device.

```sh
npm install --prefix installer --ignore-scripts --no-audit --no-fund @webos-tools/cli@3.2.6
installer/node_modules/.bin/ares-device -d lg-tv -i
python3 tools/update_linux.py --device lg-tv --approve-version VERSION --key "$HOME/.config/nuvio/backup.key"
```

Replace VERSION with the exact verified tag. Approval for an older release will fail if GitHub has moved to a new one. Run only when the TV is available for testing. The script skips if the CLI reports a running app. That list may not reflect external inputs or all playback. It opens Nuvio for the pre-update settings snapshot, verifies the encrypted file before closing Nuvio, installs in place and checks the version, launch and settings. If a failure occurs, inspect the TV before retrying. No automatic recovery is attempted.

Linux snapshots use AES-256-GCM and are separate from Windows DPAPI backups. Files in ~/.local/state/nuvio/backups contain the 12-byte nonce followed by ciphertext and authentication tag. The application ID is the associated data. Keep snapshots and keys private. Test offline with `python3 -m unittest discover -s tests -p test_linux.py`. The Linux update sequence has been simulated. Live hardware installation is unverified.
