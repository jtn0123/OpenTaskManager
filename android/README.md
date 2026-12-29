# OpenTaskManager for Android

Monitor your Mac from Android with the [OpenTaskManager](../README.md) companion.

## Connect

1. On your Mac, open **OpenTaskManager → Settings → Phone**.
2. Turn on **Allow Android companion access**. Leave **Allow remote actions** off for read-only access.
3. On your phone, tap **Scan QR code**. You can also share a link directly to the app, paste it under **Pairing link** using **Copy Link** on your Mac, or choose **Manual** to enter the host, port, and token.

The QR code includes both the bearer token and the Mac's self-signed TLS certificate SHA-256 fingerprint, so Android pins the certificate automatically without installing system CAs. The token and any imported WireGuard `.conf` are encrypted at rest with Android Keystore and excluded from backups.

## Find a reading

- **Overview** shows Mac health and six resource readings. Tap a reading to open its chart. Tap **Top CPU** or an individual process for details, or **View all** for the full list. Process percentages on Overview use the Mac’s total CPU capacity.
- **Charts** opens Performance. Use **Metrics** for live values, **History** for recorded activity and events, or **Tests** for benchmark results. Tap or drag on a history chart to inspect a time. Gaps indicate missing readings. With remote actions enabled, you can start and stop CPU, GPU, disk speed, and internet quality tests.
- **Processes** lets you search by name, PID, or user. Here 100% CPU means one core. Tap a row to see its share of total CPU as well. With remote actions enabled, you can take a sample, quit, or force quit. Both quit options require confirmation.
- **Sensors** groups hardware readings and their recorded lows and highs. Choose **System** for Mac specifications, volumes, and data source health.
- **Settings** includes appearance, optional WireGuard access, background alerts, and the disconnect action. Import a `.conf` file for an app-only WireGuard tunnel.

Switching tabs keeps your place. Tap the selected tab again to scroll to the top of the current page without changing its filters.

Tap the status badge to refresh. **Saved** and **Offline** indicate that live readings are unavailable. Remote controls wait for fresh readings. On small screens or with large text, **Overview** and **Processes** may appear as **Home** and **Tasks**.

## Monitor in the background

Enable **Periodic background checks** for alerts about CPU usage, memory pressure, thermal pressure, or your Mac going offline and coming back. Android schedules these checks through WorkManager.

The home screen widget and Hub launcher can display a Mac health summary. The read-only `HubStatusProvider` uses `com.jtn.opentaskmanager.hubstatus` in release builds and checks the identity of the `com.jtn.hub` launcher.

## Build & Test

```sh
cd android
./gradlew testDebugUnitTest assembleDebug
# Optional wireless install:
./scripts/install.sh <phone-ip:port>
```
