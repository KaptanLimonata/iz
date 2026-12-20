# İz

**İz** (Turkish for *trace*) is a personal life-tracking app for Android that Claude can read and write.
You record your life on the phone (sleep, mood, water, weight, meals, reading, sport, work and other sessions,
places) and the phone collects a few things passively (screen time, notification count, steps and watch sleep via
Health Connect). A small server on your own Windows PC lets Claude, both Claude Code on the PC and claude.ai on
the web or phone, look at the same data, answer questions about it and add or fix records, with every change
backed up and undoable.

The data never goes to a cloud service of ours or anyone else's: it lives on the phone and on your own PC. The
only network path is between your phone and your PC, over your own Tailscale network.

> The app's interface and the design/architecture documents are in Turkish. The code, comments and this README
> are in English. The step-by-step setup guide is in Turkish: [docs/KURULUM.md](docs/KURULUM.md).

## What it does

- **Sky home screen ("Takımyıldız").** Every field is a star in a fixed place; a star glows when it has a record
  today; a line between two related fields lights up when both have one. Tap a star to record, hold it to start or
  stop a session.
- **Fields out of the box.** Sleep (bed/wake sessions plus the watch's sleep record), mood (a two-axis colour
  spectrum, four rhythm reminders a day), water, weight, steps, screen time, notification count, location (province
  and district stays, imported from a Google Maps Timeline export or entered by hand) and sessions: reading, meals
  (with a food catalog and calories), sport, work, shower, chores, hobby.
- **Status.** A daily read of four dimensions with one plain sentence each, computed on the phone from your own
  usual values (`architecture/status.md`).
- **Relations.** Four views that connect fields (morning colour and the night, sleep and the day's rhythm, steps and
  places, last screen and falling asleep).
- **Backup and export.** Full JSON backup and restore, CSV per field, import of a sleep diary text and a location
  text (see `example/`).
- **Claude connection.** An MCP server (`bridge/`) with 18 tools (`list_trackers`, `get_day`, `get_records`,
  `get_status`, `find_foods`, `add_session`, `add_instant`, `edit_record`, `delete_record`, `undo_operation`, …).
  Records Claude adds are marked with a small peach spark in the app.

## How it fits together

```
 Phone (İz, Kotlin/Compose/Room)                     Your Windows PC
 ┌──────────────────────────────┐   USB (adb)        ┌───────────────────────────────────────┐
 │ Room database (the truth)    │◄──────────────────►│ IzBridge (C#/.NET 10, MCP server)      │
 │ content provider (bridge API)│                    │  127.0.0.1:47801  local MCP  ◄── Claude Code
 │ sync rounds ────────────────────── Tailscale ───► │  127.0.0.1:47803  phone sync (via Serve :8443)
 └──────────────────────────────┘   (tailnet only)   │  127.0.0.1:47802  remote MCP ◄── Tailscale Funnel :443
                                                     │                                ◄── claude.ai connector
                                                     │ encrypted copy, queue, backups, undo (DPAPI)       │
                                                     └───────────────────────────────────────┘
```

- When the phone is on USB, the bridge talks to İz through `adb` and İz's content provider.
- When it is not, İz sends sync rounds over the tailnet; the bridge keeps an encrypted copy so Claude can still read,
  and queues writes until the phone comes back.
- claude.ai reaches the bridge through Tailscale Funnel. That entry needs a random key in the URL **and** a client
  address inside Anthropic's published outbound ranges; it can be switched off from the app at any time.

Details: [architecture/claude-bridge.md](architecture/claude-bridge.md) (bridge, security, sync),
[architecture/tracking.md](architecture/tracking.md) (fields, rules, data model),
[architecture/code-map.md](architecture/code-map.md) (where everything is in the code).

## Privacy model

- No accounts, no analytics, no third-party SDK that sends data. The only network target of the app is your own PC on
  your tailnet; `tools/apk_scan.py` checks every release APK against this (permissions, dependencies, hosts).
- Keys are generated on first run on your machine (bridge tokens are DPAPI-encrypted under `%LOCALAPPDATA%\IzBridge`;
  the phone's sync key is wrapped by Android Keystore). Nothing secret is in this repository.
- Treat the claude.ai connector address like a password: whoever has it can use your data through Claude. Keep the
  remote connection off when you don't use it, and rotate the key (`IzBridge.exe duet rotate-key`) if it leaked.

## Quick start

Requirements: Windows 10/11, JDK 17+ (developed with 25), Android SDK (platform 37, build-tools), .NET 10 SDK,
an Android 8.0+ phone (developed on a Xiaomi 13T, Android 15), optionally Tailscale and a Claude account.

```powershell
# 1. Build the app (android/local.properties must point to your SDK: sdk.dir=C\:\\Users\\you\\AppData\\Local\\Android\\Sdk)
cd android
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease
# without keystore/keystore.properties the release APK is signed with the debug key; see the guide to make your own

# 2. Install on the phone
adb install -r app\build\outputs\apk\release\app-release.apk

# 3. Install the bridge and register it with Claude Code
setx IZ_PHONE_SERIAL <serial from "adb devices">
powershell -ExecutionPolicy Bypass -File ..\bridge\install.ps1
```

Then in Claude Code ask, for example, *"İz'de bugün neler var?"* (the `iz` MCP server is registered by the script).
For the remote connection (claude.ai), phone sync over Tailscale and everything else, follow
[docs/KURULUM.md](docs/KURULUM.md).

## Repository layout

| Path | What |
|---|---|
| `android/` | The app: Kotlin, Jetpack Compose, Room; unit tests (`src/test`) and device tests (`src/androidTest`) |
| `bridge/` | IzBridge, the MCP server and CLI (C#, .NET 10) with xunit tests; `install.ps1` / `uninstall.ps1` |
| `architecture/` | Design decisions and rules (Turkish) |
| `design/` | The clickable HTML prototype of the UI, design tokens, fonts (OFL) and sounds |
| `tools/` | Food catalog builder, district map builder (Rust), sound generator, APK privacy scan, emulator helpers |
| `example/` | Invented sample data in the app's import formats (sleep diary, location stays) |
| `docs/` | Setup guide and how the project was built (Turkish) |

## Tests

```powershell
cd android; .\gradlew.bat :app:testDebugUnitTest            # JVM unit tests
cd android; .\gradlew.bat :app:connectedDebugAndroidTest    # device/emulator tests (Pixel 8 API 35 emulator used)
cd bridge;  dotnet test IzBridge.Tests                      # bridge tests
```

## How it was built

İz was written by several cooperating Claude Code sessions (a lead, two developers, an architect and a designer)
under one person's direction, with a written method: one open-work board, test-first changes, every "done" verified
by the lead's own run, a privacy scan before each release, and decisions recorded in `architecture/`. The guide
describes the method in [docs/KURULUM.md#nasıl-geliştirildi](docs/KURULUM.md#nasıl-geliştirildi).

## Limitations

- The UI is Turkish only, and some rules are Türkiye-specific (province/district map, food catalog).
- The PC side is Windows-only (DPAPI, Task Scheduler, PowerShell scripts).
- Passive sources were measured on one device (Xiaomi 13T, HyperOS 2); other phones may need adjustments
  (`architecture/passive-sources.md`).

## License

[MIT](LICENSE) for the code. Third-party material keeps its own licence:

- Fonts (Barlow, IBM Plex; `design/iz2/fonts`, `android/app/src/main/res/font`): SIL Open Font License 1.1
  (`design/iz2/fonts/OFL-*.txt`).
- Province and district boundaries in `android/app/src/main/assets/districts.bin`: COD-AB Türkiye (General Command of
  Mapping, via HDX OCHA), CC BY-IGO; the source and licence are also written into the file (`tools/districts`).
- Food energy values in `android/app/src/main/assets/foods.json`: USDA FoodData Central (CC0 1.0) and Anses Ciqual
  (Licence Ouverte / Open Licence); citations in `tools/catalog/source/meta.json`.
