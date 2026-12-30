# Sensors & Complications

This page lists every player telemetry data point displayed by the SuitLink Wear OS app and every watch-face complication provider available in SuitLink.

Back to [README](../README.md).

## Wear OS Watch App Data Points

SuitLink organizes live Star Citizen 5.0 LIVE (`sc.game.telemetry.v1`) player status across three HUD pages, a shared pilot footer, system-message screens, and a quick-glance widget/tile. Unavailable or offline readings display as `---`.

### Physical Status Page

| Label | Data Point | Format / Unit | Warning & Critical Semantics |
| --- | --- | --- | --- |
| **HEALTH** | Actor health | `%` (`0–100%`) | Warning at `≤ 50%`; hazard at `≤ 25%` or incapacitated |
| **BLOOD O₂** | Blood oxygen saturation | `%` (`0–100%`) | Hazard at `≤ 35%` |
| **HYD** | Hydration (thirst) | `%` (`0–100%`) | Warning at `≤ 25%` |
| **NTR** | Nutrition (hunger) | `%` (`0–100%`) | Warning at `≤ 25%` |
| **PULSE** | Heart rate | `bpm` | Tabular integer readout |
| **BODY** | Internal body temperature | `°C` | Celsius readout (`1` decimal) |

### Suit & Environment Page

| Label | Data Point | Format / Unit | Warning & Critical Semantics |
| --- | --- | --- | --- |
| **ATMOS** | Breathable atmosphere | `SAFE` / `HAZARD` | `SAFE` uses safe accent; `HAZARD` uses hazard accent |
| **RAD** | Ambient radiation rate | `R/s` (2 decimals) | Hazard at `≥ 0.70 R/s` |
| **EXT TEMP** | External ambient temperature | `°C` | Cold accent `< -20°C`; warning `> 40°C`; hazard `> 60°C` |
| **PRESS** | Ambient atmospheric pressure | `hPa` | Integer hectopascal readout |
| **GRAV** | Local gravity | `G` (2 decimals) | Decimal G-force readout |
| **TOX** | Intoxication level | `SOBER` / `MILD` / `INTOX` / `OVERDOSE` | Warning at `MILD`/`INTOX`; hazard at `OVERDOSE` |

### Location & Contract Page

| Tile | Data Point | Format / Details |
| --- | --- | --- |
| **Location Hero** | Star system & posture | Meta line (e.g., `STANTON • ON FOOT`), posture values `ON FOOT`, `EVA`, or `SEATED` |
| **Location Hero** | Local area | Scrolling marquee headline when active on screen (e.g., `AREA18`, `NYX I`) |
| **Law Wing** | Jurisdiction & zone | Jurisdiction header with `ARMISTICE` (safe accent) or `OPEN` (warning accent) |
| **Crime Wing** | CrimeStat | `CLEAN` (`0`, safe accent) or `CS 1`–`CS 5` (hazard accent) |
| **Contract Pod** | Tracked contract | Title with objective progress counter (e.g., `PRIORITY CARGO 1/2`) and scrolling objective text |

### Shared Footer & System-Message States

- **Pilot Status Footer:** Displays the player handle (up to 12 uppercase characters) and connection state (`ACTIVE`, `STANDBY`, or `DISCONNECTED`) across Pages 0–2.
- **System-Message Pod:** Shown in place of live HUD pods when telemetry is unavailable:
  - `PHONE OFFLINE` — `Connect watch to phone`
  - `BRIDGE STOPPED` — `Start Bridge on phone`
  - `BRIDGE ACTIVE` — current redacted connection detail from the phone bridge
  - `AUTH REQUIRED` — `Check passphrase on phone`
  - `UPLINK STANDBY` — `Star Citizen in menu`
  - `LOADING UNIVERSE` — `Waiting for character...`

### Quick-Glance Widget & Tile

The Glance Wear widget (`GlanceWearWidget`) and coexistence `TileService` show:

- **Small widget:** `HP %` bar, `O₂ %` bar, and live/offline header.
- **Large widget:** Adds atmosphere (`SAFE` / `HAZARD`), external temperature (`°C`), local area (up to 10 characters), and `<HANDLE> // <STATUS>` footer.

## Watch Face Complications (All 19 Providers)

All 19 complication providers run inside `wear-app` as `SuspendingComplicationDataSourceService` components. They work on **SuitLink Watch Face** and on any other Wear OS watch face that supports standard complication types.

| # | Picker Name | Short Title | Supported Types | Example Readout | Default `SuitLink Watch Face` Slot |
| --- | --- | --- | --- | --- | --- |
| 1 | **SuitLink Health** | `HP` | `RANGED_VALUE`, `GOAL_PROGRESS`, `SHORT_TEXT` | `97%` | Slot 5 (Upper-Left Pod) |
| 2 | **SuitLink Blood O2** | `O₂` | `RANGED_VALUE`, `GOAL_PROGRESS`, `SHORT_TEXT` | `100%` | Slot 1 (Top-Left Arc) |
| 3 | **SuitLink Heart Rate** | `HR` | `RANGED_VALUE`, `SHORT_TEXT` | `60 BPM` (`0–220 BPM` range) | Slot 7 (Lower-Left Pod) |
| 4 | **SuitLink Hydration** | `HYD` | `RANGED_VALUE`, `GOAL_PROGRESS`, `SHORT_TEXT` | `50%` | Slot 2 (Top-Right Arc) & Slot 6 (Upper-Right Pod) |
| 5 | **SuitLink Nutrition** | `NTR` | `RANGED_VALUE`, `GOAL_PROGRESS`, `SHORT_TEXT` | `88%` | Slot 3 (Bottom-Left Arc) |
| 6 | **SuitLink Environment** | `ATMO` | `SHORT_TEXT`, `LONG_TEXT` | `SAFE` / `SAFE • 20.0°C` | Slot 8 (Lower-Right Pod) |
| 7 | **SuitLink Location / Contract** | — | `LONG_TEXT`, `SHORT_TEXT` | `Area18` / `Stanton • Area18` | — |
| 8 | **SuitLink Pilot Status** | — | `LONG_TEXT`, `SHORT_TEXT` | `SUITLINK // ACTIVE` | Slot 4 (Bottom Curved Footer) |
| 9 | **SuitLink Body Temp** | `BODY` | `SHORT_TEXT`, `RANGED_VALUE` | `37.0°C` (`30–45°C` range) | — |
| 10 | **SuitLink External Temp** | `EXT` | `SHORT_TEXT`, `RANGED_VALUE` | `20.0°C` (`-100–150°C` range) | — |
| 11 | **SuitLink Radiation** | `RAD` | `RANGED_VALUE`, `SHORT_TEXT` | `0.02 R/s` (`0–2 R/s` range) | — |
| 12 | **SuitLink Pressure** | `PRES` | `RANGED_VALUE`, `SHORT_TEXT` | `1013 hPa` (`0–2000 hPa` range) | — |
| 13 | **SuitLink Gravity** | `GRAV` | `RANGED_VALUE`, `SHORT_TEXT` | `1.00 G` (`0–3 G` range) | — |
| 14 | **SuitLink Intoxication** | `TOX` | `RANGED_VALUE`, `SHORT_TEXT` | `SOBER` (`0–3` range) | — |
| 15 | **SuitLink CrimeStat** | `CS` | `RANGED_VALUE`, `GOAL_PROGRESS`, `SHORT_TEXT` | `CLEAN` (`0–5` range) | — |
| 16 | **SuitLink Jurisdiction** | `LAW` | `SHORT_TEXT`, `LONG_TEXT` | `ARMISTICE` / `ArcCorp • ARMISTICE` | — |
| 17 | **SuitLink aUEC Balance** | `aUEC` | `SHORT_TEXT`, `LONG_TEXT` | `820.8K` / `820,817 aUEC` | — |
| 18 | **SuitLink Posture** | `MODE` | `SHORT_TEXT` | `ON FOOT` / `EVA` / `SEATED` | — |
| 19 | **SuitLink Contract** | `OBJ` | `GOAL_PROGRESS`, `LONG_TEXT`, `SHORT_TEXT` | `1/2` / `Priority Cargo • 1/2` | — |

## SuitLink Watch Face Behavior

- **8 customizable slots:** Slots 1–3 are curved bezel progress arcs, Slot 4 is the curved bottom pilot footer, and Slots 5–8 are the 4 beveled inner HUD pods.
- **Native watch battery arc:** The bottom-right outer bezel arc displays the watch battery directly from Wear OS (`BAT: [BATTERY_PERCENT]%`).
- **Animated heart-rate EKG:** Heart-rate pods animate an EKG trace matched to live BPM in interactive mode and show a static dimmed icon in ambient mode.
- **Tap shortcuts:** Tapping any SuitLink complication opens its corresponding **SuitLink HUD** page (Physical Status, Suit & Environment, or Location & Contract). Tapping the 12 o'clock `SUITLINK // STATUS` header opens **SuitLink HUD** on Physical Status.
- **Offline handling:** When disconnected or in standby, complications return `---` (and ranged gauges reset to their minimum value).
- **Battery-safe refresh cadence:** Providers update via push (`UPDATE_PERIOD_SECONDS = 0`) with per-provider dirty checks: routine changes are capped at once every `20 s`, and critical hazard or connection-state transitions debounce to `2 s`.
