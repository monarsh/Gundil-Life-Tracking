# Handover

## Project
- App: Gundil Life Tracking. Android family location sharing.
- Package: `com.gundil.lifetracking`. minSdk 26, targetSdk 35.
- Stack: Kotlin 2.1.21, Compose (BOM 2024.12.01), AGP 8.7.3, Gradle 8.14.3, osmdroid, Play Services Location, Firebase Auth + Firestore.
- Repo: `monarsh/Gundil-Life-Tracking` (public, renamed from `Gundil-Life360`). Branch: `main`.

## Current version
- `1.0.0-alpha.3` (versionCode 3). Tag `v1.0.0-alpha.3` (made by CI). Pre-release.
- Earlier: `v1.0.0-alpha.2` (rename + Firebase setup).
- Earlier: `v1.0.0-alpha.1` (old name Gundil Life360, package `com.gundil.life360`).

## Release rules (from user)
- Use semantic versioning.
- Publish every fix or change as a pre-release version with a tag (`vX.Y.Z-alpha.N`).
- Release production only when the user asks. Production concludes earlier pre-releases.
- Write production notes in `releases.md`.
- Update this file after every change. Commit and push to `main`.
- Runner: repo is public, so CI uses GitHub-hosted `ubuntu-latest`.

## How to release
1. Set `versionName` and `versionCode` in `app/build.gradle.kts`.
2. Update `releases.md` and this file.
3. Commit and push `main`.
4. CI (`.github/workflows/android.yml`) reads `versionName`, creates tag `v<versionName>` and the GitHub release with the APK. Versions with `-` become pre-releases. Bump the version for every change, or CI skips the release.
- Note: this cloud session cannot push tags. CI creates them.

## Code map
- `data/Repository.kt`: backend interface.
- `data/FirebaseRepository.kt`: live backend. Firestore layout in its header comment.
- `data/DemoRepository.kt`: offline backend with simulated members.
- `data/ServiceLocator.kt`: picks Firebase if `google-services.json` was present at build, else Demo.
- `location/LocationService.kt`: foreground service. Publishes location, syncs geofences, notifies alerts.
- `location/GeofenceSync.kt`, `GeofenceReceiver.kt`: place arrive/leave alerts.
- `location/BootReceiver.kt`: restarts sharing after reboot.
- `ui/MainViewModel.kt`: app state. `ui/screens/*`: Auth, Map, Places, Alerts, Circle, Settings.
- `firebase/firestore.rules`: security rules. `firebase.json` points Firebase CLI to them.
- `scripts/firebase-setup.sh`: one-time Firebase project setup (run on user's computer).
- `docs/firebase-setup.md`: Firebase guide and GitHub secrets list.
- `.github/workflows/firebase-deploy.yml`: tests functions; deploys rules + functions when `firebase/**`, `functions/**` or `firebase.json` change. Needs secrets `FIREBASE_SERVICE_ACCOUNT`, `FIREBASE_PROJECT_ID`. Deploy skips if missing. Optional repo variable `FUNCTION_REGION`.
- `functions/index.js`: Cloud Function `onAlertCreated`. Sends FCM data messages to circle members except sender. Removes dead tokens.
- `functions/message.js` + `functions/test/`: payload helpers and unit tests (`npm test`).
- `location/PushService.kt`: receives FCM data messages, shows notifications (SOS on high-priority channel).
- `data/PushTokens.kt`: saves token to `users/{uid}.fcmTokens` on sign-in and start; removes on sign-out.

## Build locally
- Needs Android SDK 35 and `local.properties` with `sdk.dir`.
- `./gradlew assembleDebug`. If Maven Central returns 429, add `--max-workers=1` and retry.

## Firebase status
- Setup files are ready. User has not created the Firebase project yet.
- No Google account is signed in to the cloud session. The user must run `scripts/firebase-setup.sh` or use the console.
- App shows friendly errors for: Email/Password off, rules not deployed, no Firestore database.

## Known limits / next steps
- Push needs Blaze plan and a deployed function. Not tested end-to-end: no Firebase project exists yet.
- Live mode: LocationService no longer shows alerts from the Firestore listener (FCM does it). Demo mode still notifies locally.
- Release APK is not signed with a release key. CI ships the debug APK. Add keystore secrets for signed release builds.
- History read rule allows any signed-in user. Tighten to circle members.
- No automated tests yet.
