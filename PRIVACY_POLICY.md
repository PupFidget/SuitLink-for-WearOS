# Privacy Policy (Template — Update Contact Details Before Play Store Release)

**Last Updated:** 2026-12-20  
**Project:** Unofficial Star Citizen Companion for Wear OS (Name TBA)

This project is unofficial and independent. It is neither endorsed nor supported by Roberts Space Industries or Cloud Imperium Games.

## 1. Local-Only Data Processing
This software reads live player status telemetry from your local copy of Star Citizen 5.0 LIVE on your own Windows PC (`127.0.0.1:2942`) and sends that status over your local home network (`wss://`) to your paired Android phone, which forwards it to your paired Wear OS watch over Bluetooth (Wear OS Data Layer API).

## 2. What Data Is Processed
- **In-Game Character Status:** Player vitals (health, blood oxygen, heart rate, hydration, nutrition, body temperature, intoxication level), local environment (external temperature, atmosphere, pressure, gravity, radiation), and session context (location, jurisdiction, armistice state, crime stat, balance, tracked contract objective).
- **Pairing Credentials:** A randomly generated local pairing token and TLS certificate fingerprint stored locally on your Windows PC (encrypted with Windows DPAPI) and Android phone (encrypted with Android Keystore).
- **Game Telemetry Passphrase:** Stays strictly on your Windows PC and is never transmitted to your phone, watch, or any external server.

## 3. No External Servers, Tracking, or Ads
- No player telemetry, personal data, or usage analytics are transmitted to the developer or any third party.
- The app contains no advertising SDKs, no tracking SDKs, and no in-app purchases.

## 4. Data Retention & Deletion
- Live telemetry is held in memory and in a single latest-state local cache on your watch for watch face complications and widgets.
- Unpairing the phone or uninstalling the apps deletes all locally stored pairing tokens, cached telemetry, and settings.

## 5. Support & Privacy Contact
- Repository / Issue Tracker: *(Add public GitHub URL before release)*
- Privacy & Security Contact: *(Add maintainer email before Play Store submission)*
