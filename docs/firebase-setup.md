# Firebase live mode setup

Without `app/google-services.json` the app runs in Demo mode. With it, the app uses real accounts and live sharing.

## Option A: script (recommended)
Run on your own computer (macOS, Linux, or Windows with WSL / Git Bash). Needs Node.js 18+.

| Command | What it does |
|---|---|
| `scripts/firebase.sh install <project-id> [location]` | Sign in, create project, register Android app, download `app/google-services.json`, create Firestore, deploy rules and functions |
| `scripts/firebase.sh deploy` | Run function and rules tests, then deploy rules, indexes and functions. `--skip-tests` skips tests (rules tests need Java 11+) |
| `scripts/firebase.sh reset` | Delete ALL Firestore data. Sign-in accounts stay |
| `scripts/firebase.sh uninstall` | Delete functions and all data, block all access with deny-all rules, remove local config. The project stays |
| `scripts/firebase.sh status` | Show project, region, functions, local config |

Options for every command:
- `--project <id>`: use another project than the one in `.firebaserc`.
- `--dry-run`: print the commands, change nothing. Use it first.
- `--yes`: skip the typed confirm for `reset` and `uninstall`.

`reset` and `uninstall` ask you to type the project ID. Wrong input changes nothing.

- `project-id`: globally unique, lowercase, e.g. `gundil-life-tracking-abc`.
- `location`: Firestore and functions region. Default `asia-southeast1` (Singapore). Saved in `.gundil-firebase`.

After `install`, turn on Email/Password sign-in in the console. The script prints the link.

## Option B: console
1. Go to https://console.firebase.google.com and create a project.
2. Add an Android app. Package name: `com.gundil.lifetracking`.
3. Download `google-services.json` to `app/`.
4. Build > Authentication > Sign-in method: turn on Email/Password.
5. Build > Firestore Database: create a database.
6. Firestore > Rules: paste `firebase/firestore.rules` and publish.
7. Upgrade to Blaze. Deploy the push function (see Push notifications).

## Push notifications
The Cloud Function `onAlertCreated` (`functions/index.js`) sends a push to every other circle member when an alert is written: SOS, arrive, leave, low battery.
- Needs the **Blaze** (pay-as-you-go) plan. Cloud Functions do not run on the free Spark plan. Normal family use stays inside the free quota.
- Region: the function runs in `asia-southeast1`. Use the same region as your Firestore database. To change it, set repo variable `FUNCTION_REGION`, or pass the location to the setup script.
- Deploy: `scripts/firebase.sh deploy`.
- Each phone stores its push token in `users/{uid}.fcmTokens`. The app adds it on sign-in and removes it on sign-out. The function removes dead tokens.
- Android 13+: allow notifications when the app asks.

## GitHub secrets (for CI)
Repo Settings > Secrets and variables > Actions > New repository secret.

| Secret | Value | Used by |
|---|---|---|
| `GOOGLE_SERVICES_JSON` | Full content of `app/google-services.json` | APK build: Live mode APK |
| `FIREBASE_PROJECT_ID` | Your project ID | Backend deploy |
| `FIREBASE_SERVICE_ACCOUNT` | Service account JSON key | Backend deploy (rules + functions) |

Make the service account key: Firebase console > Project settings > Service accounts > Generate new private key. If deploy fails, give the service account these roles in Google Cloud IAM: Firebase Admin, Cloud Functions Admin, Service Account User, Artifact Registry Administrator.

## Check it works
1. Install the APK on two phones.
2. Settings tab shows "Mode: Live (Firebase)".
3. Phone 1: create an account, create a circle, share the invite code.
4. Phone 2: create an account, join with the code.
5. Both phones show each other on the map.
6. Close the app on phone 2. Press SOS on phone 1. Phone 2 gets a push notification.

## Notes
- `google-services.json` and `.firebaserc` are in `.gitignore`. Do not commit them.
