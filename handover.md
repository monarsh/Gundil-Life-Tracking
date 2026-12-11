# Handover

## Project
- App: Gundil Life360. Android family location sharing.
- Package: `com.gundil.life360`. minSdk 26, targetSdk 35.
- Stack: Kotlin 2.1.21, Compose (BOM 2024.12.01), AGP 8.7.3, Gradle 8.14.3, osmdroid, Play Services Location, Firebase Auth + Firestore.
- Repo: `monarsh/gundil-life360` (public). Branch: `main`.

## Current version
- `1.0.0-alpha.1` (versionCode 1). Tag `v1.0.0-alpha.1`. Pre-release.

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
- `firebase/firestore.rules`: security rules to deploy.

## Build locally
- Needs Android SDK 35 and `local.properties` with `sdk.dir`.
- `./gradlew assembleDebug`. If Maven Central returns 429, add `--max-workers=1` and retry.

## Known limits / next steps
- Alerts reach other phones only while their LocationService runs. Add FCM + Cloud Function for true push.
- Release APK is not signed with a release key. CI ships the debug APK. Add keystore secrets for signed release builds.
- History read rule allows any signed-in user. Tighten to circle members.
- No automated tests yet.
- "Life360" is a third-party trademark. Rename before Play Store publish.
