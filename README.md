# SuitLink for Wear OS

> [!CAUTION]
> **WORK IN PROGRESS — NOT RECOMMENDED FOR USE YET.**
> This project is unfinished alpha software (`v0.3.1-alpha`). Features are incomplete, APIs and layouts can change, and bugs are expected. **Do not install or rely on this release for everyday use yet.**

An unofficial companion app, watch face, and quick-glance widget for Wear OS that shows live player status from Star Citizen 5.0 LIVE.

> This project is unofficial and independent. Roberts Space Industries and Cloud Imperium Games do not endorse or support it.

## Screenshots

| Watch Face (`SuitLink Watch Face`) | Physical Status | Suit & Environment | Location & Contract |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/watch-face.png" width="180" alt="SuitLink Watch Face" /> | <img src="docs/screenshots/wear-app-physical.png" width="180" alt="SuitLink HUD - Physical Status" /> | <img src="docs/screenshots/wear-app-environment.png" width="180" alt="SuitLink HUD - Suit & Environment" /> | <img src="docs/screenshots/wear-app-location.png" width="180" alt="SuitLink HUD - Location & Contract" /> |

## Quick Start

1. Open Star Citizen 5.0 LIVE and go to **Options > Comms, FOIP, VR & Head Tracking**.
2. Configure these settings:
   - **Game Telemetry:** `Yes`
   - **Local Services Access:** `External` (`grpc.client.server.external = 1`)
   - **Game Telemetry Actions:** `No`
3. Click **Game Telemetry Passphrase** to copy your passphrase.
4. Install the Android Phone Companion (`phone-app`), Wear OS app (`wear-app`), and Watch Face (`watch-face`) APKs on your devices (Wear OS 5 or later).
5. Open **SuitLink Companion** on your Android phone, tap **Connect PC**, tap **Scan LAN** (or enter your gaming PC's private LAN or VPN IP address, port `2942`) and your Game Telemetry Passphrase, then tap **Save**.
6. Tap **Start Bridge** on your phone.
7. Open **SuitLink HUD** on your watch or select **SuitLink Watch Face** in your Wear OS app to view live player vitals, environment readings, location, and tracked contract progress.

Having trouble connecting? See [Connection Troubleshooting](docs/troubleshooting.md).

## Contents

- [Screenshots](#screenshots)
- [Quick Start](#quick-start)
- [What This Project Includes](#what-this-project-includes)
- [Headline Sensors & Complications](#headline-sensors--complications)
- [Documentation Index](#documentation-index)
- [Privacy & Security](#privacy--security)
- [Licensing](#licensing)

## What This Project Includes

- **Android Phone Companion (`android/phone-app/`):** A Material 3 Expressive Android app that connects directly to Star Citizen 5.0 LIVE's External gRPC telemetry stream (`sc.game.telemetry.v1`, port `2942`) over a private LAN or VPN. It stores connection details in Android Keystore (`AES/GCM`), validates hosts against private LAN/VPN ranges, decodes player-only Proto3 frames, coalesces 20 Hz updates down to 1–2 Hz, forwards snapshots to the watch over the Wear OS Data Layer API (Bluetooth LE), and configures Watch App stats, colour themes, and haptic alerts.
- **Shared Telemetry Protocol (`android/shared-protocol/`):** Kotlin serialization models for Star Citizen 5.0 player-only telemetry (`PlayerTelemetrySnapshot`, `GameConnectionConfig`, `SuitLinkConfig`, `ThemePreset`, `AlertConfig`) and zero-sentinel formatting.
- **Wear OS Watch App (`android/wear-app/`):** A `wear-compose-m3` circular HUD (**SuitLink HUD**) with a 2×3 curved pod grid for **Physical Status** and **Suit & Environment**, a full-width **Location & Contract** page, on-watch settings, rotary crown scrolling, cooldown-gated haptic hazard alerts, and Always-On Display (AOD) support.
- **Watch Face & Complications (`android/watch-face/` + `android/wear-app/`):** A declarative Watch Face Format (WFF 2+) watch face (**SuitLink Watch Face**) with 8 editable complication slots (4 solid curved bezel progress arcs and 4 beveled curved HUD pods), center time, date, 12 o'clock header tap shortcut to the watch app, 5 full-face 5-channel colour themes, and dynamic `<USERNAME> // <STATUS>` footer—editable in the official Wear OS, Pixel Watch, or Galaxy Wearable app. Paired with 19 `SuspendingComplicationDataSourceService` providers covering every live player telemetry field.
- **Wear OS Quick-Glance Widget (`android/wear-app/`):** A Glance Wear (`GlanceWearWidget`) widget with `TileService` coexistence for Wear OS 5 and 6 devices.

## Headline Sensors & Complications

- **Vitals:** Health (`%`), Blood Oxygen (`O₂ %`), Hydration (`HYD %`), Nutrition (`NTR %`), Heart Rate (`bpm`), Body Temp (`°C`), Intoxication.
- **Suit & Environment:** Atmosphere (`SAFE` / `HAZARD`), Radiation (`R/s`), External Temp (`°C`), Pressure (`hPa`), Gravity (`G`).
- **Location & Mission:** Star system, posture (`ON FOOT` / `EVA` / `SEATED`), local area, Jurisdiction & Armistice/Open zone, CrimeStat, aUEC Balance, and Tracked Contract progress.

See the full list of app data points, thresholds, and all 19 watch-face complications in [Sensors & Complications](docs/sensors-and-complications.md).

## Documentation Index

| Document or file | Purpose |
| --- | --- |
| [Sensors & Complications](docs/sensors-and-complications.md) | Complete list of watch-app data points, thresholds, widget fields, and all 19 complication providers |
| [Connection Troubleshooting](docs/troubleshooting.md) | Fix timeouts, `netstat` port `2942` checks, Windows Firewall rules, router isolation, passphrase format, and watch bridge status |
| [Changelog](CHANGELOG.md) | Release history and notable changes across alpha versions |
| [Privacy Policy](PRIVACY_POLICY.md) | Local-only data handling, Keystore encryption, and network policy |
| [Third-Party Licenses](THIRD_PARTY_LICENSES.md) | Licenses for bundled fonts, SDK schemas, and software dependencies |

## Privacy & Security

> [!WARNING]
> **Trusted Network Required:** Star Citizen's built-in External gRPC service (`grpc.client.server.external = 1`) requires your passphrase but sends telemetry over unencrypted HTTP/2 (`h2c`). Use it only on a trusted private Wi-Fi network or VPN, and keep **Game Telemetry Actions** set to **No**.

- SuitLink restricts connections to private LAN and VPN addresses (RFC1918, CGNAT/Tailscale `100.64.0.0/10`, link-local, loopback, single-label hostnames, and `.local`/`.lan`/`.home.arpa`/`.ts.net`).
- Your Game Telemetry Passphrase is encrypted at rest inside **Android Keystore (`AES/GCM`)** on your phone and stays off your watch.
- Telemetry travels strictly across your private network (PC to phone) and Bluetooth link (phone to watch over Wear OS Data Layer API).
- Alpha releases (`v0.3.1-alpha`) include signed R8 `-sideload.apk` builds and unsigned `-release-unsigned.apk` builds for inspection and testing.
- See [PRIVACY_POLICY.md](PRIVACY_POLICY.md) for the full local-only data policy.

## Licensing

- Star Citizen telemetry schema (`sc.game.telemetry.v1`, tag `sc-5.0.4`) uses the **Star Citizen Developer Terms and Licence** — see [LICENSES/LicenseRef-StarCitizen-Developer-Terms.txt](LICENSES/LicenseRef-StarCitizen-Developer-Terms.txt) and [NOTICE](NOTICE).
- Chakra Petch fonts use the SIL Open Font License 1.1 — see [LICENSES/OFL-1.1-ChakraPetch.txt](LICENSES/OFL-1.1-ChakraPetch.txt).
- Third-party dependencies are listed in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
- This project is free and non-commercial.
