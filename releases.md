# Releases

Production release notes. Each production version concludes its pre-releases.

## Production releases
None yet.

## Pending pre-releases (not yet concluded)
- v1.0.0-alpha.1 — First build. Map, circles, invite codes, places and geofence alerts, SOS, battery and driving status, location history, demo mode, optional Firebase live mode, CI APK build.
- v1.0.0-alpha.2 — Rename app to Gundil Life Tracking. Package is now `com.gundil.lifetracking`. Add Firebase live mode setup: setup script, guide, rules deploy workflow, `firebase.json`. Show clear errors for common Firebase setup faults.
- v1.0.0-alpha.3 — Push notifications. Cloud Function `onAlertCreated` sends SOS, arrive, leave and low-battery alerts to other circle members by FCM, also when the app is closed. App stores push tokens and shows pushed alerts. Backend deploy workflow now tests and deploys functions. Needs Blaze plan.
- v1.0.0-alpha.4 — Fixed signing key. Every APK signed with the same key installs over the previous version, so app data stays. CI loads the key from GitHub secrets and prints the certificate SHA-256. Script `scripts/make-signing-key.sh` makes a new key. App is for personal use; no Google Play publish.
- v1.0.0-alpha.5 — Sign every APK with the repo key `signing/repo-signing.jks`. No GitHub secrets needed. From this version, updates install over the old app. Uninstall alpha.1–4 once first.
