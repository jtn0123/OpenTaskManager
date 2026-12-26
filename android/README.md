# OpenTaskManager for Android

Native Android companion app for [OpenTaskManager](../README.md) on macOS, modeled after your PVE Monitor and dsdr apps.

## Connect

1. On your Mac, open **OpenTaskManager → Settings → Phone / Remote Companion**.
2. Turn on **Allow Android companion access** (and optionally **Allow remote actions** for Quit/Force Quit, Sample Process, and Benchmarks/Speed Tests).
3. In the Android app, tap **Scan QR Code from Mac**, share the pairing link to OpenTaskManager, or paste it directly.

The QR code includes both the bearer token and the Mac's self-signed TLS certificate SHA-256 fingerprint, so Android pins the certificate automatically without installing system CAs. The token and any imported WireGuard `.conf` are encrypted at rest with Android Keystore and excluded from backups.

## Features

- **Overview:** Glanceable Mac health banner, active pressure findings, CPU/Memory/GPU/Power live sparklines, per-core bars, disk/network rates, battery status, and top processes.
- **Performance & Benchmarks:** Full live graphs plus remote Start/Stop controls for CPU Benchmark, GPU Benchmark, Disk Speed Test, and Internet Quality.
- **Processes:** Live searchable & sortable process list with remote Quit, Force Quit (PID + start-time verified on the Mac), and live `/usr/bin/sample` stack traces.
- **Sensors & System:** Hardware temperatures, fans, power rails (with session min/max), volumes, and Mac specs.
- **Away from home (WireGuard):** Import a `.conf` file in Settings for an app-only WireGuard tunnel.
- **Background Health Checks & Alerts:** Periodic WorkManager checks with high-CPU, memory pressure, thermal pressure, and Mac-offline/recovery notifications.
- **Glance Widget & Hub Integration:** Home-screen Mac health widget + `HubStatusProvider` (`com.jtn.opentaskmanager.hubstatus`) authorized for `com.jtn.hub`.

## Build & Test

```sh
cd android
./gradlew testDebugUnitTest assembleDebug
# Optional wireless install:
./scripts/install.sh <phone-ip:port>
```
