# Firebase live mode setup

Without `app/google-services.json` the app runs in Demo mode. With it, the app uses real accounts and live sharing.

## Option A: script (recommended)
Run on your own computer. Needs Node.js 18+.
```
scripts/firebase-setup.sh <project-id> [location]
```
- `project-id`: globally unique, lowercase, e.g. `gundil-life-tracking-abc`.
- `location`: Firestore region. Default `asia-southeast1` (Singapore).

The script signs you in, creates the project, registers the Android app, downloads `app/google-services.json`, creates Firestore and deploys the rules.

Then turn on Email/Password sign-in in the console. The script prints the link.

## Option B: console
1. Go to https://console.firebase.google.com and create a project.
2. Add an Android app. Package name: `com.gundil.lifetracking`.
3. Download `google-services.json` to `app/`.
4. Build > Authentication > Sign-in method: turn on Email/Password.
5. Build > Firestore Database: create a database.
6. Firestore > Rules: paste `firebase/firestore.rules` and publish.

## GitHub secrets (for CI)
Repo Settings > Secrets and variables > Actions > New repository secret.

| Secret | Value | Used by |
|---|---|---|
| `GOOGLE_SERVICES_JSON` | Full content of `app/google-services.json` | APK build: Live mode APK |
| `FIREBASE_PROJECT_ID` | Your project ID | Rules deploy |
| `FIREBASE_SERVICE_ACCOUNT` | Service account JSON key | Rules deploy |

Make the service account key: Firebase console > Project settings > Service accounts > Generate new private key. Give it the role "Firebase Rules Admin" in Google Cloud IAM if deploy fails.

## Check it works
1. Install the APK on two phones.
2. Settings tab shows "Mode: Live (Firebase)".
3. Phone 1: create an account, create a circle, share the invite code.
4. Phone 2: create an account, join with the code.
5. Both phones show each other on the map.

## Notes
- `google-services.json` and `.firebaserc` are in `.gitignore`. Do not commit them.
- Alerts reach other phones only while their sharing service runs. Push notifications (FCM) are a future step.
