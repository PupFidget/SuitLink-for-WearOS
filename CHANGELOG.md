# Changelog

All notable changes to this project will be documented in this file.

## [Unreleased]

### Added
- **11 Additional Watch-Face Complication Providers (`android/wear-app/`):** Expanded SuitLink from 8 to 19 customizable `SuspendingComplicationDataSourceService` providers (`Body Temp`, `External Temp`, `Radiation`, `Pressure`, `Gravity`, `Intoxication`, `CrimeStat`, `Jurisdiction`, `aUEC Balance`, `Posture`, and `Tracked Contract`) with 11 original `14dp × 14dp` monochrome vector icons, per-provider dirty-checked refresh throttling in `ComplicationRefreshCoordinator`, and expanded `WearPerformanceContractTest` coverage.
- **Sensors & Complications Documentation & README Index (`docs/sensors-and-complications.md`, `README.md`):** Added `docs/sensors-and-complications.md` listing every Wear OS app data point, widget field, and all 19 watch-face complications, plus **Contents**, **Headline Sensors & Complications**, and **Documentation Index** sections in `README.md`.

## [0.3.1-alpha] - 2026-12-26

> **Work in Progress:** Alpha prerelease eliminating Wear OS tab-swap lag, adding signed R8 `sideload` APKs, adding a 12 o'clock watch-face app-launch shortcut, and enlarging watch-face curved typography. Not recommended for everyday installation or use yet.

### Added
- **Watch-Face App-Launch Shortcut (`android/watch-face/`, `android/wear-app/`):** Added an invisible, tightly bounded `180 × 64` WFF `<Launch>` tap target over the 12 o'clock `SUITLINK // STATUS` header (`watchface.xml`, hidden in ambient mode) that opens `MainActivity` without occupying a complication slot, guarded by `WatchFaceSpecContractTest`.
- **Signed R8 `sideload` Build Type (`android/phone-app/`, `android/wear-app/`, `android/watch-face/`):** Added a `sideload` build type (`initWith(release)` signed with the local debug keystore for in-place upgrades and Wear OS Data Layer certificate parity), plus `WatchBridgeState` serializer R8 ProGuard keep rules in `android/wear-app/proguard-rules.pro`.
- **Bridge Deduplication Regression Test (`android/wear-app/`):** Added `WearPerformanceContractTest.liveSnapshotTicksDoNotBumpBridgeStateWhenSemanticallyUnchanged` sharing `WearBridgeStateContractTest`'s DataStore test context to avoid Windows JVM delegate collisions.

### Changed
- **Watch App Tab-Swap Performance (`android/wear-app/`):**
  - Kept all 4 fixed tabs composed in `HorizontalPager` (`beyondViewportPageCount = 3`, `key = { it }`) to remove drag-start composition freezes and mid-swipe prefetch stalls.
  - Hoisted a single shared `SuitLinkBackdrop(isAmbient, showReticle = false)` behind `HorizontalPagerScaffold`, replaced per-page backdrops on Pages 0–2 with lightweight `SuitLinkSideReticleTicks`, and removed opaque per-page `.background(Color.Black)` layers on Pages 0–3.
  - Replaced all 3 nested `BoxWithConstraints` subcompositions (`SuitLinkLocationLayout`, `SuitLinkSixPodGrid`, `SuitLinkSystemStatusPod`) with a zero-subcomposition custom `Layout` (`HudNormalizedBox` + `Modifier.hudSlot`).
  - Split pod frame `drawWithCache` into `@Immutable` `SixPodFramesLayer` (`PodFrameKey` / `PodFramesState`) so live vital text updates never rebuild pod `Path` objects.
  - Moved `isLocationActive` `derivedStateOf` inside `LocationPageHost`, deferred `bridgeStateFlow.collectAsState()` inside `OfflineStatusPod` (offline-only), and short-circuited `_bridgeState.update` in `WearTelemetryRepository.onLiveSnapshotReceived` with `bridgeStateSemanticallyEquals`.
  - Removed unused `material-icons-extended` and `compose-navigation3` dependencies from `android/wear-app/build.gradle.kts`.
- **Watch-Face Legibility & Proportions (`android/watch-face/`, `android/wear-app/`):**
  - Enlarged top header to `SUITLINK // STATUS` (`17.5 px`, `Ø416`, matching the 12 o'clock framing brackets).
  - Enlarged all 4 outer bezel gauge labels (`O₂`, `HYD`, `NTR`, `BAT`) from `16.5 px` (`Ø365`) to `21 px` (`Ø374`).
  - Enlarged bottom pilot footer (`Slot 4`) from `10.5 px` (`Ø336`, `208°..152°`, `14 × 14` icon at `(218, 366)`) to `15.5 px` (`Ø344`, `218°..142°`, `18 × 18` icon at `(216, 352)`, `BoundingArc` `thickness="92"`).
  - Updated matching geometry and label assertions in `WatchFaceSpecContractTest`.

### Fixed
- **Watch-Face Lower-Pod Text Centering (`android/watch-face/`):** Centered Heart Rate pod (Slot 7: text `x="11" width="77"`, `16 px`, icon `x="32"`) and mirrored Environment pod (Slot 8: text `x="8" width="77"`, icon `x="36"`) inside their curved lower-pod interiors (`x = 11..88` midpoint `49.5` at `y = 49` for `pod_lower_left_fill.png`).

## [0.3.0-alpha] - 2026-12-26

> **Work in Progress:** Alpha prerelease featuring the redesigned full-face-themed watch face, full-stack Wear OS performance optimizations, curved Location tab, and hardened phone-to-watch sync. Not recommended for everyday installation or use yet.

### Added
- **Phone Connection Diagnostics & Tests (`android/phone-app/`, `android/shared-protocol/`):** Added a bounded 5 s **Test Connection** probe, redacted `statusDetail` error reporting, `BridgeStatus` / `CAPABILITY_PHONE_BRIDGE_ACTIVE` / `PATH_BRIDGE_STATUS` / `PATH_BRIDGE_PING` Data Layer contracts, and unit tests (`DirectScGrpcTelemetrySourceTest`, `WearBridgeClientTest`, `ProtocolContractTest`, `WearBridgeStateContractTest`).
- **Debug QA Mock-State Hook (`android/wear-app/src/debug/`):** Extended debug-only `DebugTelemetryReceiver` and `WearTelemetryRepository.applyDebugMockState` to inject both live mock telemetry and explicit `WatchBridgeState` system-message states on standalone emulators.
- **Performance Regression Tests (`android/wear-app/`, `android/phone-app/`):** Added `WearPerformanceContractTest` and expanded `WearBridgeClientTest` to guard per-provider complication dirty-checking, widget refresh throttling, bridge status deduplication, and 5 s watch-node caching.

### Changed
- **Watch Face Redesign (`android/watch-face/`):**
  - End-aligned all 4 outer bezel gauge labels flush to their arc starts (`O₂` → `327°`, `HYD` → `33°`, `NTR` → `213.4°`, `BAT` → `147°`).
  - Pulled the curved bottom pilot footer (`Slot 4`) inward (`width="336"`, `R_center = 168`) with a centered person badge at `(218, 366)` so `ACTIVE` and `DISCONNECTED` readouts cleanly clear Wear OS 7's 6 o'clock notification dot and charging icon.
  - Expanded `theme_color` to 5 color channels across all 5 presets (`classic_cyan`, `microtech_frost`, `drake_amber`, `aegis_crimson`, `medic_emerald`) backed by pure-white tintable masks (`suitlink_bg_glow.png`, `suitlink_dot_matrix.png`, and 8 split `pod_*_{fill,border}.png`) so themes recolor the entire watch face while preserving emerald/crimson `SAFE`/`HAZARD` semantics.
  - Removed the center battery bar (`show_center_battery`), vertically re-centered the tabular clock (`y = 175`) and date (`y = 251`), updated `watch_face_preview.png`, and cropped `suitlink_bg_glow.png` / `suitlink_dot_matrix.png` to `380 × 380` placed at `(35, 35)` to cut overdraw.
  - Switched Ambient Mode (AOD) to **Vitals-lite**: hides background glow, dot-matrix, reticle ticks, framing brackets, header, footer/badge, outer arcs, outer labels, and pod fills/borders, keeping only the hollow outline clock, dim date, and 4 dim inner pod icons/values (~4.7% non-black pixels, ~0.7% luma-weighted OPR on Wear OS 7 emulator).
- **Full-Stack Performance Optimizations (`android/phone-app/`, `android/wear-app/`):**
  - **Phone bridge:** Deduplicated foreground notification updates and urgent `BridgeStatus` broadcasts (`shouldPushBridgeStatus`), cached `reachableWatchNodeIds()` for `5 s`, scoped `latestSnapshot` collection inside `LinkTab`, moved the 5 s watch-count poll into `repeatOnLifecycle(STARTED)` on `Dispatchers.IO`, and `remember`ed callbacks and `PhoneMobiGlasTheme` colors.
  - **Watch data & background:** Added an in-memory `MobiGlasConfig` cache, deduplicated identical concurrent snapshots and unchanged `WatchBridgeState` DataStore writes, made `ComplicationRefreshCoordinator` thread-safe and per-provider dirty-checked (`20 s` routine / `2 s` critical), cached `suitlink_widget_bg` and added `WidgetRefreshCoordinator` (`15 s` routine / `2 s` critical), and moved `MobiGlasLegacyTileService.onTileRequest` off main-thread `runBlocking` onto `Dispatchers.IO`.
  - **Wear Compose rendering:** Added `android/compose_stability.conf` (`com.unofficial.mobiglas.protocol.*`, `WatchBridgeState`), cached `SuitLinkBackdrop` into a bounded LRU `ImageBitmap` (replacing ~350–400 `drawCircle` calls/frame with 1 GPU blit), lazily cached normalized `450 × 450` pod vertex lists, wrapped `SuitLinkSixPodGrid` in `drawWithCache`, gated `SuitLinkLocationLayout`'s `basicMarquee` and offscreen FBO behind `isPageActive && !isAmbient`, added `MobiGlasWatchRoot` with page-scoped snapshot projections so 2 Hz ticks never recompose `SuitLinkTheme`, `HorizontalPager`, or `WatchSettingsPage`, and added `key = { it.name }` on Settings theme rows.
- **Redesigned Wear OS Location Tab (`android/wear-app/`):** Replaced the boxy Location tab stack with `SuitLinkLocationLayout` using shared C1-smooth `R = 186` curved bezel geometry (`buildFullWidthBezelPodVertices`): full-width curved-shoulder Location Hero Pod with edge-faded `basicMarquee` (`292/450` viewport, `aUEC` omitted), curved-outer-edge Law/Crime wing pods (`12 px` gap), and a curved tapering bottom Contract Pod (`y = 286..356`, `f = 8`).
- **Dynamic Curved Framing Brackets & System-Message Pod (`android/wear-app/`):** Removed static 12h/6h framing brackets from `SuitLinkBackdrop`, rebuilt `SuitLinkCurvedHeader` and `SuitLinkPilotFooter` as curved arcs with radial brackets that dynamically track text width, and replaced the rectangular `OfflineStatusPod` card with the curved bezel-conforming `SuitLinkSystemStatusPod` (`R = 186`, `y = 148..302`, semantic accents).
- **Local Working Docs (`.gitignore`):** Added `DESIGN.md` and `EVALUATION.md` to `.gitignore` and untracked `DESIGN.md` from Git (`git rm --cached`, kept locally on disk).

### Fixed
- **Offline Status Pod Truncation on Pages 0 & 1 (`android/wear-app/`):** Removed the extra `horizontal = 30.dp` outer padding around `OfflineStatusPod` in `PhysicalStatusPage` and `SuitEnvironmentPage` so `"PHONE OFFLINE"` and `"Connect watch to phone"` display cleanly without ellipsis (matching the Location tab).
- **Phone-to-Star-Citizen Direct gRPC Reliability (`android/phone-app/`):** Added IPv4-first resolution, `[preferred, VPN, Default]` network ordering, IPv6 `scope_id` handling, `5 s` connect timeout (`PreResolvedSocketFactory`), `isActive` stop-race guards, `TelemetryBridgeService` sequential `collect` + `ACTION_RELOAD` + shutdown cleanup, API 33+ `POST_NOTIFICATIONS` request, and R8 ProGuard keep rules for gRPC load balancers.
- **Watch-to-Phone Bridge Detection Flicker (`android/wear-app/`, `android/phone-app/`):** Decoupled phone reachability, bridge-running state, and PC gRPC state (`WatchBridgeState` / `resolveWatchBridgeState`) with startup hydration, ping/reply reconciliation, immediate `DataClient` flushes on `connectionState` changes, and stale-`ACTIVE` prevention.

## [0.2.0-alpha] - 2026-12-20

> **Work in Progress:** Alpha prerelease migrating to direct Star Citizen 5.0 External gRPC in the Android Phone Companion app. Not recommended for everyday installation or use yet.

### Changed
- **Direct Star Citizen 5.0 External gRPC (`android/phone-app/`, `android/shared-protocol/`):** Replaced the Windows relay bridge with direct gRPC streaming (`io.grpc:grpc-okhttp` + `io.grpc:grpc-stub`, `sc.game.telemetry.v1.GameTelemetryService/TelemetryStream`, port `2942`) inside the Android Phone Companion app using Star Citizen's **Local Services Access = External** setting (`grpc.client.server.external = 1`). Added a zero-dependency player-only Proto3 decoder (`ScTelemetryProtoDecoder`), Kotlin 20 Hz → 2 Hz quantized coalescer with contract revision caching (`PlayerSnapshotCoalescer`), private LAN/VPN host allowlist (`LanHostValidator`), Android Keystore `AES/GCM` storage for `GameConnectionConfig` (`SecureConnectionStore`), immediate abort on `UNAUTHENTICATED`, and an in-app trusted-network advisory.
- **Docs & Skills:** Updated `README.md`, `PRIVACY_POLICY.md`, `NOTICE`, `THIRD_PARTY_LICENSES.md`, `.gitignore`, `.agents/skills/security-hardening/SKILL.md`, and `.agents/skills/wear-telemetry-transport/SKILL.md` for the pure Android + Wear OS direct-gRPC architecture.

### Removed
- **Windows Telemetry Relay (`windows-relay/`):** Removed the Rust relay project, `PinnedWssClient`, `SecurePairingStore`, and `PairingPayload` now that the Android Phone Companion connects directly to Star Citizen.

## [0.1.0-alpha] - 2026-12-20

> **Work in Progress:** Initial unfinished alpha release compiled for early review. Not recommended for everyday installation or use yet.

### Added
- **Windows Telemetry Relay (`windows-relay/`):** Lightweight Rust relay using CIG's official `sc-telemetry-client`, `sc-field-catalog`, and `sc-telemetry-proto` crates (`sc-5.0.4`), Windows DPAPI secret storage, safe `USER.cfg` passphrase auto-discovery, interactive `--configure` wizard, CLI flags (`--status`, `--show-pairing-json`, `--coalesce-ms`, `--max-clients`, `--clear-game-dir`, `--rotate-cert`, `--reset-config`), strict config validation/clamping, path redaction, immediate abort on `UNAUTHENTICATED`, self-signed TLS cert pinning, constant-time Bearer auth, terminal QR pairing, and quantized 20 Hz → 2 Hz player-only coalescing.
- **Shared Telemetry Protocol (`android/shared-protocol/`):** Kotlin serialization models for Star Citizen 5.0 player-only telemetry (`PlayerTelemetrySnapshot`, `MobiGlasConfig`, `ThemePreset`, `AlertConfig`), zero-sentinel formatting (`0 = "---"`), and 64 KB wire-cap unit tests.
- **Android Phone Companion App (`android/phone-app/`):** Material 3 Expressive companion app (`SUITLINK`) with Android Keystore encrypted pairing, SHA-256 certificate-pinned `wss://` client, foreground Wear OS Data Layer bridge (`MessageClient` + throttled `DataClient`), Watch App stat/theme/alert configuration, and Open Source Licenses screen.
- **Wear OS Watch App (`android/wear-app/`):** Wear Compose Material 3 (`1.7.2`, `minSdk = 34`, `compileSdk = 37`) three-page circular HUD (*Physical Status*, *Suit & Environment*, *Location & Contract*), on-watch settings, rotary crown scrolling, cooldown-gated haptic hazard alerts, and AOD mode.
- **Wear OS Quick-Glance Widget (`android/wear-app/`):** `GlanceWearWidget` (`SMALL` `448x168` and `LARGE` `464x288` picker previews) with Wear OS 5/6 `TileService` coexistence.
- **Declarative Watch Face (`android/watch-face/`):** Pure Watch Face Format (WFF 2+) **SuitLink HUD** circular watch face featuring Option A (8 editable complication slots: 4 curved bezel progress arcs + 4 beveled curved HUD pods), dot-matrix OLED background, center tabular time, date, toggleable 5-segment watch battery icon, configurable curved footer, five colour presets, and AOD burn-in protection.
- **Wear OS Complications (`android/wear-app/`):** Eight `SuspendingComplicationDataSourceService` providers (Health, Blood O2, Heart Rate, Hydration, Nutrition `NTR`, Environment, Location/Contract, and Player Status) supporting `RANGED_VALUE`, `GOAL_PROGRESS`, and `SHORT_TEXT` with original monochrome vector icons (medical cross, water drop, ECG pulse waveform, twin lungs, ration leaf) and battery-safe refresh throttling.
- **Android 16 FGS Fix & Dev Test Harness:** Added `CHANGE_NETWORK_STATE` for `connectedDevice` foreground service on `targetSdk = 36`, plus dev-only `windows-relay/examples/cig_mock_harness.rs` (`sc-telemetry-mock`) and debug-only `DebugTelemetryReceiver` under `src/debug/`.
- **Licensing & Play Store Scaffolding:** Added `LICENSES/LicenseRef-StarCitizen-Developer-Terms.txt`, `NOTICE`, `THIRD_PARTY_LICENSES.md`, `PRIVACY_POLICY.md`, `android/keystore.properties.example`, ProGuard/R8 log-stripping rules, and `README.md`.

### Changed
- **SuitLink Watch Face Stitch `DESIGN.md` Redesign (`android/watch-face/`, `android/wear-app/`, `android/shared-protocol/`, `windows-relay/`):**
  - Matched exact `DESIGN.md` geometry from Stitch (`docs/design/stitch/suitlink-watch-face.{html,png}`): `16 px` radially fading dot-matrix background with `#07121A` → `#040C12` → `#000000` depth glow, 4 C1-smooth annular-sector HUD pods (`96 × 68`, `R_outer=180.6`, `R_inner=107.9`, `#183C52 @ 0.62` fill, `2.8 px #385566` stroke), thick rounded `409 × 409` `11.7 px` outer bezel arcs, smooth rotated `12h`/`6h` framing brackets and `9h`/`3h` ticks, OFL-1.1 Chakra Petch typography (`65 px` tabular clock, `22 px` date, `17 px` battery + 5 rounded segments), and hollow outline AOD (`< 15%` OPR).
  - Switched the bottom-right `BAT` outer arc to native `[BATTERY_PERCENT]` and reallocated Slot 4 to the new `PlayerStatusComplicationService` driving a dynamic curved `<person icon> <USERNAME> // <ACTIVE|DISCONNECTED>` footer (preserving the last known telemetry username across disconnects and defaulting to `SUITLINK // DISCONNECTED`).
  - Added `playerName` propagation through `windows-relay/src/telemetry.rs`, `android/shared-protocol`, and DataStore persistence on watch.
  - Sharpened watch face definition on Wear OS (`v5`): replaced incompatible `<vector>` XML background drawables (which Wear OS 7 DWF `<PartImage>` leaves blank) with razor-sharp native `1:1` supersampled PNGs (`450 × 450` `#7094AD` dot-matrix over `#051018`→`#030A10` glow and `96 × 68` `#0B1E2B @ 0.82` HUD pods with `#64BCE0`/`#B8F0FF` beveled borders), paired with `1:1` `14dp`/`8dp` vector complication icons, solid `11.7 px` theme-colored outer progress arcs, and high-contrast OLED typography.
- **Unified SuitLink v6 Aesthetic Across Watch App & Quick-Glance Cards (`android/shared-protocol/`, `android/wear-app/`):**
  - Synced `ThemePreset` palette tokens to the locked watch-face colors (`#6CD4EB`, `#B8D4E2`, `#0B1E2B`, `#3EE8AC`) and bundled static OFL-1.1 Chakra Petch TTF fonts (`medium`, `semibold`, `bold`) into `wear-app`.
  - Added `SuitLinkTheme.kt` and rebuilt `MobiGlasGauges.kt` / all four `MobiGlasWatchApp.kt` pages with the OLED radial depth glow, fading `16 px` dot-matrix grid, `9h`/`3h` reticle ticks, framing brackets, solid rounded bezel progress arcs (zero white inner line), beveled `#0B1E2B @ 0.82` / `#64BCE0` HUD pods with `1:1` vector icons, compact optical HUD text tokens (`SuitLinkHudText`), and live `<USERNAME> // <STATUS>` footer.
  - Upgraded `MobiGlasWearWidget.kt` (full-bleed unmasked `17.55 KB` `suitlink_widget_bg.png`, beveled `HP`/`O₂` pods with `RemoteLinearProgressIndicator`, lower status pill, live pilot footer, and all three preview suites), `MobiGlasLegacyTileService.kt` (`RESOURCES_VERSION = "2"`), and all three picker preview PNGs (`448 × 168`, `464 × 288`, `400 × 400`).
  - Replaced rectangular 2×2 tiles on *Physical Status* and *Suit & Environment* with exact C1-smooth watch-face annular-sector quadrant pods (`SuitLinkQuadrantGrid` + `buildQuadrantPodPath`) and wired all 4 outer bezel arcs across Pages 0–2 as functional, upright-labeled telemetry gauges (`O₂`, `HYD`, `NTR`, `HP`, `EXT`, `RAD`, `ATM`, `CS`, `OBJ`/`G`).
  - Renamed all nutrition abbreviations from `NUT` to `NTR` across the watch app, complication provider, design specs, and watch-face preview.
  - Refined the watch app (`android/wear-app/`) only: removed outer bezel side gauges, upgraded *Physical Status* and *Suit & Environment* to a 2×3 watch-face curved pod grid (`6` sensors per screen with a smaller bottom pair: `HEALTH`, `BLOOD O₂`, `HYD`, `NTR`, `PULSE`, `BODY` and `ATMOS`, `RAD`, `EXT TEMP`, `PRESS`, `GRAV`, `TOX`), and redesigned *Location* with reclaimed full width and a stacked system/posture + wrapping local title card so long location names never truncate.
