# Third-Party Licenses

This project is unofficial and independent. It is neither endorsed nor supported by Roberts Space Industries or Cloud Imperium Games.

## Star Citizen SDK (CIG)
- **`sc-telemetry-client`, `sc-field-catalog`, `sc-telemetry-proto`** (`cig-oss/starcitizen-sdk`, tag `sc-5.0.4`)
  - License: Star Citizen Developer Terms and Licence (see [LICENSES/LicenseRef-StarCitizen-Developer-Terms.txt](LICENSES/LicenseRef-StarCitizen-Developer-Terms.txt))

## Windows Relay (Rust)
- `tokio`, `tokio-tungstenite`, `axum` / `tungstenite`: MIT
- `rustls`, `rcgen`, `tokio-rustls`: Apache-2.0 / MIT / ISC
- `serde`, `serde_json`, `toml`: Apache-2.0 / MIT
- `clap`, `tracing`, `tracing-subscriber`: Apache-2.0 / MIT
- `subtle`, `rand`, `sha2`, `hex`, `qrcode`, `windows-sys`: Apache-2.0 / MIT / BSD-3-Clause

## Android Phone Companion, Wear OS App, Watch Face & Widget (Kotlin / Android)
- AndroidX Core, Activity, Lifecycle, DataStore, Security Crypto, Navigation3, Compose Material 3, Wear Compose Material 3, Wear Watch Face Complications, Glance Wear / Remote Compose, Wear Tiles ProtoLayout: Apache-2.0
- Kotlin Standard Library, Kotlinx Coroutines, Kotlinx Serialization: Apache-2.0
- Google Play Services Wearable (`play-services-wearable`): Android Software Development Kit License
- OkHttp (LAN `wss://` client with certificate pinning): Apache-2.0
- CameraX / ML Kit Barcode or ZXing (QR pairing): Apache-2.0
- **Chakra Petch** (`chakra_petch_bold.ttf`, `chakra_petch_semibold.ttf`, `chakra_petch_medium.ttf`, Copyright 2018 The Chakra Petch Project Authors, `github.com/google/fonts/tree/main/ofl/chakrapetch`): SIL Open Font License 1.1 (see [LICENSES/OFL-1.1-ChakraPetch.txt](LICENSES/OFL-1.1-ChakraPetch.txt))

*Update exact resolved versions from `Cargo.lock` and `android/gradle/libs.versions.toml` before any public release.*
