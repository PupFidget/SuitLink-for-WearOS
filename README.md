# SuitLink for Wear OS

> [!CAUTION]
> **WORK IN PROGRESS — NOT RECOMMENDED FOR USE YET.**
> This project is unfinished alpha software (`v0.1.0-alpha`). Features are incomplete, APIs and layouts can change, and bugs are expected. **Do not install or rely on this release for everyday use yet.**

An unofficial companion app, watch face, and quick-glance widget for Wear OS that shows live player status from Star Citizen 5.0 LIVE.

> This project is unofficial and independent. Roberts Space Industries and Cloud Imperium Games do not endorse or support it.

## Screenshots

| Watch Face (`SuitLink HUD`) | Physical Status | Suit & Environment | Location & Contract |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/watch-face.png" width="180" alt="SuitLink HUD watch face" /> | <img src="docs/screenshots/wear-app-physical.png" width="180" alt="SuitLink Wear OS app - Physical Status" /> | <img src="docs/screenshots/wear-app-environment.png" width="180" alt="SuitLink Wear OS app - Suit & Environment" /> | <img src="docs/screenshots/wear-app-location.png" width="180" alt="SuitLink Wear OS app - Location & Contract" /> |

## Quick Start

1. Open Star Citizen 5.0 LIVE and open **Options > Comms, FOIP, VR & Head Tracking**.
2. Set **Game Telemetry** to **Yes** and copy your **Game Telemetry Passphrase**.
3. Run the Windows relay configuration wizard on your gaming PC:
   ```powershell
   .\sc-wear-relay.exe --configure
   ```
   Or build and run it from source:
   ```powershell
   cd windows-relay
   cargo run --release -- --configure
   ```
   Use the menu to auto-discover or paste your passphrase, adjust the LAN port, coalesce interval, or max clients, rotate keys, and start the relay.
4. Install the Android Phone Companion (`phone-app`), Wear OS app (`wear-app`), and Watch Face (`watch-face`) APKs on your devices (Wear OS 5 or later).
5. Open the Android Phone Companion app, tap **Pair PC Relay**, scan or paste the pairing payload (`sc-wear-relay.exe --show-pairing` or `--show-pairing-json`), and tap **Start Bridge**.
6. Open **SuitLink** on your watch or select the **SuitLink HUD** watch face in your Wear OS app to view live player vitals, environment readings, location, and tracked contract progress.

## Windows Relay CLI Commands

`sc-wear-relay.exe` stores non-secret settings in `%LOCALAPPDATA%\StarCitizenWearRelay\config.toml` and encrypts secrets with Windows DPAPI.

| Command | Action |
| --- | --- |
| `--configure` | Open the interactive setup wizard. |
| `--status` | Show current settings and secret status (secrets and user paths redacted). |
| `--auto-discover` | Read `server.game.telemetry.passphrase` from `USER.cfg` and save it with DPAPI. |
| `--set-passphrase` | Paste the Game Telemetry Passphrase via stdin and save it with DPAPI. |
| `--show-pairing` | Print the terminal QR code and pairing summary. |
| `--show-pairing-json` | Print raw JSON pairing details for copy/paste. |
| `--port <1024-65535>` | Save the LAN `wss://` listen port. |
| `--coalesce-ms <100-5000>` | Save the minimum interval between snapshots. |
| `--max-clients <1-8>` | Save the maximum concurrent phone connections. |
| `--game-dir <PATH>` | Set a custom Star Citizen channel folder for `USER.cfg` discovery. |
| `--clear-game-dir` | Clear the custom Star Citizen channel folder. |
| `--rotate-token` | Generate a new phone pairing token (requires re-pairing). |
| `--rotate-cert` | Generate a new TLS certificate and DPAPI private key (requires re-pairing). |
| `--reset-config` | Restore default `config.toml` values while keeping saved secrets. |

## What This Project Includes

- **Windows Telemetry Relay (`windows-relay/`):** A low-RAM Rust relay built on CIG's official `sc-telemetry-client`, `sc-field-catalog`, and `sc-telemetry-proto` crates (`sc-5.0.4`). It connects locally to `127.0.0.1:2942`, encrypts secrets with Windows DPAPI, supports safe `USER.cfg` passphrase auto-discovery, stops retries immediately on `UNAUTHENTICATED`, coalesces 20 Hz frames to 1–2 Hz, and serves the paired Android phone over pinned LAN WebSocket (`wss://`).
- **Android Phone Companion (`android/phone-app/`):** A Material 3 Expressive Android app that pairs with the Windows relay, stores pairing credentials in Android Keystore, forwards player telemetry to the watch over the Wear OS Data Layer API (Bluetooth LE), and configures Watch App stats, colour themes, units, and haptic alerts.
- **Wear OS Watch App (`android/wear-app/`):** A `wear-compose-m3` circular HUD with a 2×3 curved pod grid for **Physical Status** and **Suit & Environment**, a full-width **Location & Contract** page, on-watch settings, rotary crown scrolling, cooldown-gated haptic hazard alerts, and Always-On Display (AOD) support.
- **Watch Face & Complications (`android/watch-face/` + `android/wear-app/`):** A declarative Watch Face Format (WFF 2+) watch face (**SuitLink HUD**) with 8 editable complication slots (4 solid curved bezel progress arcs and 4 beveled curved HUD pods), center time, date, optional 5-segment watch battery bar, 5 colour themes, and dynamic `<USERNAME> // <STATUS>` footer—editable in the official Wear OS, Pixel Watch, or Galaxy Wearable app. Paired with 8 `SuspendingComplicationDataSourceService` providers (**Health**, **Blood O2**, **Heart Rate**, **Hydration**, **Nutrition (`NTR`)**, **Environment**, **Location/Contract**, and **Player Status**).
- **Wear OS Quick-Glance Widget (`android/wear-app/`):** A Glance Wear (`GlanceWearWidget`) widget with `TileService` coexistence for Wear OS 5 and 6 devices.

## Player Telemetry Fields Displayed

- **Physical Status:** Health %, Blood Oxygen (`O2 %`), Hydration (`HYD %`), Nutrition (`NTR %`), Heart Rate (`BPM`), Body Temperature (°C/°F), Intoxication level (`SOBER`, `MILD`, `INTOX`, `OVERDOSE`).
- **Suit & Environment:** Atmosphere (`SAFE` / `HAZARD`), Ambient Radiation (`R/s`), External Temperature (°C/°F), Pressure (`hPa`), Gravity (`G`), Toxicity.
- **Location & Contract:** Star system, posture, local area, Jurisdiction, Armistice / Open zone status, CrimeStat, aUEC balance, and active tracked contract title and objective.

## Privacy & Security

- Your Star Citizen Game Telemetry Passphrase stays on your Windows PC (encrypted with Windows DPAPI).
- Telemetry travels on your local network (PC to phone over SHA-256 certificate-pinned `wss://`) and Bluetooth link (phone to watch over Wear OS Data Layer API).
- Release APKs in `v0.1.0-alpha` are unsigned alpha builds for inspection and testing only.
- See [PRIVACY_POLICY.md](PRIVACY_POLICY.md) for the full local-only data policy.

## Licensing

- Official Star Citizen SDK crates (`sc-5.0.4`) use the **Star Citizen Developer Terms and Licence** — see [LICENSES/LicenseRef-StarCitizen-Developer-Terms.txt](LICENSES/LicenseRef-StarCitizen-Developer-Terms.txt) and [NOTICE](NOTICE).
- Chakra Petch fonts use the SIL Open Font License 1.1 — see [LICENSES/OFL-1.1-ChakraPetch.txt](LICENSES/OFL-1.1-ChakraPetch.txt).
- Third-party dependencies are listed in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
- This project is free and non-commercial.
