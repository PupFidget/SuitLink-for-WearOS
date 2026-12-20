# SuitLink Watch Face — Exact Concept-Art Geometry & Color Specification

> **Source of Truth:** `docs/reference/watch-face-concept-art-closeup-no-annotations.png` (`682 × 699` RGB PNG)  
> **Protractor Verification Overlay:** [`geometry-protractor.png`](./geometry-protractor.png)  
> **Normalized Canvas:** `450 × 450 px` — center `(225.0, 225.0)`, radius `225.0 px` (`0° = 12 o'clock`, clockwise)  
> **Scope Note:** Measurements only. No app code was modified.

---

## 1. Normalization Summary

| Parameter | Source Value (`682 × 699`) | Normalized (`450 × 450`) | Notes |
| --- | ---: | ---: | --- |
| Optical dial center `(cx, cy)` | `(329.19, 344.59)` | `(225.00, 225.00)` | Kåsa circle fit on the 4 outer cyan arcs (cross-checked by 9/3 ticks midpoint `(329.5, 344.5)`) |
| Active display radius inside bezel (`R_display`) | `264.25 px` | **`225.00 px`** | Inner edge where flat OLED black (`lum ≈ 9.6`) meets domed glass bezel reflection |
| Inner metal bezel seam (`R_metal_inner`, ref.) | `284.06 px` | `241.87 px` | Outer bezel ring fit RMSE `0.42 px` (outside active `450 × 450` screen) |
| Scale factor (`scale = 225 / R_display`) | `0.85147` | `1.00000` | Bicubic sub-pixel affine resample |

*Dark glass moat reference (clean sector `80°–225°`): flat black `r = 256–262` (`lum ≈ 9.5–10.3`), domed glass highlight starts `r = 264.25` (`lum = 13.3`), peaks `r = 277.5` (`lum = 39.8`), drops into dark bezel groove `r = 281.25` (`lum = 20.2`), metal bezel rises at `r = 284.06`.*

---

## 2. Outer Bezel Arcs, Ticks & Header/Footer Brackets

**Consensus Arc Ring:** `R_center = 204.3 px`, `R_inner = 198.4 px`, `R_outer = 210.1 px`, stroke width **`11.7 px`**, semicircular cap radius **`5.85 px`** (angular cap overhang `1.63°` each end).

| Quadrant / Element | `R_center` (px) | Stroke Width (px) | Track Cap-Center `start → end` | Track Tip-to-Tip `start → end` | Active Fill `start → end` | Fill % | Sweep (tip-to-tip) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **TL — `O₂` (Slot 1)** | `204.34` | `11.50` | `275.6° → 327.0°` | `274.0° → 328.6°` | `274.3° → 328.0°` | `~99%` | `54.6°` |
| **TR — `HYD` (Slot 2)** | `204.22` | `11.80` | `33.0° → 77.1°` | `31.4° → 78.8°` | `31.8° → 62.3°` | `~62%` | `47.4°` |
| **BR — `BAT` (Native `[BATTERY_PERCENT]`)** | `204.07` | `11.54` | `103.1° → 147.0°` | `101.5° → 148.6°` | `103.0° → 148.6°` | `~99%` | `47.1°` |
| **BL — `NTR` (Slot 3)** | `204.34` | `11.84` | `213.4° → 264.3°` | `211.7° → 266.0°` | `218.8° → 266.0°` | `~84%` | `54.3°` |

> **Asymmetry Note:** In the concept art, the two **left** arcs (`TL`, `BL`) sweep `~54.5°` (ending `4.0°` from the 9 o'clock tick), whereas the two **right** arcs (`TR`, `BR`) sweep `~47.2°` (ending `11.2°–11.5°` from the 3 o'clock tick). For symmetric production geometry in WFF/Stitch, either preserve the exact concept-art spans above or mirror the right pair to match `~54°` (`31°–86°` / `94°–149°`).

### Bezel Ticks & Framing Brackets (`|`)

| Element | Angle (`0° = 12h` CW) | `R_inner → R_outer` (px) | Length (px) | Thickness (px) | Sampled Hex |
| --- | ---: | ---: | ---: | ---: | --- |
| **9 o'clock tick** | `270.0°` | `195.4 → 211.2` | `15.8` | `2.7` | `#75939C` |
| **3 o'clock tick** | `90.0°` | `195.3 → 211.5` | `16.2` | `2.8` | `#77939F` |
| **Header left bracket (`\|`)** | `330.25°` | `~198.5 → 209.5` | `~11.0` | `~1.8–2.2` | `#7D9BA6` |
| **Header right bracket (`\|`)** | `29.75°` | `~198.5 → 209.5` | `~11.0` | `~1.8–2.2` | `#7D9BA6` |
| **Footer right bracket (`\|`)** | `150.25°` | `~198.5 → 209.5` | `~11.0` | `~1.8–2.2` | `#6E8D9B` |
| **Footer left bracket (`\|`)** | `210.00°` | `~198.5 → 209.5` | `~11.0` | `~1.8–2.2` | `#6E8D9B` |

*Exact bracket symmetry: `±30°` from 12 o'clock (`330°`/`30°`) and `±30°` from 6 o'clock (`150°`/`210°`), leaving a crisp `~1.5°` dark gap between each bracket and the nearest outer arc rounded cap.*

---

## 3. Inner HUD Pods (Slots 5–8)

All 4 pods are **4-way symmetric** around `(225, 225)` with a concentric outer arc (`R = 180.6 px`) and a gently bowed / inward-tapered inner edge.

| Metric | UL (`+` Health `97%`) | UR (`💧` Hydration `50%`) | LL (`♡` Pulse `60 BPM`) | LR (`🫁` Env `SAFE`) | Symmetric Canonical Value |
| --- | ---: | ---: | ---: | ---: | ---: |
| **Outer arc radius** (`R_pod_outer`, from center) | `180.9 ± 0.32` | `180.2 ± 0.33` | `181.0 ± 0.23` | `180.5 ± 0.39` | **`180.6 px`** |
| **Inner edge** — concentric arc fit (`R_pod_inner`) | `108.0 ± 1.10` | `107.5 ± 1.21` | `108.3 ± 0.96` | `107.8 ± 1.20` | **`107.9 px`** |
| **Inner edge** — straight-line slant approx. | `~16°` (RMSE `1.05`) | `~15.9°` (RMSE `0.92`) | `~15.8°` (RMSE `0.37`) | `~11.9°–15.8°` (RMSE `0.48`) | **`~15.8°` inward taper** |
| **Top edge Y** (stroke centerline, px) | `156.0` | `156.0` | `231.0` | `231.0` | Upper **`156.0`** / Lower **`231.0`** |
| **Bottom edge Y** (stroke centerline, px) | `219.0` | `219.0` | `296.0` | `296.0` | Upper **`219.0`** / Lower **`296.0`** |
| **Pod height** (center-to-center / outer-to-outer) | `63.0 / 65.8` | `63.0 / 65.8` | `65.0 / 67.8` | `65.0 / 67.8` | **`64.0 px` / `66.8 px`** |
| **Horizontal span at mid-pod** (`dx` from `225`) | `100.2 → 176.5` | `100.2 → 176.5` | `100.2 → 176.5` | `100.2 → 176.5` | **`76.3 px` wide** |
| **Border stroke width** (px) | `2.8` | `3.0` | `2.8` | `2.8` | **`2.8 px`** |
| **Corner fillet radius** (outer / inner, px) | `3.2–4.2` / `8.7` | *(occluded by glare)* | `3.3–6.1` / `5.0` | `8.0` (inner bot) | **Outer `4.5 px` / Inner `7.0 px`** |
| **Observed interior fill hex** | `#182D3A` | `#102734` | `#122633` | `#102633` | **`#112634`** *(consensus)* |
| **Icon center `(cx, cy)` & size `(w × h)`** | `(86.0, 177.5)` `25×26` | `(364.0, 177.5)` `17×26` | `(86.5, 253.0)` `34×23` | `(364.5, 252.5)` `30×26` | `dx = 139 px` from center |
| **Value text baseline `y_bot` & cap height** | `209 px` (`h=13`) | `209 px` (`h=12`) | `277 px` (`h=13`) | `278 px` (`h=13`) | `~18 px` font size |

### Inter-Pod Gaps & Inner Edge Profile

- **Vertical midline gap** (upper pod bottom → lower pod top): **`12.0 px`** center-to-center (`≈ 9.2 px` clear gap between outer border strokes; midpoint `y = 225.0`).
- **Horizontal center gap** (left pod inner edge → right pod inner edge):
  - At upper top (`y = 165`): `186 px` (`dx = ±93 px`)
  - At mid-pod (`y = 187`, `263`): `200 px` (`dx = ±100 px`)
  - At midline (`y = 210`, `241`): `212 px` (`dx = ±106 px`)
- **Derived Fill Opacity** (observed `#112634` RGB `17, 39, 52` over background `#06101A` RGB `6, 16, 26`):
  - Equivalent RGBA using `#183C52` fill: **`α ≈ 0.62` (`#9E183C52`)**
  - Equivalent RGBA using `#1D4B63` fill: **`α ≈ 0.48` (`#7A1D4B63`)**
  - Equivalent solid opaque hex: **`#112634` (`100%`)**
- **Pod Border Color:** `#304C5E`–`#415C69` (canonical **`#385566`**; slightly brighter `#415C69` at UL top due to dome reflection).
- **Inner-Edge Curvature Detail (`inner_dx` vs `|y - 225|`):** `60 px → 93.0`, `50 px → 96.4`, `40 px → 100.0`, `30 px → 103.5`, `15 px → 106.0` (matches a slightly flattened concentric arc at **`R ≈ 108 px`** — `std = 1.0–1.2 px` — very close to a straight line tapered inward at **`15.8°`** with `~7 px` inner corner fillets).

---

## 4. Curved Arc Labels, Top Header & Bottom Footer

> Baseline convention: for **top/upper upright curved text**, `R_baseline` is the **inner** radial edge of the capital letters; for **bottom/lower upright curved text**, `R_baseline` is the **outer** radial edge of the capital letters. Estimated font size assumes `cap_height ≈ 0.72 × fontSize`.

| Element | Orientation | `R_baseline` (px) | Glyph `R_inner → R_outer` (px) | Cap Height (px) | Est. Font Size (px) | Angular Span (`start → end`) | Span (°) | Offset from Outer Arc Start |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| **TL label `O₂: 100%`** | Top upright | **`176.5`** | `176.5 → 189.5` | `13.0` | **`18.1`** | `292.8° → 324.0°` | `31.3°` | `4.6°` inside TL top cap |
| **TR label `HYD: 50%`** | Top upright | **`175.3`** | `175.3 → 188.3` | `13.0` | **`18.1`** | `34.5° → 67.8°` | `33.3°` | `3.1°` inside TR top cap |
| **BR label `BAT: 84%`** | Bottom upright | **`189.3`** | `176.5 → 189.3` | `12.8` | **`17.7`** | `114.0° → 144.0°` | `30.0°` | `4.6°` inside BR bottom cap |
| **BL label `NTR: 88%`** | Bottom upright | **`189.0`** | `176.0 → 189.0` | `13.0` | **`18.1`** | `215.0° → 245.8°` | `30.8°` | `3.3°` inside BL bottom cap |
| **Top header `SUITLINK // PHYSICAL STATUS`** | Top upright | **`198.0`** | `198.0 → 208.0` | `10.0` | **`13.9`** | `337.5° → 22.3°` | `44.8°` | Centered at `0°` (`7.3°` inside brackets) |
| **Bottom footer `<USER> // <STATUS>`** | Bottom upright | **`207.3`** | `196.3 → 207.3` | `11.0` | **`15.3`** | `158.0° → 196.8°` | `38.8°` | Right of user icon |
| **Footer person icon** | Bottom upright | `210.3` | `196.8 → 210.3` | `13.5` | — | `197.0° → 202.8°` | `5.8°` | `~11 × 13 px`, `7.2°` inside `210°` bracket |

*Canonical values for WFF `<TextCircular>`: arc labels on **`R_center ≈ 182.5 px`** (`365 × 365` box), font size **`18 px`**; top header & bottom footer on **`R_center ≈ 202.5 px`** (`405 × 405` box), font size **`14–15 px`**.*

---

## 5. Center Core Typography & Battery Indicator

| Element | `x0 → x1` (px) | Width (px) | `y_top` (px) | `y_baseline` (px) | Cap Height (px) | Est. Font Size (px) | Center `(cx, cy)` |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **Reference `36` *(OMITTED in build)*** | `203 → 246` | `44` | `144` | `165` | `22` | `30.6` | `(224.5, 154.5)` |
| **Clock `10:42`** | `147 → 302` | `156` | **`182`** | **`229`** | **`48`** | **`66.7`** | `(224.5, 205.5)` |
| **Date `SUN 20 DEC`** | `163 → 287` | `125` | **`251`** | **`268`** | **`18`** | **`25.0`** | `(225.0, 259.5)` |
| **Battery text `84%`** | `186 → 220` | `35` | **`284`** | **`297`** | **`14`** | **`19.4`** | `(203.0, 290.5)` |
| **Battery icon `[||||]`** | `229 → 265` | **`37`** | **`282`** | **`297`** | **`16`** | — | `(247.0, 289.5)` |

- **Vertical spacing gaps:**
  - Clock baseline (`229`) → Date top (`251`): **`22 px`**
  - Date baseline (`268`) → Battery text top (`284`): **`16 px`** (`14 px` to battery icon top `282`)
- **Battery icon details:** `37 × 16 px` total (including terminal nub), `5` internal segment bars (`~5–6 px` wide with small gaps; the concept art shows 4 bright bars + faint 5th outline edge for `84%`), gap between `"84%"` and icon = **`9 px`**.
- **Design rule reminder:** Omit `"36"` above the clock; leave clean dot-matrix background above `y = 182`.

---

## 6. Dot-Matrix Background & Radial Fade

- **Grid pitch:** **`16.0 × 16.0 px`** (`pitch_x = 16.00 ± 0.22 px`, `pitch_y = 16.00 ± 0.00 px`)
- **Dot diameter (FWHM):** **`3.1 px`** (soft circular dot)
- **Radial fade profile** (clean vertical strips excluding text):

| Radius `r` (px) | `Δlum` above local BG | Sampled Peak Hex |
| ---: | ---: | --- |
| `≤ 105` | `6.4` *(center fades near `10:42` or dimmed)* | `#09131C` |
| **`120`** | **`53.5`** *(peak ring)* | **`#3A454E`** |
| `135` | `46.8` | `#353F4A` |
| `150` | `38.4` | `#2E3742` |
| `165` | `17.9` | `#1E2832` |
| `180` | `9.8` *(nearly zero)* | `#151E26` |
| `≥ 190` | `0.0` | `#06141D` *(outer OLED dark)* |

*Note: On real OLED hardware / WFF, use `#000000` pure black outside the radial glow so the bezel disappears seamlessly and AOD stays `<15%` OPR.*

---

## 7. Exact Sampled Hex Color Palette

| Role | Median Hex | Core Peak (p80/p85) Hex | Notes |
| --- | --- | --- | --- |
| Outer background (concept art) | `#06101A` | `#06141D` | Subtle dark navy-black glass tint (use `#000000` on OLED) |
| Inner background glow | `#07121A` | — | Very subtle cyan-tinted center depth |
| Dot-matrix peak (`r = 120`) | `#3A454E` | `#424E58` | Fades to `#0D1620` by `r = 180` |
| Outer arc active cyan (`TL` / `TR` / `BR`) | `#89D7E5` | `#93D5E5` / `#9FDDEA` | Range `#81CEDE` (`BR`) → `#93D5E5` (`TL`) |
| Outer arc active cyan (`BL` slightly shaded) | `#6EB8D6` | `#74BBD9` | Ambient shading at lower-left bezel |
| Outer arc inactive track | `#274551` | `#2B505C` | Unfilled gauge track |
| 9/3 ticks & 12/6 brackets | `#75939C` | `#77939F` | Crisp muted cyan-slate |
| Pod interior fill (observed) | `#112634` | `#182D3A` | Derived `≈ 62%` `#183C52` over `#06101A` |
| Pod border stroke | `#385566` | `#415C69` | Slightly dimmer on right/lower `#304C5E` |
| Pod icons (white-ice cyan) | `#A3CEDB` | `#ADDDEB` | Range `#8CB7C4`–`#ADDDEB` |
| Pod value text (`97%`, `50%`, `60 BPM`) | `#9DB7C0` | `#ABC2CC` | Clean ice-cyan-white |
| Pod `SAFE` status text | `#6EAE9E` | — | Muted emerald/mint (use crisp `#34D399`–`#5EEAD4` in live HUD) |
| Curved arc labels (`O₂`, `HYD`, `NTR`, `BAT`) | `#778E9D` | `#81A3B0` | Slightly softer than main clock |
| Top header text | `#74868E` | — | Subtle muted slate |
| Bottom footer text | `#576D7B` | — | Slightly dimmer than top header |
| Bottom footer person icon | `#6D90A2` | — | Slightly brighter cyan-slate |
| Clock `10:42` | `#9ECFE2` | **`#B4E1EF`** | Bright ice-cyan tabular numerals |
| Date `SUN 20 DEC` | `#A4B8C1` | **`#BCD1DA`** | Clean ice-white |
| Battery text `84%` | `#708992` | `#83A1AC` | Muted ice-slate |
| Battery icon outline / segments | `#4A6575` | **`#8BBACD`** | Outline `#4A6575`, filled cyan segments `#8BBACD` |

---

## 8. WFF & Stitch Implementation Cheat-Sheet

- **Outer bezel `<PartDraw>` / `<Arc>` bounds:** `R_center = 204.3` → square box **`408.6 × 408.6`** centered at `(225, 225)` (`x = 20.7, y = 20.7`), `thickness = 11.7`, `cap = ROUND` (remember `<BoundingArc>` needs extra margin: `444 × 444` with `thickness ≈ 48+` so rounded caps never clip).
- **Curved arc label `<TextCircular>` bounds:** `R_center = 182.5` → **`365 × 365`** (`x = 42.5, y = 42.5`), `fontSize = 18`.
- **Header & Footer `<TextCircular>` bounds:** `R_center = 202.5` → **`405 × 405`** (`x = 22.5, y = 22.5`), `fontSize = 14–15`.
- **Pod SVG / 2× PNG geometry:** Outer circle `R = 180.6`, inner circle `R = 107.9` (or `15.8°` inward taper), upper `y ∈ [156, 219]`, lower `y ∈ [231, 296]`, stroke `2.8 px`, outer fillet `4.5 px`, inner fillet `7.0 px`, fill `rgba(24, 60, 82, 0.62)`.
- **Center stack Y-anchors:** Clock `10:42` cap top `182` / baseline `229` (`~67 px`), Date cap top `251` / baseline `268` (`~25 px`), Battery row top `282` / baseline `297` (`~19 px`, icon `37 × 16 px`).
- **Dot-matrix asset:** `16.0 px` pitch, `3.1 px` soft dot, peak `#3A454E` at `r = 120 px`, smooth fade to `0` by `r = 186 px`.
