# Privacy Policy

**Last Updated:** 2026-12-20
**Project:** SuitLink for Wear OS

This project is unofficial and independent. It is neither endorsed nor supported by Roberts Space Industries or Cloud Imperium Games.

## 1. Local-Only Data Processing
This software connects directly from your Android phone to your own copy of Star Citizen 5.0 LIVE (`GameTelemetryService`, port `2942`, `Local Services Access = External`) over your trusted private LAN or VPN. The phone forwards coalesced player status snapshots to your paired Wear OS watch over Bluetooth (Wear OS Data Layer API).

## 2. What Data Is Processed
- **In-Game Character Status:** Player vitals (health, blood oxygen, heart rate, hydration, nutrition, body temperature, intoxication level), local environment (external temperature, atmosphere, pressure, gravity, radiation), and session context (location, jurisdiction, armistice state, crime stat, balance, tracked contract objective).
- **PC Connection Details & Passphrase:** Your gaming PC's private LAN/VPN IP or hostname, port, and Game Telemetry Passphrase, encrypted at rest inside **Android Keystore (`AES/GCM`)** on your phone. The passphrase is never sent to your watch or any external server.

## 3. Transport Security Notice
Star Citizen's built-in External gRPC service requires your passphrase but does not encrypt traffic on the local network (`h2c`). SuitLink restricts host input to private LAN/VPN addresses and recommends trusted private Wi-Fi or VPN networks only with **Game Telemetry Actions = No**.

## 4. No External Servers, Tracking, or Ads
- No player telemetry, personal data, or usage analytics are transmitted to the developer or any third party.
- The app contains no advertising SDKs, no tracking SDKs, and no in-app purchases.

## 5. Data Retention & Deletion
- Live telemetry is held in memory and in a single latest-state local cache on your watch for watch face complications and widgets.
- Disconnecting the PC or uninstalling the apps deletes all locally stored connection credentials, cached telemetry, and settings.

## 6. Support & Privacy Contact
- Repository / Issue Tracker: https://github.com/PupFidget/SuitLink-for-WearOS/issues
- Privacy & Security Contact: *(Add maintainer email before Play Store submission)*
