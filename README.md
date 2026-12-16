<p align="center"><img src="docs/brand/logo.png" alt="Gundil Life Tracking" width="440"></p>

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
- Circle chat with push notifications.
- Check-in button: tells the circle where you are (names the place if you are inside one).
- Driving report: trips, distance and top speed per member, last 7 days. Drives are detected automatically.
- Dark map in dark theme.
- Pause sharing. Restart sharing after reboot.

## Devices
- **Phone**: full app. Bottom navigation, member list under the map.
- **Tablet / foldable / landscape** (width 600 dp+): side navigation rail, member panel beside the map. Wi-Fi-only tablets work (GPS and phone radio optional).
- **Car (Android Auto)**: member map and list with distance and battery, tap to navigate, Places list, SOS button. Android Automotive OS (built-in car system without phone) is not supported.

### Turn on Android Auto for this app
Android Auto hides apps not installed from Google Play. Do this once on the phone:
1. Open Android Auto settings (Settings > Connected devices > Android Auto).
2. Tap **Version** 10 times to turn on developer mode. Confirm.
3. Menu (three dots) > **Developer settings** > turn on **Unknown sources**.
4. Connect to the car. Gundil Life Tracking appears in the app launcher.

## Modes
- **Demo mode** (default): no backend. Simulated family circle. Sign in with any email and a 6+ character password. Join code `GUNDIL`.
- **Live mode**: real accounts and sharing through Firebase. Release APKs from v1.0.0-alpha.15 use Live mode (project `gundil-life-1`).
- **Own server** (from v1.0.0-alpha.41): your own PocketBase server on your LAN; away from home through your Tailscale subnet router. Free, open source, no write limits. Choose it with the Server button on the sign-in screen. Guide: `docs/own-server.md`. Setup: `scripts/pocketbase.sh install`.
- **Supabase** (from v1.0.0-alpha.50): free hosted Postgres with live updates. Works on any internet, no home server. Choose it with the Server button. Guide: `docs/supabase.md`. Setup: run `server/supabase/gundil.sql` once in the Supabase SQL Editor.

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
4. From v1.0.0-alpha.17 the app updates itself: it shows "Update available" when a new release is on GitHub. Allow "Install unknown apps" for Gundil Life Tracking once.

## Signing
All APKs use one fixed key: `signing/repo-signing.jks` (public, for personal sideload use). See `handover.md` > Signing.

## Releases
- CI reads `versionName` on each push to `main`. It makes tag `v<versionName>` and a GitHub release with the APK.
- Versions with `-` (e.g. `1.0.0-alpha.4`) are pre-releases. Production notes go in `releases.md`.

## Firebase live mode
See `docs/firebase-setup.md`. Backend commands, run on your computer:
```
scripts/firebase.sh install <project-id>   # first setup
scripts/firebase.sh deploy                 # test + deploy rules and functions
scripts/firebase.sh reset                  # delete all data
scripts/firebase.sh uninstall              # remove backend
```
Add `--dry-run` to see the commands first.

## Smart Life automation
Open an autogate or turn on Smart Life switches when a member arrives at a place. Settings > Smart Life automation. Guide: `docs/smart-life.md`.
