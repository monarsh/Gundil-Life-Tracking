#!/usr/bin/env bash
# One-time Firebase setup for Gundil Life Tracking live mode.
# Usage: scripts/firebase-setup.sh <project-id> [firestore-location]
# Needs: Node.js 18+. Run on your own computer (it opens a browser to sign in).
set -euo pipefail

PROJECT_ID="${1:?Usage: $0 <project-id> [location]}"
LOCATION="${2:-asia-southeast1}"
PACKAGE="com.gundil.lifetracking"
FB="npx --yes firebase-tools@latest"
cd "$(dirname "$0")/.."

echo "==> Sign in to Firebase"
$FB login

if $FB projects:list --json | grep -q "\"projectId\": \"$PROJECT_ID\""; then
  echo "==> Project $PROJECT_ID exists"
else
  echo "==> Create project $PROJECT_ID"
  $FB projects:create "$PROJECT_ID" --display-name "Gundil Life Tracking"
fi
printf '{\n  "projects": {\n    "default": "%s"\n  }\n}\n' "$PROJECT_ID" > .firebaserc

APP_ID=$($FB apps:list ANDROID --project "$PROJECT_ID" --json \
  | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const a=(JSON.parse(s).result||[]).find(x=>x.packageName===process.argv[1]);console.log(a?a.appId:"")})' "$PACKAGE")
if [ -z "$APP_ID" ]; then
  echo "==> Register Android app $PACKAGE"
  $FB apps:create ANDROID "Gundil Life Tracking" --package-name "$PACKAGE" --project "$PROJECT_ID"
  APP_ID=$($FB apps:list ANDROID --project "$PROJECT_ID" --json \
    | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const a=(JSON.parse(s).result||[]).find(x=>x.packageName===process.argv[1]);console.log(a.appId)})' "$PACKAGE")
fi

echo "==> Download app/google-services.json"
$FB apps:sdkconfig ANDROID "$APP_ID" --project "$PROJECT_ID" -o app/google-services.json

echo "==> Create Firestore database in $LOCATION (skipped if it exists)"
$FB firestore:databases:create "(default)" --location "$LOCATION" --project "$PROJECT_ID" || true

echo "==> Deploy Firestore rules"
$FB deploy --only firestore --project "$PROJECT_ID"

echo "==> Deploy push notification function (needs Blaze plan)"
(cd functions && npm ci --no-audit --no-fund)
if ! FUNCTION_REGION="$LOCATION" $FB deploy --only functions --project "$PROJECT_ID"; then
  echo "!! Functions deploy failed. Upgrade to the Blaze plan:"
  echo "   https://console.firebase.google.com/project/$PROJECT_ID/usage/details"
  echo "   Then run: npx firebase-tools deploy --only functions --project $PROJECT_ID"
fi

cat <<MSG

Done. Two manual steps remain:
1. Turn on Email/Password sign-in:
   https://console.firebase.google.com/project/$PROJECT_ID/authentication/providers
2. Add GitHub secrets (repo Settings > Secrets and variables > Actions):
   GOOGLE_SERVICES_JSON  = content of app/google-services.json
   FIREBASE_PROJECT_ID   = $PROJECT_ID
   FIREBASE_SERVICE_ACCOUNT = service account JSON key (for rules deploy in CI)
Then build: ./gradlew assembleDebug  (app starts in Live mode)
MSG
