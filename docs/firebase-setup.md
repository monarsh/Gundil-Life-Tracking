# Firebase live mode setup

Without `app/google-services.json` the app runs in Demo mode. With it, the app uses real accounts and live sharing.

## Option A: script (recommended)
Run on your own computer (macOS, Linux, or Windows with WSL / Git Bash).

Needs Node.js 20+ with npm. Java 11+ only for the rules tests in `deploy`.
- Debian 13 / Ubuntu: `sudo apt update && sudo apt install -y nodejs npm openjdk-21-jre-headless`
- macOS: `brew install node openjdk@21`

The script stops with this help if a tool is missing.

No browser (SSH or server without desktop): sign-in shows a link. Open it on any device, sign in, and paste the code back.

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

- `project-id`: globally unique. 6-30 characters. Starts with a lowercase letter. Then lowercase letters, digits or `-`. Does not end with `-`. Example: `gundil-life-1010`. The script rejects other IDs.
- `location`: Firestore and functions region. Default `asia-southeast1` (Singapore). Saved in `.gundil-firebase`.

If `install` says "Failed to add Firebase": open https://console.firebase.google.com once, accept the terms, then run `install` again. The script adds Firebase to the project that already exists.

After `install`, turn on Email/Password sign-in in the console. The script prints the link.

## Option B: console
1. Go to https://console.firebase.google.com and create a project.
2. Add an Android app. Package name: `com.gundil.lifetracking`.
3. Download `google-services.json` to `app/`.
4. Build > Authentication > Sign-in method: turn on Email/Password.
5. Build > Firestore Database: create a database.
6. Firestore > Rules: paste `firebase/firestore.rules` and publish.
7. Upgrade to Blaze. Deploy the push function (see Push notifications).

## Free plan (Spark) or Blaze
- Spark (free): sign-in, map, sharing, places, chat, SOS all work. Notifications come from the phone itself while location sharing runs. If sharing is off or Android stops the app, no notification.
- Blaze (pay-as-you-go, needs a card): adds push by Cloud Functions, also when the app is closed. Family use stays in the free quota. Set a $1 budget alert in Google Cloud Billing.
- On Spark, the script deploys rules, then tries functions. The functions step shows a warning and the script goes on.
- New project: the Firestore API needs a few minutes after first use. The script retries the database step up to 5 times, 60 s apart.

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
| `GOOGLE_SERVICES_JSON` | Optional. Not needed when `app/google-services.json` is committed | APK build: Live mode APK |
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
- Commit `app/google-services.json` so CI builds Live mode APKs (no secret needed). It holds client IDs only; the Firestore rules protect the data. `.firebaserc` stays local.
