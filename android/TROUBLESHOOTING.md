# Troubleshooting the Android updater

Start here if an update looks late, a version changed unexpectedly or the player lost preferences. The Android app checks GitHub and connects directly to the TV. The optional Linux release monitor, Windows updater and Linux installer are separate. A healthy monitor says nothing about a particular TV.

## Collect evidence before retrying

Record the incident time and time zone, the phone app version, status text, both switches, Installed, Latest, Last TV check, backup date and group count, and any pause message or update notification. Keep account information, identifiers, private paths, provider URLs and raw inspector output out of reports.

**Check now can install a release.** So can resuming a paused update, forcing a job, or starting the app for the first time with a pairing. Opening the updater can also make an overdue Android job eligible. Avoid those actions during passive investigation. Do not clear storage, delete a pairing, disable Developer Mode, downgrade, reinstall the same TV release or uninstall either app to test a theory.

From the repo root, select only the sources authorized for the current incident. These PowerShell 7 commands query metadata without launching either app, running a job or downloading an IPK.

```powershell
./tools/Get-UpdaterStatus.ps1 -Phone
./tools/Get-UpdaterStatus.ps1 -TV -Device lg-tv
./tools/Get-UpdaterStatus.ps1 -Release
```

The switches can be combined. Phone inspection uses one USB device through ADB. TV inspection uses the selected saved LG CLI pairing. Release inspection queries the official latest stable GitHub metadata. A missing field or "not seen" can mean incomplete CLI output. Check tool versions and the selected device before assuming an app is missing. Metadata availability does not verify the package bytes.

## Find the failure

| Observation | Next check |
| --- | --- |
| Job 2961 is missing | Confirm the Android app is installed, pairing completed and **Check on Wi-Fi** is on. Check for an app force-stop. Do not recreate the job before capturing its state. |
| Job is waiting | TIMING_DELAY or DEADLINE alone can be normal. CONNECTIVITY indicates the job needs an eligible Wi-Fi connection. WITHIN_QUOTA can delay execution even on Wi-Fi. Android controls actual run times. |
| Job 2962 is absent | Expected unless a newer release is known, the installed version is known, both switches are enabled and there is no safety hold. The first retry can start after 30 minutes. Further retries back off. |
| Android reports a completed job, but the TV version looks stale | Inspect **Last TV check**. It advances after reading the TV manifest, before installation. Android can finish a job while the TV is offline. Compare the current TV manifest with the release tag. |
| Waiting for Wi-Fi or TV unavailable | Check that the TV is on, Developer Mode is active, and the phone has a Wi-Fi route to the TV. Check address changes, guest network isolation and VPN routing. PC reachability tests only the PC path. |
| Identity changed, authentication error or pairing expired | Verify the TV identity, address, Developer Mode session and saved pairing separately. Keep host verification enabled. USB import is initial setup only. There is no in-app key rotation or automatic renewal. Preserve app data and plan recovery before changing credentials. |
| No valid package, release check or checksum failed | Check GitHub access and the exact stable tag, full-HD asset and digest. Reject ambiguous releases. Never bypass digest verification or substitute a different build. |
| Waiting for TV apps to close | The updater defers while webOS reports any running developer app, including Nuvio. Closing a player can interrupt playback. HDMI and built-in apps may be invisible to this list. |
| Backup failed or player profile missing | Check sign-in, active profile, player settings, local free space and inspector access. **Back up now** needs the player open and also queries GitHub. Verify a new backup timestamp before concluding it succeeded. |
| Automatic installs paused or check the last update | Follow the recovery sequence below. A manual install can bypass the hold. Resume immediately starts another check. |
| Update available but no notification | Check Android notification permission and the TV updates channel. A tag may already have been marked notified. Review the phone UI directly. |

## Recover after a partial install

1. Preserve the last result and backup. Read the TV manifest independently. A failed phone check can occur after a successful TV install. Do not start a second installer.
2. If the target version is present, verify the player can launch, the same profile is signed in, and expected settings are present. Verify playback separately when requested. A changed group count measures serialized differences, including migrations and timestamps. A missing group warrants investigation.
3. If the old version remains, identify the last completed stage. Distinguish download, backup, close, upload, install and post-install verification. If the app is missing or the version cannot be read, stop automatic retries and investigate before writing anything.
4. Android snapshots are private to the installed app and its Keystore. There is no restore or export UI. The Windows comparison command only accepts compatible Windows backups. Preserve the original signing identity and app storage if a recovery build is needed.
5. After resolving the cause and confirming an update is safe, tap the pause message and **Resume**. Confirm the result, current version, profile and next scheduled job. Record anything still unverified.

## Code map and testing boundaries

Android source is under [the Kotlin package](app/src/main/java/dev/beterer/nuvio).

| File | Responsibility |
| --- | --- |
| MainActivity.kt | Switches, approval, status, initial setup and resume |
| Runner.kt | Job scheduling, GitHub validation, busy checks, hold, backup and install sequence |
| Versions.kt | Version ordering, digest format and retry eligibility |
| Tv.kt | Paired TV operations, inspector allowlist, package upload and verification |
| Vault.kt and [pair-usb.mjs](pair-usb.mjs) | Encrypted enrollment and snapshot storage |

Run [offline checks](../AGENTS.md) first. The device tests require separate authorization. In particular, the initialize test resets scheduling and performs a real check that can install an update. The connected player test creates a real snapshot. The fixture test can install a disposable IPK. Never run these as generic diagnostics. If using a fixture, establish that its ID is unused first, then verify removal afterwards.

For the first real unattended update, document the before and after tags, whether the trigger was scheduled or manual, verified backup time, post-install profile and group counts, notification, and subsequent job state. Distinguish a real update from a simulated release, fixture install, or a check that found no new version.
