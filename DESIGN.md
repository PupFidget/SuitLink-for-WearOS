# SuitLink — Visual Design Source of Truth (`DESIGN.md`)

> **Scope:** Authoritative visual specification for **both** the Watch Face Format (WFF 2+) watch face (`android/watch-face/`) and Wear Compose Material 3 screens (`android/wear-app/`).  
> **Note:** No Android app code or `watchface.xml` edits were made when authoring this file.

---

## 1. Source Provenance & Canvas Geometry

| Field | Value |
| --- | --- |
| **Stitch Project** | `projects/16421435627244892135` (`"Suitlink Watch Face"`, `DESIGN_V2`) |
| **Canvas Node** | `node_638357823970749849` (`title: "Suitlink Watch Face"`, `sourceUri: "html/SuitlinkWatchFace.html"`) |
| **Saved HTML/SVG** | [`docs/design/stitch/suitlink-watch-face.html`](./docs/design/stitch/suitlink-watch-face.html) (`16,781` bytes) |
| **Saved Preview PNG** | [`docs/design/stitch/suitlink-watch-face.png`](./docs/design/stitch/suitlink-watch-face.png) (`450 × 450` RGBA) |
| **Companion Geometry Spec** | [`docs/design/geometry-spec.md`](./docs/design/geometry-spec.md) & [`docs/design/geometry-protractor.png`](./docs/design/geometry-protractor.png) |
| **Canvas Dimensions** | `450 × 450 px`, `viewBox="0 0 450 450"` |
| **Optical Center** | `(cx = 225, cy = 225)` |
| **Circular Clip Mask** | `<circle cx="225" cy="225" r="225" />` (`id="watch-clip"`) |
| **Angle Convention** | `0° = 12 o'clock`, increasing clockwise |

---

## 2. Color Palette, Gradients, Patterns & Filters

### Background Radial Gradient (`#oled-bg-grad`)
- **Geometry:** `cx="225" cy="225" r="190" gradientUnits="userSpaceOnUse"` applied to `<circle cx="225" cy="225" r="225" />` (outer page background `#000000`).
- **Stops:**
  - `0%` → `#07121A`
  - `70%` → `#040C12`
  - `100%` → `#000000`

### Dot-Matrix Pattern (`#dot-matrix-pattern`) & Radial Fade Mask (`#dot-fade-grad`)
- **Pattern tile:** `x="217" y="217" width="16" height="16" patternUnits="userSpaceOnUse"`
  - Dot primitive: `<circle cx="8" cy="8" r="1.55" fill="#424E58" />` (`16.0 px` pitch, `3.1 px` diameter, centered on `(225, 225)`)
- **Mask circle:** `<circle cx="225" cy="225" r="190" fill="url(#dot-fade-grad)" />`
- **Fade gradient (`#dot-fade-grad`, `cx="225" cy="225" r="190"`):**

| Stop Offset | Radius (px) | `stop-color` | `stop-opacity` |
| ---: | ---: | --- | ---: |
| `0%` | `0.0` | `#FFFFFF` | `0.16` |
| `55%` | `104.5` | `#FFFFFF` | `0.24` |
| `63%` | `119.7` | `#FFFFFF` | `1.00` |
| `79%` | `150.1` | `#FFFFFF` | `0.72` |
| `87%` | `165.3` | `#FFFFFF` | `0.33` |
| `95%` | `180.5` | `#FFFFFF` | `0.14` |
| `100%` | `190.0` | `#FFFFFF` | `0.00` |

### Active Cyan Glow Filter (`#cyan-glow`)
```xml
<filter id="cyan-glow" x="-25%" y="-25%" width="150%" height="150%">
  <feGaussianBlur in="SourceGraphic" stdDeviation="2.2" result="blur" />
  <feMerge>
    <feMergeNode in="blur" />
    <feMergeNode in="SourceGraphic" />
  </feMerge>
</filter>
```
Applied to the active fill `<path>` of all 4 outer bezel arcs (Slots 1–4).

### Hex Color Token Table

| Role / Element | Hex | Opacity / Notes |
| --- | --- | --- |
| OLED Outer Canvas | `#000000` | `1.00` (pure black for OLED seamless bezel & AOD) |
| Background Radial Mid | `#040C12` | `1.00` (`70%` stop of `#oled-bg-grad`) |
| Background Radial Center | `#07121A` | `1.00` (`0%` stop of `#oled-bg-grad`) |
| Dot-Matrix Dot Fill | `#424E58` | Masked by `#dot-fade-grad` (peaks at `r ≈ 120 px`) |
| Active Outer Arc — Slots 1 (`O₂`), 2 (`HYD`), 4 (`BAT`) | `#89D7E5` | `1.00`, with `#cyan-glow` |
| Active Outer Arc — Slot 3 (`NTR`) | `#6EB8D6` | `1.00`, with `#cyan-glow` |
| Inactive Outer Arc Track (Slots 1–4) | `#274551` | `1.00` |
| 9 o'clock Reticle Tick (`270.0°`) | `#75939C` | `1.00` |
| 3 o'clock Reticle Tick (`90.0°`) | `#77939F` | `1.00` |
| Header Framing Brackets (`330.25°`, `29.75°`) | `#7D9BA6` | `1.00` |
| Footer Framing Brackets (`150.25°`, `210.00°`) | `#6E8D9B` | `1.00` |
| Top Curved Header (`SUITLINK // PHYSICAL STATUS`) | `#74868E` | `1.00` |
| Bottom Curved Footer (`SUITLINK // ACTIVE`) | `#576D7B` | `1.00` |
| Curved Arc Labels (`O₂`, `HYD`, `NTR`, `BAT`) | `#778E9D` | `1.00` |
| HUD Pod Fill (Slots 5–8) | `#183C52` | `fill-opacity="0.62"` (effective `#112634` on dark bg) |
| HUD Pod Border Stroke (Slots 5–8) | `#385566` | `1.00`, `stroke-width="2.8"` |
| HUD Pod Icon Cut-out / Knock-out | `#112634` | Used inside Circle-Plus & Droplet inner detail |
| HUD Pod Icons (Slots 5–8) | `#A3CEDB` | `1.00` |
| HUD Pod Values (`97%`, `50%`, `60 BPM`) | `#9DB7C0` | `1.00` |
| HUD Pod Status — `SAFE` (Slot 8) | `#6EAE9E` | `1.00` (Wear OS live `HAZARD` state uses crimson, e.g. `#FF5A5F`) |
| Center Digital Clock (`10:42`) | `#9ECFE2` | `1.00` |
| Center Date (`SUN 20 DEC`) | `#A4B8C1` | `1.00` |
| Center Battery Text (`84%`) | `#708992` | `1.00` |
| Center Battery Icon Outline & Terminal Nub | `#4A6575` | `1.00` (5th empty segment outline at `stroke-opacity="0.6"`) |
| Center Battery Icon Active Segments | `#8BBACD` | `1.00` |

---

## 3. Typography Tokens

- **Primary Font Family:** `'Chakra Petch'` (OFL-1.1 static weights `500`, `600`, `700` — already bundled in `android/watch-face/src/main/res/font/chakra_petch_{medium,semibold,bold}.ttf`).
- **Fallback Stack (HTML/CSS):** `'Inter', system-ui, -apple-system, sans-serif`.
- **Numeric Style:** `font-variant-numeric: tabular-nums` (`.tabular`) on clock, battery `%`, and pod numeric readouts.

| Element | Sample Text | Font Size | Weight | Letter Spacing | Color | Placement / Baseline | Anchor |
| --- | --- | ---: | ---: | ---: | --- | --- | --- |
| Digital Clock | `10:42` | `66.7 px` | `700` | `1` | `#9ECFE2` | `x=225, y=229` | `middle` (tabular) |
| Date | `SUN 20 DEC` | `25 px` | `600` | `1.0` | `#A4B8C1` | `x=225, y=268` | `middle` |
| Center Battery Text | `84%` | `19.4 px` | `600` | `0` | `#708992` | `x=220, y=297` | `end` (tabular) |
| Curved Arc Labels | `O₂: 100%`, `HYD: 50%`, `NTR: 88%`, `BAT: 84%` | `18 px` | `600` | `0.4` | `#778E9D` | `R_center=182.5` (`startOffset="50%"`, `dominant-baseline="central"`) | `middle` |
| Pod Value Labels (Upper) | `97%`, `50%` | `18 px` | `700` | `0` | `#9DB7C0` | `x=86 / 364, y=209` | `middle` (tabular) |
| Pod Value Labels (Lower) | `60 BPM`, `SAFE` | `18 px` | `700` | `0` | `#9DB7C0` / `#6EAE9E` | `x=86.5 / 364.5, y=278` | `middle` (tabular for `60 BPM`) |
| Top Curved Header | `SUITLINK // PHYSICAL STATUS` | `12.5 px` | `600` | `0.3` | `#74868E` | `R_center=202.5` (`#header-arc`, `dominant-baseline="central"`) | `middle` |
| Bottom Curved Footer | `SUITLINK // ACTIVE` | `14 px` | `600` | `1.0` | `#576D7B` | `R_center=202.5` (`#footer-arc`, `dominant-baseline="central"`) | `middle` |

---

## 4. Exact SVG `<path>`, Reticle Lines, Arc Angles & Vector Catalog

### 4.1 Reticle Ticks & Framing Brackets (`stroke-linecap="round"`)

| Element | Angle (`0°=12h` CW) | Radius Span (px) | SVG `<line>` Coordinates | Stroke Width | Color |
| --- | ---: | --- | --- | ---: | --- |
| 9 o'clock tick | `270.0°` | `195.4 → 211.2` | `x1="13.8" y1="225" x2="29.6" y2="225"` | `2.7` | `#75939C` |
| 3 o'clock tick | `90.0°` | `195.3 → 211.5` | `x1="420.3" y1="225" x2="436.5" y2="225"` | `2.8` | `#77939F` |
| Header left bracket (`\|`) | `330.25°` | `198.5 → 209.5` | `x1="126.50" y1="52.66" x2="121.04" y2="43.11"` | `2.0` | `#7D9BA6` |
| Header right bracket (`\|`) | `29.75°` | `198.5 → 209.5` | `x1="323.50" y1="52.66" x2="328.96" y2="43.11"` | `2.0` | `#7D9BA6` |
| Footer right bracket (`\|`) | `150.25°` | `198.5 → 209.5` | `x1="323.50" y1="397.34" x2="328.96" y2="406.89"` | `2.0` | `#6E8D9B` |
| Footer left bracket (`\|`) | `210.00°` | `198.5 → 209.5` | `x1="125.75" y1="396.91" x2="120.25" y2="406.43"` | `2.0` | `#6E8D9B` |

### 4.2 Curved Text `<path>` Definitions (Verbatim)

| Path ID | Radius (px) | Angular Span (Orientation) | Verbatim `d` Attribute |
| --- | ---: | --- | --- |
| `#header-arc` | `202.5` | `333.0° → 27.0°` CW (upright top) | `M 133.07 44.57 A 202.5 202.5 0 0 1 316.93 44.57` |
| `#footer-arc` | `202.5` | `205° → 155°` CCW (upright bottom) | `M 139.42 408.53 A 202.5 202.5 0 0 0 310.58 408.53` |
| `#slot-1-label-arc` | `182.5` | `292.8° → 324.0°` CW (`O₂: 100%`) | `M 56.76 154.28 A 182.5 182.5 0 0 1 117.73 77.35` |
| `#slot-2-label-arc` | `182.5` | `34.5° → 67.8°` CW (`HYD: 50%`) | `M 328.37 74.60 A 182.5 182.5 0 0 1 393.97 156.04` |
| `#slot-3-label-arc` | `182.5` | `245.8° → 215.0°` CCW (`NTR: 88%`) | `M 58.54 299.81 A 182.5 182.5 0 0 0 120.32 374.50` |
| `#slot-4-label-arc` | `182.5` | `144.0° → 114.0°` CCW (`BAT: 84%`) | `M 332.27 372.65 A 182.5 182.5 0 0 0 391.72 299.23` |

### 4.3 Four Outer Bezel Arcs (Slots 1–4)

All 4 bezel arcs share **`R_center = 204.3 px`**, **`fill="none"`**, **`stroke-width="11.7"`**, **`stroke-linecap="round"`**, inactive track color **`#274551`**, and active fill filter **`url(#cyan-glow)`**.

| Slot & Quadrant | Track Angles (Cap-Center) | Sweep | Active Angles (Cap-Center) | Demo Fill | Active Hex | Verbatim Track `<path d>` | Verbatim Active `<path d>` |
| --- | --- | ---: | --- | ---: | --- | --- | --- |
| **Slot 1 — TL (`O₂`)** | `275.6° → 327.0°` | `51.4°` | `275.6° → 326.5°` *(comment: `~99%`)* | `~99%` | `#89D7E5` | `M 21.68 205.06 A 204.3 204.3 0 0 1 113.73 53.66` | `M 21.68 205.06 A 204.3 204.3 0 0 1 111.94 54.83` |
| **Slot 2 — TR (`HYD`)** | `33.0° → 77.1°` | `44.1°` | `33.4° → 60.7°` | `~62%` | `#89D7E5` | `M 336.27 53.66 A 204.3 204.3 0 0 1 424.14 179.39` | `M 337.46 54.44 A 204.3 204.3 0 0 1 403.16 125.02` |
| **Slot 3 — BL (`NTR`)** | `213.4° → 264.3°` | `50.9°` | `220.4° → 264.3°` | `~84%` | `#6EB8D6` | `M 112.54 395.56 A 204.3 204.3 0 0 1 21.71 245.29` | `M 92.59 380.58 A 204.3 204.3 0 0 1 21.71 245.29` |
| **Slot 4 — BR (`BAT`)** | `103.1° → 147.0°` | `43.9°` | `104.6° → 147.0°` | `~99%` | `#89D7E5` | `M 423.98 271.30 A 204.3 204.3 0 0 1 336.27 396.34` | `M 422.70 276.50 A 204.3 204.3 0 0 1 336.27 396.34` |

*(Note: `stroke-width="11.7"` implies `R_inner = 198.45`, `R_outer = 210.15`, and semicircular cap radius `5.85 px`.)*

### 4.4 Annular-Sector HUD Pod Shape (`#hud-pod-shape`, Slots 5–8)

- **Source Geometry:** Outer concentric arc `R_outer = 180.6 px`, inner concentric arc `R_inner = 107.9 px`, `y = 156.00 → 219.00` (height `63.0 px`), outer corner fillet `4.5 px`, inner corner fillet `7.0 px`.
- **Styling:** `fill="#183C52" fill-opacity="0.62" stroke="#385566" stroke-width="2.8"`.
- **Verbatim Path (`#hud-pod-shape`, Upper-Left Slot 5):**
```text
M 61.14 156.00
A 4.5 4.5 0 0 0 56.95 158.85
A 180.6 180.6 0 0 0 44.72 214.23
A 4.5 4.5 0 0 0 49.21 219.00
L 110.84 219.00
A 7.0 7.0 0 0 0 117.79 212.79
A 107.9 107.9 0 0 1 134.16 166.78
A 7.0 7.0 0 0 0 128.26 156.00
Z
```
- **Quadrant Mirror Transforms:**
  - Slot 5 (`UL`, Health): *(identity — none)*
  - Slot 6 (`UR`, Hydration): `transform="translate(450, 0) scale(-1, 1)"`
  - Slot 7 (`LL`, Pulse): `transform="translate(0, 450) scale(1, -1)"`
  - Slot 8 (`LR`, Environment): `transform="translate(450, 450) scale(-1, -1)"`

### 4.5 Pod Icon Vectors (Verbatim)

| Slot & Icon | Transform & Center | Verbatim Primitives |
| --- | --- | --- |
| **Slot 5 — Circle-Plus** (`25 × 26`) | `translate(73.5, 164.5)` — center `(86.0, 177.5)` | `<circle cx="12.5" cy="13" r="11.5" fill="#A3CEDB" />`<br>`<path d="M 12.5 7.2 V 18.8 M 6.7 13 H 18.3" stroke="#112634" stroke-width="2.8" stroke-linecap="round" />` |
| **Slot 6 — Water Droplet** (`17 × 26`) | `translate(351.5, 164.5)` — center `(364.0, 177.5)` | `<path d="M 12.5 1.2 C 12.5 1.2 4.4 10.6 4.4 16.2 A 8.1 8.1 0 0 0 20.6 16.2 C 20.6 10.6 12.5 1.2 12.5 1.2 Z" fill="#A3CEDB" />`<br>`<path d="M 9.1 16.3 A 3.6 3.6 0 0 0 12.0 19.8" fill="none" stroke="#112634" stroke-width="1.9" stroke-linecap="round" />` |
| **Slot 7 — ECG Pulse** (`34 × 23`) | `translate(69.5, 241.5)` — center `(86.5, 253.0)` | `<path d="M 1 11.5 H 8.5 L 11.5 7.0 L 15.5 20.5 L 20.0 2.5 L 23.5 15.5 L 26.0 11.5 H 33" fill="none" stroke="#A3CEDB" stroke-width="2.3" stroke-linecap="round" stroke-linejoin="round" />` |
| **Slot 8 — Lungs** (`30 × 26`) | `translate(349.5, 239.5)` — center `(364.5, 252.5)` | Trachea: `<path d="M 15 1.5 V 10.5 M 15 10.5 L 11.5 13.5 M 15 10.5 L 18.5 13.5" stroke="#A3CEDB" stroke-width="2.2" stroke-linecap="round" />`<br>Left lung: `<path d="M 12.6 11.2 C 8.4 11.2 4.2 15.0 4.2 20.6 C 4.2 23.5 6.1 24.8 8.7 24.4 C 11.0 24.0 12.6 22.8 12.6 20.4 Z" fill="#A3CEDB" />`<br>Right lung: `<path d="M 17.4 11.2 C 21.6 11.2 25.8 15.0 25.8 20.6 C 25.8 23.5 23.9 24.8 21.3 24.4 C 19.0 24.0 17.4 22.8 17.4 20.4 Z" fill="#A3CEDB" />` |

### 4.6 Center 5-Segment Horizontal Battery Icon (`37 × 16 px`)

- **Origin:** `translate(229, 282)` (aligned with `84%` text at `x=220, y=297` baseline → `9 px` horizontal gap).
- **Body outline:** `<rect x="0" y="0" width="33.5" height="16" rx="2.5" fill="none" stroke="#4A6575" stroke-width="1.6" />`
- **Terminal nub:** `<rect x="34" y="4.5" width="3" height="7" rx="1" fill="#4A6575" />`
- **5 internal segments** (`width="4.6" height="10.0" rx="0.8"`, `y="3.0"`, pitch `5.8 px`, gap `1.2 px`):
  - Segment 1: `x="3.0"` (`fill="#8BBACD"`)
  - Segment 2: `x="8.8"` (`fill="#8BBACD"`)
  - Segment 3: `x="14.6"` (`fill="#8BBACD"`)
  - Segment 4: `x="20.4"` (`fill="#8BBACD"`)
  - Segment 5: `x="26.2"` (`fill="none" stroke="#4A6575" stroke-width="0.8" stroke-opacity="0.6"` for `84%`; filled `#8BBACD` above threshold)

---

## 5. WFF 2+ & Wear Compose Material 3 Implementation Bridge

### 5.1 Watch Face Format (`android/watch-face/src/main/res/raw/watchface.xml`)
- **Outer Bezel `<Arc>` Bounds:** `R_center = 204.3` → square drawing box **`408.6 × 408.6`** positioned at **`x="20.7" y="20.7"`**, `thickness="11.7"`, `cap="ROUND"`. Ensure any enclosing `<BoundingArc>` has generous outer/inner margin (e.g., `444 × 444` with `thickness="48"+`) so rounded caps never clip.
- **Curved `<TextCircular>` Bounds:**
  - Arc labels (`#slot-*-label-arc`, `R_center = 182.5`): **`365 × 365`** at **`x="42.5" y="42.5"`**, `fontSize="18"`.
  - Top header & bottom footer (`#header-arc` / `#footer-arc`, `R_center = 202.5`): **`405 × 405`** at **`x="22.5" y="22.5"`**, header `fontSize="12.5"`, footer `fontSize="14"`.
- **Center Stack & Runtime Constraints:**
  - **No stray `"36"`** above the clock; keep the dot-matrix field clean above `y = 182`.
  - Use `<PartText>` + `<Template>` with `[IS_24_HOUR_MODE]` (`[HOUR_0_23_Z]:[MINUTE_Z]` / `[HOUR_1_12]:[MINUTE_Z]`) rather than `<DigitalClock>`/`<TimeText>` (verified on Wear OS 7 host).
  - Use **pure arithmetic** in WFF `<Transform>` expressions (no `clamp(...)` or `max(...)`).
  - Keep the toggleable center battery readout + 5-segment indicator driven natively by `[BATTERY_PERCENT]`.
- **8-`<ComplicationSlot>` Allocation (Live Telemetry Footer Design):**
  - WFF permits at most **8** `<ComplicationSlot>` elements.
  - Reallocate the bottom-right `BAT` outer arc (formerly Slot 4) to WFF's **native `[BATTERY_PERCENT]`** data source (matching the center battery indicator) so all battery gauges stay natively in sync.
  - Use the freed 8th `<ComplicationSlot>` to drive the **live curved bottom footer** (`<person icon> <USERNAME> // <ACTIVE|DISCONNECTED>`, defaulting to `SUITLINK // DISCONNECTED` before first telemetry and preserving the last known username when disconnected), styled with `#footer-arc` (`R_center = 202.5`, `14 px`, `#576D7B`).
  - Remaining 7 complication slots remain editable: `O₂` (TL arc), `HYD` (TR arc), `NTR` (BL arc), Health (UL pod), Hydration (UR pod), Pulse (LL pod), Environment (LR pod).
- **Always-On Display (`<Variant mode="AMBIENT">`):**
  - Hide `#oled-bg-grad` radial glow, `#dot-matrix-pattern` grid, `#cyan-glow` blur, and pod translucent fills (`#183C52 @ 0.62`).
  - Render the center clock as thin hollow outline typography and dim non-essential lines/labels to maintain **`< 15%` On-Pixel Ratio** and OLED burn-in safety.

### 5.2 Wear Compose Material 3 (`android/wear-app/`) Token Mapping

| Compose Role / Usage | Token Value | Derived From |
| --- | --- | --- |
| `background` / `surface` | `Color(0xFF000000)` | Outer OLED canvas |
| `surfaceContainerLow` | `Color(0xFF040C12)` | `#oled-bg-grad` 70% stop |
| `surfaceContainer` (HUD cards / pods) | `Color(0xFF112634)` (or `Color(0x9E183C52)`) | `#183C52` @ `62%` over dark bg |
| `outline` / `outlineVariant` | `Color(0xFF385566)` / `Color(0xFF274551)` | Pod border stroke / inactive arc track |
| `primary` | `Color(0xFF89D7E5)` | Active bezel arc cyan |
| `primaryContainer` | `Color(0xFF183C52)` | Pod fill tint |
| `onPrimaryContainer` | `Color(0xFF9ECFE2)` | Center clock ice-cyan |
| `secondary` | `Color(0xFF6EB8D6)` | Slot 3 accent cyan |
| `onSurface` | `Color(0xFFA4B8C1)` | Center date ice-white |
| `onSurfaceVariant` | `Color(0xFF778E9D)` | Curved arc labels / secondary metadata |
| Status Safe | `Color(0xFF6EAE9E)` | Slot 8 `SAFE` readout |
| Typography | `Chakra Petch` (`500`/`600`/`700`), `fontFeatureSettings = "tnum"` | Tabular sci-fi numerals |

*(Note: Keep pod graphics, icons, dot-matrix assets, and OFL-1.1 Chakra Petch fonts original/open-licensed — never import CIG `/assets`.)*
