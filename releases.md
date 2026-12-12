# Releases

Production release notes. Each production version concludes its pre-releases.

## Production releases
None yet.

## Pending pre-releases (not yet concluded)
- v1.0.0-alpha.1 — First build. Map, circles, invite codes, places and geofence alerts, SOS, battery and driving status, location history, demo mode, optional Firebase live mode, CI APK build.
- v1.0.0-alpha.2 — Rename app to Gundil Life Tracking. Package is now `com.gundil.lifetracking`. Add Firebase live mode setup: setup script, guide, rules deploy workflow, `firebase.json`. Show clear errors for common Firebase setup faults.
- v1.0.0-alpha.3 — Push notifications. Cloud Function `onAlertCreated` sends SOS, arrive, leave and low-battery alerts to other circle members by FCM, also when the app is closed. App stores push tokens and shows pushed alerts. Backend deploy workflow now tests and deploys functions. Needs Blaze plan.
- v1.0.0-alpha.4 — Fixed signing key. Every APK signed with the same key installs over the previous version, so app data stays. CI loads the key from GitHub secrets and prints the certificate SHA-256. Script `scripts/make-signing-key.sh` makes a new key. App is for personal use; no Google Play publish.
- v1.0.0-alpha.5 — Gradle and CI set to use the repo key `signing/repo-signing.jks`. The key file was missing from the commit, so this APK still has a random key.
- v1.0.0-alpha.6 — Android Auto support: member map with distance and battery, tap to navigate, places list, SOS from the car. Tablet layout: side navigation rail and member panel on wide screens; Wi-Fi-only tablets supported. Commit the repo signing key: first APK with the fixed key. Uninstall alpha.1–5 once first.
- v1.0.0-alpha.7 — Tighter Firestore rules. Location history moved under each circle; only circle members can read it. Circles are readable by members only. Joining uses invite code documents that cannot be listed. 12 rules tests on the Firestore emulator, run in CI.
- v1.0.0-alpha.8 — Automatic tests: 22 app tests (data, formatting, distance, and Auth/Circle/Settings screens with Robolectric). CI runs them before each APK build and uploads a report on failure.
- v1.0.0-alpha.9 — New features: circle chat with push notifications, check-in button, automatic drive detection with a 7-day driving report per member, dark map in dark theme. Settings moved to the gear icon; Chat is a tab. Rules and tests for chat and drives (29 app, 5 function, 14 rules tests).
- v1.0.0-alpha.10 — Backend script `scripts/firebase.sh`: install, deploy (with tests), reset (delete all data), uninstall (delete functions and data, block access, remove local config), status. Dry-run mode and typed confirm for destructive commands. App code unchanged.
- v1.0.0-alpha.11 — Backend script fixes: checks for Node.js 20+, npm, npx and Java, with install commands for Debian, Ubuntu and macOS. Rejects invalid project IDs before any change. Sign-in works on machines without a browser (SSH).
- v1.0.0-alpha.12 — Backend script: when project creation fails after the Google Cloud project exists, add Firebase to that project; else show the console steps. Ignore `firebase-debug.log`.
- v1.0.0-alpha.13 — Free plan fallback: the phone shows alert and chat notifications itself while location sharing runs, so notifications work without Cloud Functions (Spark plan). With push on the Blaze plan, each alert or message still shows only once.
- v1.0.0-alpha.14 — Backend script: retry Firestore database creation while a new project's API starts; deploy rules and functions separately, so rules deploy on the free plan and a functions failure is only a warning. `app/google-services.json` can now be committed, so CI builds Live mode APKs without secrets.
- v1.0.0-alpha.15 — First Live mode APK: built with the Firebase config of project `gundil-life-1`. Real accounts, circles and location sharing between phones. Demo mode is no longer in the APK.
- v1.0.0-alpha.16 — Fixes from the first live test. Members now show right after you create or join a circle (no restart). Location shows indoors and when you stay home: the phone sends a fix at start, after any 10 m move, and at least every 2 minutes. New Settings section "Location status" with permission checks, last fix, last send, "Send my location now" and battery settings.
- v1.0.0-alpha.17 — Self update. The app checks GitHub releases when opened (at most every 6 hours) and in Settings > App updates. It downloads the new APK, checks its SHA-256, and opens the Android installer. Options: include pre-releases, skip a version. First install with this feature is manual; later versions update from inside the app.
- v1.0.0-alpha.18 — Emergency number is empty by default (no preset 999). With no number, SOS only alerts the circle and the "SOS + call" button is hidden. Set a number in Settings > Emergency.
- v1.0.0-alpha.19 — Smart Life (Tuya) automation. When chosen circle members arrive at or leave a place, run a Smart Life Tap-to-Run scene (for example open the autogate) or turn a switch on or off. Settings > Smart Life automation. Optional "ask first" notification, 5-minute cooldown, run log. Keys stay on the phone. Guide: `docs/smart-life.md`.
- v1.0.0-alpha.20 — Smart Life rule "All away": when all chosen members (1, 2, 3 or every member) are away from a place, run a scene (for example close the autogate) or turn switches on or off. Runs once when the last member leaves. Uses member locations with a 50 m margin; a phone with no location for 30 minutes counts as away.
