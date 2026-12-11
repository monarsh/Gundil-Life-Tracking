# Handover

## Project
- Personal use only. No Google Play publish. Install by APK from GitHub releases (sideload).
- App: Gundil Life Tracking. Android family location sharing.
- Package: `com.gundil.lifetracking`. minSdk 26, targetSdk 35.
- Stack: Kotlin 2.1.21, Compose (BOM 2024.12.01), AGP 8.7.3, Gradle 8.14.3, osmdroid, Play Services Location, Firebase Auth + Firestore.
- Repo: `monarsh/Gundil-Life-Tracking` (public, renamed from `Gundil-Life360`). Branch: `main`.

## Current version
- `1.0.0-alpha.4` (versionCode 4). Tag `v1.0.0-alpha.4` (made by CI). Pre-release.
- Earlier: `v1.0.0-alpha.3` (push notifications).
- Earlier: `v1.0.0-alpha.2` (rename + Firebase setup).
- Earlier: `v1.0.0-alpha.1` (old name Gundil Life360, package `com.gundil.life360`).

## Signing
- One fixed key signs every APK, so updates install over older versions.
- Gradle reads env vars `SIGNING_STORE_FILE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`. Without them, it uses the random debug key.
- CI reads secrets `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` (`gundil`), `SIGNING_KEY_PASSWORD`. Missing secrets give a CI warning and a random-key APK.
- CI log step "Show signing certificate" prints the SHA-256. Expected: `85:54:19:A0:31:CF:B1:3C:F7:A7:B5:92:EA:4C:BC:8B:93:25:77:10:2A:37:56:53:AD:C4:51:F4:6E:A2:C1:14`.
- The key was made in the cloud session and given to the user. The session cannot set GitHub secrets; the user adds them.
- `scripts/make-signing-key.sh` makes a new key. A new key needs one uninstall on each phone.
- `.signing/` is in `.gitignore`. Never commit a key.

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
- CI ships the debug build type, signed with the fixed key. Release build type (minify on) is not tested.
- History read rule allows any signed-in user. Tighten to circle members.
- No automated tests yet.
