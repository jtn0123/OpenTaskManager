# OpenTaskManager

A fast, native, open-source task manager for macOS: the Windows Task Manager
layout people already know, rebuilt for Apple silicon and taken further.

> Status: pre-release (0.1 in progress). Targets macOS 14 or later on Apple
> silicon and Intel; runs on macOS 14 and on Intel Macs haven't been qualified yet.

## What it does today

**Overview**: one instrument panel that says how your Mac is doing in words,
and which app is behind it. Under that are the CPU with its last two minutes, a
meter for every core grouped by type (for example 6 Super + 12 Performance on an
M5 Pro), memory a gigabyte to a cell, then GPU, power, disk and network, each
with the app using the most, and storage. Click any of them for its page. It
stays quiet until something needs attention, which alone is orange.

**Processes**
- Apps, background processes and system processes, with helpers folded under
  the app that owns them (Safari's web content processes sit under Safari).
  There are also parent/child tree and flat views.
- Columns: CPU, memory, **power in watts**, **GPU**, disk, threads, fast-core
  share, wakeups, user and kind (Apple silicon or Rosetta). Busy values get
  meter bars, and the headers show live system totals.
- CPU is shown as a share of the whole machine, so it never exceeds 100%.
  Activity Monitor's 100%-per-core scale is a setting.
- End Task (quits apps politely), Force Quit, End Process Tree, Suspend and
  Resume, any signal, priority (nice), Sample Process, Reveal in Finder.
  Actions on system processes ask for an administrator password only when
  they're needed.
- An inspector with per-process CPU, memory, power and GPU graphs, command
  line, environment, working directory, and open files and network ports;
  peak footprint, page faults and page-ins, scheduling and QoS, the chain of
  processes that started it, and a Threads tab with each thread's CPU.

**Performance**: Task Manager-style graphs that scroll smoothly between
samples and scale their axes to round numbers.
- CPU: overall, by core type or every core, the clock speed of each cluster,
  and a stacked chart of CPU by app. Auto scaling fits light load to the graph
  height; 100% keeps the full range (History's CPU chart follows the same choice).
- Memory: what's in memory over time (wired, app, compressed, cached), pressure,
  swap, paging and compressor activity, and memory by app.
- GPU: shading and geometry load, GPU time by app, clock speed and GPU memory.
  A benchmark times FP32 compute, memory bandwidth and fill rate in Metal on
  the GPU's own clock (also `otm gpubench`).
- Power: where the power goes (CPU, GPU, Neural Engine, DRAM and the rest of
  the system), energy since launch, adapter and battery flow, and power by app.
- Each disk and network interface.
- Apps using the network: what each app (or process) receives and sends, stacked
  over the last three minutes and read with `nettop` every 3 s while shown. The
  Overview names the busiest.
- Thermals: chip, SSD and battery temperatures over time, each fan's speed
  within its range, and a searchable table of every sensor, clock and power
  rail this Mac reports (die temperatures, cluster and GPU clocks and active
  shares, battery and DC input voltage and current, fans), grouped by part,
  with each one's lowest and highest since launch or the last Reset. macOS's
  thermal pressure has a row of its own; it's a level, not a temperature.

**History**: a flight recorder. Every 10 seconds the app writes CPU (average
and busiest moment), memory and pressure, GPU, power, disk, network, chip
temperature and the busiest apps to a small SQLite file, kept for 7 days.
Graphs cover the last hour, 6 hours, 24 hours or week; hovering over any of
them shows that moment's figures and which apps were using the most CPU and
memory then. Export CSV saves every record in the range shown. Mark a
session on the timeline (Mark Start and Mark End, or Shift-drag) to export it
as an `.otmrecording` file, which opens read-only on the same page, with the
Mac it came from, and plays back at 1×, 10× or 60×.

**Connections**: every TCP and UDP socket on the Mac, by process.
- Counts of open connections, listening ports, ports exposed to the network,
  remote hosts and processes with sockets, beside a live network traffic graph.
- A sortable table of process, PID, protocol, local and remote address, state
  (listening in green, established in blue) and scope: loopback, local network
  (private, link-local and unique-local addresses), internet, or all interfaces.
- Listeners on every interface (`0.0.0.0`, `::`) or a network address are
  flagged as reachable from other devices.
- Filters for established, listening, exposed and UDP sockets, and search by
  process, address or port.
- Details for each socket: both ends, the well-known service, what its scope
  means, and a jump to the owning process.
- It refreshes every 3 seconds, and only while the page is open. macOS only
  lists sockets for your own processes, so the counts are labelled as your
  account's, and a badge says how many root and other users' processes it
  can't see and why. Show Hidden… reads every account's sockets once with
  `lsof`, after macOS asks for an administrator password, into a sheet of its
  own; the table and counts stay your account's, and Read Again takes a fresh
  snapshot.

**Startup**: everything launchd starts by itself, read from the LaunchAgents
and LaunchDaemons folders. Each item shows whether it's yours, every user's or
a daemon, whether it's running (with its PID), loaded, disabled or not loaded,
what starts it (login or boot, a timer or schedule, a file change, or another
process asking for it), and whether Apple or a third party installed it.
Filter, sort and search, then check an item's full command line and triggers,
reveal its property list in Finder or open it. The details also show launchd's
current view of the job: how many times it has run since login or startup,
what started it, its scheduling priority and why it last exited, with a link
to its process. Third-party agents can be started, restarted and stopped, and
disabled (after a confirmation, it stops now and at every login) and enabled
again, for your account only; daemons and Apple's own agents are left alone. macOS keeps Login Items where
only an administrator can read them, so the page links to their pane in System
Settings instead.

**Apps**: every app on the Mac, from the Applications folders (yours, the
shared one and macOS's own) plus any others Spotlight knows about. Each shows
its version and build, bundle ID, where it is, whether it came from Apple, the
App Store or a third party, what it's built for (Apple silicon, Universal, or
Intel only, which runs under Rosetta and is flagged as such), how much space it
takes on disk, and when Spotlight last saw it opened. The details pane adds who
signed it (Apple, the Mac App Store, a Developer ID with its team, ad hoc or
nobody), the certificate chain, whether it's running and as which PIDs, and
the launch agents and daemons that belong to it, with whether they start by
themselves. Open an app, reveal it in Finder, copy its bundle ID, or jump to
its items on the Startup page. Sizes fill in after the list appears; the list
is read again only on Refresh, though each app's running state follows launches
and quits.

**Move to Trash…** (an app's menu or details) removes an app after a review of
it and what it left in your Library: preferences, caches, containers, saved
state, logs, launch agents and the like. Exact bundle-ID matches start ticked;
matches by name or team are marked Uncertain and start unticked. Your launch
agents for the app are unloaded first, then the app moves, then the rest, and
everything goes to the Trash; nothing is deleted. A running app has to quit
first. Apps that are part of macOS or come from Apple, and OpenTaskManager
itself, aren't offered, and what lies outside your Library (launch daemons, privileged helpers, anything
in /Library) is listed but left alone.

**Users**: a card for each person using the Mac, with their processes added
up (CPU, memory, power, GPU), a minute of CPU and memory history, who's signed
in at the screen, their Terminal and remote logins, and their busiest
processes. Root and the service accounts sit together underneath, collapsed.

**System**: what this Mac is: model, chip and core types, memory, graphics,
displays, drives and volumes, network ports, attached devices (USB devices
and the hub each hangs off, Thunderbolt and USB4 ports and chains, Bluetooth
devices with their battery levels, audio devices with their channels and
defaults, and cameras), battery health, macOS and kernel versions, uptime, and
whether SIP, FileVault and Gatekeeper are on. The serial number, hardware UUID,
MAC addresses and device serials stay hidden until you ask, Refresh reads the
page, network settings and devices again, and Copy Summary puts the page on the
clipboard as plain text.
Each attached device is one line (name, speed or connection, and a status such
as battery level); click it for its maker, bus, power and IDs. Save Report…
writes the page as Markdown or versioned JSON, with identifiers left out unless
you tick the option; `otm system report [--json] [--all]` prints the same.
Each network port lists its addresses with prefixes, router, Wi-Fi channel or
Ethernet media, MTU and flags, with a link to its traffic; a Network
Configuration card shows the primary service, default routes, VPN tunnels, DNS
and proxies in use, and the service order (`otm netconfig` prints both).

**Drivers**: the system extensions and kernel extensions loaded on the Mac.
- Counts of system extensions by kind, third-party kexts, loaded kexts and
  their wired memory, and anything waiting for your approval.
- A sortable table of name, kind (network extension, DriverKit driver,
  endpoint security or kernel extension), status, publisher and version.
  Third-party extensions come first; Apple's own are one click away.
- An extension waiting for approval is flagged, and a button opens Login Items
  & Extensions in System Settings, where macOS lets you allow or turn off a
  system extension.
- Details for each: bundle and team IDs and the app that installed a system
  extension, or a kext's UUID, path, load address, memory, and the kexts it
  links against and is used by.
- It's read when the page opens and on Refresh, never while it sits open.

**Storage**: what's using your disk space. Pick Home, the startup disk, another
local volume or any folder, and a scan on its own thread adds everything up,
showing how far it has got as it goes (it can be stopped at any time).
- A treemap of the open folder: a tile per item sized by its space on disk and
  coloured by category, with each large folder's contents drawn inside. Click a
  folder to open it; the breadcrumb leads back out.
- Beside it, the folder's contents ranked by size with their share and item
  counts, or the 50 largest files anywhere in the scan. Clicking a file opens
  its folder and outlines it in the treemap, or, when it's too small to draw,
  outlines the tile that holds it with a dashed line and says so.
- The space by category: apps, developer files (`node_modules`, DerivedData,
  `.git` and the like), photos and video, music, documents, archives and disk
  images, caches and logs, and system files.
- Reveal in Finder, Copy Path and Scan This Folder for any item.
- Clean Up: pick items in Largest Files (or Add to Cleanup from an item's
  menu) and Clean Up… reviews them first. Each is read again and flagged if
  it changed since the scan, isn't yours, isn't on a verified local volume, is
  an iCloud placeholder or sits somewhere protected; flagged items start
  unticked. Your home folder, its standard folders, mount points and links are
  never offered. Each item is checked once more just before it moves to the
  Trash (nothing is permanently deleted), and the review then shows how much
  space each volume got back. Rescan is offered, never automatic.
- Sizes are space on disk, counting each hard-linked file once, with the
  files' logical size alongside. Symbolic links aren't followed and other
  volumes aren't entered. Folders macOS keeps private count as unreadable,
  with a button to the Full Disk Access settings.
- Nothing is read until you ask (or schedule it), and the last scan stays for
  the session, so the page costs nothing while it sits open.
- Scan This Automatically… (none until you add one) rescans a folder daily or
  weekly at a time you pick, only while OpenTaskManager is running and the Mac
  has been idle for two minutes, on at least 30% battery, outside Low Power
  Mode and below serious thermal pressure. Each scan's summary is kept, 10 per
  folder, and an optional notification says when a folder grew by more than
  both 5 GB and 10%. Desktop, Documents, Downloads and app containers, and the
  folders that hold them, can't be scheduled. Scheduled scans never delete
  anything.

**Everywhere else**
- A menu bar item with a live CPU bar graph and a popover of meters and top
  processes.
- A floating mini monitor: a minute of CPU, memory, GPU, network, disk and
  power in a small window above other windows, among them or on the desktop,
  in any corner of any display, see-through until the pointer is over it.
  Shown on its own it samples no faster than once a second.
- ⌃⇧⎋ opens the window from anywhere, with no Accessibility permission needed.
- The `otm` command-line tool: `ps`, `top`, `system`, `power`, `sensors`
  (`--extremes 60` samples for a minute and prints each reading's range),
  `ports`, `net` (the processes moving the most network traffic), `drivers`
  (system extensions and third-party kexts), `apps` (the installed apps, with
  `--sizes` to measure them), `devices` (USB, Thunderbolt, Bluetooth, audio and
  video), `inspect`, `threads` (one process's threads by CPU), `kill` and `du` (the Storage page's
  scan, as a table of a folder's largest items), with JSON output.

OpenTaskManager is light. Graphs, gauges and core tiles animate in Core
Animation's render server, and the process table moves rows in place instead
of rebuilding them, so the app itself uses only a few percent of one core.

## Build

You need **Xcode 27 or later** (the full app, not just the Command Line Tools):
the code uses Swift 6.4 standard library API, which Xcode 26 doesn't have. macOS
14 is the oldest system the app *runs* on, not the oldest that can build it; the
build Mac needs a macOS version that runs your Xcode. You also need
[XcodeGen](https://github.com/yonaskolb/XcodeGen) and
[SwiftLint](https://github.com/realm/SwiftLint).

```sh
brew install xcodegen swiftlint
xcodebuild -version   # Xcode 27 or later
swift --version       # Swift 6.4 or later
make build            # generate the Xcode project and build
make test             # run OTMKit and hostless app logic tests
make lint             # SwiftLint, strict
```

Other targets:

```sh
make run          # build and launch (quits any running OpenTaskManager first)
make test-app     # run just the hostless app logic tests
make coverage     # OTMKit tests with a per-file line coverage report
make cli          # build the otm tool; `make install-cli` copies it to /usr/local/bin
make release      # optimized build in .build/xcode/Build/Products/Release
make lint-automation  # actionlint and ShellCheck (`brew install actionlint shellcheck`)
make test-scripts     # release script checks; needs only bash, git and python3
```

The Makefile finds Xcode by itself even when `xcode-select` points at the
Command Line Tools. The Xcode project is generated from `project.yml` and isn't
checked in.

Builds are ad-hoc signed, so they run on the machine that built them. Signed
and notarized downloads need an Apple Developer account; they're on the
[roadmap](ROADMAP.md).

## Phone / Remote Companion (Android)

OpenTaskManager includes an optional local HTTPS companion server (**Settings →
Phone**) and a native Android companion app under [`android/`](android/README.md).
The server is **off by default**, generates a self-signed TLS certificate and
high-entropy bearer token with `0600` permissions, and displays a QR code so
the Android app pins the certificate automatically. The Android app connects
only over HTTPS. Remote process controls (Quit, Force Quit, Sample) and remote
benchmarks/speed tests are gated behind a separate Mac-side toggle.

## Update checks and release archives

Automatic update checks are **off by default**. Use OpenTaskManager → Check for
Updates… or Check Now in Settings at any time. The optional automatic setting
checks on launch or return to the app, at most once per 24 hours, including
failed attempts. There is no background timer. Checks use GitHub's
[latest stable release endpoint](https://docs.github.com/en/rest/releases/releases#get-the-latest-release)
without authentication, cookies or system readings. Drafts and prereleases are
excluded. A private repository or missing release reports “No public release”.
A newer version opens its release page; downloading and installing are manual.

From a clean, committed checkout:

```sh
make package VERSION=0.1.0
```

This builds an ad-hoc signed **Intel + Apple Silicon** app, verifies its signature
and architectures, and writes a ZIP and SHA-256 checksum under `dist/`. The ZIP
includes the GPL license, installation notes and source commit. Existing outputs
are never overwritten. Set `RELEASE_OUTPUT_DIR` to write elsewhere.

The Prepare release workflow validates and packages a stable version. A tag push
prepares a **draft** GitHub release; a manual run uploads an artifact and optionally
attaches a draft to an existing tag. A draft is attached only to the tag of the
commit that was built: the tag is checked before the build and again just before
the draft is created, so start a manual draft run from the tag itself (`make
test-scripts` covers that check). It never creates tags or publishes releases.
Developer ID signing, notarization and automatic installation remain planned.

## Disk lights and percentage scales

Settings → Disk activity lights enables separate R/W indicators beside the menu
bar CPU meter. Choose all physical disks or individual BSD device names; disk
images are excluded. The popup shows each disk separately. Lights describe the
last sampled interval, go idle when metrics pause, and reuse the existing sampler.
Show in menu bar must be enabled; with both settings on, closing the main window
keeps the app running. Reconnecting a device under a different BSD name requires
selecting it again, unless All physical disks is enabled.

Settings → Graph scales offers Auto or Fixed at 100% for CPU graphs and GPU-time
graphs. CPU includes cores, apps and History; GPU time includes the GPU page's apps
and the process inspector. The GPU page also has an Auto / 100% control. Utilization
and pressure percentages already use 100% bounds; rates, clocks and memory sizes
retain their own units and scaling. GPU time is GPU seconds per elapsed second,
not a hardware utilization reading.

## How it reads the system

Root isn't needed. Most figures come from public kernel and IOKit
interfaces: `libproc` and `proc_pid_rusage` for processes and energy,
`host_processor_info` for each core, `host_statistics64` for memory (using the
same arithmetic as Activity Monitor), IOKit for the GPU, disks and battery
telemetry, routing sockets for network counters, and each process's descriptor
table (`proc_pidfdinfo`) for its sockets. Startup items come from
the launchd property lists themselves, plus `launchctl list` and
`launchctl print` for what's loaded, running or disabled. Drivers come from
`systemextensionsctl list` and IOKit's `KextManagerCopyLoadedKextInfo`, with
`kmutil showloaded` as a fallback. The Apps page reads each bundle's
Info.plist, the Mach-O header of its executable, its code signature through
the Security framework (without validating the whole bundle, so notarization
isn't shown), and Spotlight's last-opened date. Attached devices come from
one `system_profiler -json` report, run when the System page opens. The Storage scan
walks folders with `FileManager`'s enumerator, asking for each file's
allocated size, link count and type in the same call, and keeps only each
folder's 200 largest items, so memory stays bounded on a full disk.

Power by part of the chip and clock speeds come from IOReport,
whole-system power, fan speeds and DC input voltage and current from
read-only SMC keys, and temperatures
from the HID event system's sensors. All three are undocumented, so
OpenTaskManager loads them at run time and shows "—" for anything a Mac
doesn't report.

macOS hides most details of other users' processes from unprivileged apps. For
those, OpenTaskManager falls back to `/bin/ps` for CPU and memory and marks the
rest as unavailable.

Nothing runs as root in the background, and no helper is installed.
Administrator rights are asked for one action at a time, through macOS's own
password prompt: to send a signal to another account's process (End Task,
Force Quit, Suspend and the rest, as `/bin/kill`) or change its priority
(`/usr/bin/renice`) once the ordinary attempt has been refused, and for
Connections' one-off `lsof` read of hidden sockets when you ask for it. Ending
a group, Startup's controls and app removal never ask. An optional privileged helper that lifts
the read limit for good is planned.

## Layout

```
App/                 SwiftUI + AppKit app (views, model, menu bar, settings)
Packages/OTMKit/     Sampling library, the otm CLI, and tests
scripts/             Icon renderer and other tooling
project.yml          XcodeGen project definition
```

## Contributing

Start with [CLAUDE.md](CLAUDE.md). It's written for coding agents, but it's the
fullest account of the project's rules: the performance budget, how missing and
unavailable readings are shown, process identity, and the UI conventions.
Before sending a change, run `make test` and `make lint`, plus `make
lint-automation` and `make test-scripts` for workflow or script changes.

## Relationship to other task managers

OpenTaskManager is an independent, clean-room project. It isn't affiliated with
Microsoft, with Apple, or with "Task Manager OG" for Mac, and it contains no
code, artwork or other assets from any of them. The layout follows the familiar
Windows Task Manager conventions; everything here was written from scratch.

## License

[GPL-3.0](LICENSE).
