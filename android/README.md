# OpenTaskManager for Android

Monitor your Mac from Android with the [OpenTaskManager](../README.md) companion.

## Connect

1. On your Mac, open **OpenTaskManager → Settings → Phone**.
2. Turn on **Allow Android companion access**. Leave **Allow remote actions** off for read-only access.
3. On your phone, tap **Scan QR code**. You can also share a link directly to the app, paste it under **Pairing link** using **Copy Link** on your Mac, or choose **Manual** to enter the host, port, and token.

The QR code includes both the bearer token and the Mac's self-signed TLS certificate SHA-256 fingerprint, so Android pins the certificate automatically without installing system CAs. The token and any imported WireGuard `.conf` are encrypted at rest with Android Keystore and excluded from backups.

Every connection uses HTTPS. With manual entry, the app asks you to check the certificate fingerprint on your Mac before pairing.

## Find a reading

- **Overview** shows Mac health and six resource readings. Tap a reading to open its chart. Tap **Top CPU** or an individual process for details, or **View all** for the full list. Process percentages on Overview use the Mac’s total CPU capacity.
- **Charts** opens Performance. Use **Metrics** for live values, **History** for recorded activity and events, or **Tests** for benchmark results. Tap or drag on a history chart to inspect a time. Gaps indicate missing readings. With remote actions enabled, you can start and stop CPU, GPU, disk speed, and internet quality tests.
- **Processes** lets you search by name, PID, or user. Here 100% CPU means one core. Tap a row to see its share of total CPU as well. With remote actions enabled, you can take a sample, quit, or force quit. Both quit options require confirmation.
- **Sensors** groups hardware readings and their recorded lows and highs. Choose **System** for Mac specifications, volumes, and data source health.
- **Settings** includes appearance, optional WireGuard access, background alerts, and the disconnect action.

Switching tabs keeps your place. Tap the selected tab again to scroll to the top of the current page without changing its filters.

Tap the status badge to refresh. **Saved** and **Offline** indicate that live readings are unavailable. Remote controls wait for fresh readings.

## Away from home

Import a WireGuard `.conf` file under **Settings → Remote access**. The tunnel carries only this app's traffic and needs no other VPN app.

- It starts only when your Mac doesn't answer without it, and closes about a minute after you leave the app. When the phone changes networks, and now and then on Wi-Fi, the app asks your Mac without the tunnel and closes it once that works.
- If the VPN server doesn't answer, the app tries again after 5, 10, 20, 40, and 40 seconds, then waits until you tap **Retry**, come back to the app, or change networks.
- Android runs one VPN at a time. While another VPN is on, this one waits; **Connect** in Settings turns the other one off. Android doesn't allow that while the other one is set to always-on, so turn that off first. On a phone with a work profile, the app can't tell your own VPN from the work one if it leaves this app out, and may turn it off. If you turn this VPN off in Android's settings, it stays off until you tap **Connect** or return to the app after a minute or more.
- The app remembers up to four Wi-Fi or Ethernet networks where your Mac answered directly, as salted hashes that stay on the phone. If your Mac stops answering on one of them, a background check can report it offline without the VPN. A network whose router uses the same addresses as yours can be taken for it. Turning remote access off or disconnecting your Mac clears them.
- Android doesn't let the app start the VPN while it is closed. Away from home, background checks therefore only work if your Mac can be reached some other way. Otherwise they report nothing, rather than saying that your Mac is offline.
- A Mac paired without a certificate fingerprint can't prove that it was the one that answered. The app then remembers no networks for it, and a running tunnel stays up until you leave the app.

## Monitor in the background

Enable **Periodic background checks** for alerts about CPU usage, memory pressure, thermal pressure, or your Mac going offline and coming back. Android schedules these checks through WorkManager.

The home screen widget and Hub launcher can display a Mac health summary. The read-only `HubStatusProvider` uses `com.jtn.opentaskmanager.hubstatus` in release builds and checks the identity of the `com.jtn.hub` launcher.

## Updates

Release builds look for a new version in this repository’s GitHub releases when you open the app, at most once a day, or once an hour after a check that failed. Open **Settings → App updates** to check now or to read the release notes. A dot on the **Settings** tab means an update is available. Before you pair a Mac, the update shows on the pairing screen instead.

Nothing downloads until you tap **Update**. The app then makes sure that the file is the published one, is newer, and has the same signature as the installed app. Android asks you to confirm before it installs. The first time, it also asks you to allow **Install unknown apps** for OpenTaskManager.

A check is a plain HTTPS request to GitHub. Like any website, GitHub sees your IP address. The app sends its name, but nothing about you, your phone, or your Mac. There are no checks in the background and no update notifications. Builds you make yourself don’t update themselves.

## Build & Test

```sh
cd android
./gradlew testDebugUnitTest assembleDebug
# Optional wireless install:
./scripts/install.sh <phone-ip:port>
```

A release build (`./gradlew assembleRelease`) needs no key. Without the release key it is signed with your own debug key, and a copy signed that way never updates itself.

## Publish a release

For the maintainer. Releases go to this repository's [releases page](https://github.com/jtn0123/OpenTaskManager/releases), beside the Mac app's. They are tagged `android-vX.Y.Z` and never marked as the latest, because the Mac app reads the latest release to find its own updates.

1. In [`app/build.gradle.kts`](app/build.gradle.kts), raise `versionCode` by one and set `versionName` to the new `X.Y.Z`. Phones only install a higher `versionCode`. Merge that into `main`.
2. From a clean checkout of `main`, do a dry run. It runs the tests and lint first, then builds the signed APK, checks it, and prints what would be published. Nothing is sent to GitHub.

   ```sh
   scripts/android-release.sh
   ```

3. Write the release notes in a file outside the repository (under 16 KB), then publish. This builds and checks everything again first.

   ```sh
   scripts/android-release.sh --publish --notes-file ~/notes.md
   ```

The script needs the Android SDK with its build-tools, `python3`, and, to publish, `gh` signed in to GitHub. It stops before building if something is not ready, such as uncommitted changes or a version that is already published.

Everything is kept in `dist/android/X.Y.Z/`. The APK and `release.json` are the two published files. Keep `mapping.txt` for as long as the release is in use: it makes that build's crash reports readable. Publishing adds `published.txt` to the folder, and from then on the script never replaces it.

### The release key

- The key is in `~/.android/opentaskmanager-release.jks`, under the alias `opentaskmanager`.
- Its password is in the login Keychain, as `opentaskmanager-release-key` for the account `opentaskmanager`.
- [`release-cert.sha256`](release-cert.sha256) holds the fingerprint of its certificate. That is public. The script refuses an APK signed with any other key.

**Back up the keystore file and its password, both of them, somewhere other than this Mac.** Android only accepts an update signed with the same key, so without them installed copies can never be updated. To read the password, open Keychain Access, find `opentaskmanager-release-key`, and choose **Show Password**.

To restore the key on another Mac, copy the keystore back to `~/.android/opentaskmanager-release.jks` and store the password. The second command asks for it, so it stays out of your shell history:

```sh
chmod 600 ~/.android/opentaskmanager-release.jks
security add-generic-password -s opentaskmanager-release-key -a opentaskmanager -w
```

Then do a dry run, which checks that it is the right key.

On a computer without that Keychain item, set all four of these environment variables instead. Gradle also reads them as Gradle properties, but the script does not.

| Variable | Value |
| --- | --- |
| `OTM_RELEASE_KEYSTORE` | Full path of the keystore file |
| `OTM_RELEASE_KEYSTORE_PASSWORD` | Password of the keystore |
| `OTM_RELEASE_KEY_ALIAS` | `opentaskmanager` |
| `OTM_RELEASE_KEY_PASSWORD` | Password of the key (the same one) |

### Phones with a copy signed with a debug key

Android does not replace an app with one signed by another key. If a phone has a release build that was signed with a debug key, remove it before installing a published release. That also removes its pairing and settings, so pair the phone again. Debug builds (`com.jtn.opentaskmanager.debug`) are a separate app and can stay.
