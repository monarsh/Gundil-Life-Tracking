# Gundil Life Tracking

Family location-sharing app for Android. Kotlin + Jetpack Compose.

## Features
- Live map of circle members (OpenStreetMap, no API key).
- Circles: create, join with a 6-character invite code, share invite.
- Battery level, charging state, driving speed, last-seen time per member.
- Places with arrive/leave alerts (geofences, work in background).
- SOS button: alerts the circle with location; optional emergency call.
- Push notifications for SOS, arrive, leave and low battery (live mode, Cloud Function).
- Low-battery alerts. Location history trail (last 24 h).
- Pause sharing. Restart sharing after reboot.

## Modes
- **Demo mode** (default): no backend. Simulated family circle. Sign in with any email and a 6+ character password. Join code `GUNDIL`.
- **Live mode**: real accounts and sharing through Firebase.

## Enable live mode
1. Create a Firebase project. Add an Android app with package `com.gundil.lifetracking`.
2. Enable **Authentication → Email/Password** and **Cloud Firestore**.
3. Put `google-services.json` in `app/`. Do not commit it.
4. Deploy `firebase/firestore.rules` to Firestore.
5. For CI builds, save the file content as repository secret `GOOGLE_SERVICES_JSON`.

## Build
```
./gradlew assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`. Needs JDK 17+ and Android SDK 35.

## Install (personal use)
1. On the phone, open the latest release on GitHub and download the APK.
2. Allow installs from your browser when Android asks.
3. Open the APK and install. New versions install over the old one.

## Signing
All APKs use one fixed key from GitHub secrets. See `handover.md` > Signing. Make a new key with `scripts/make-signing-key.sh`.

## Releases
- CI reads `versionName` on each push to `main`. It makes tag `v<versionName>` and a GitHub release with the APK.
- Versions with `-` (e.g. `1.0.0-alpha.4`) are pre-releases. Production notes go in `releases.md`.

## Firebase live mode
See `docs/firebase-setup.md`. Quick start: `scripts/firebase-setup.sh <project-id>`.
