#!/usr/bin/env bash
# Gundil Life Tracking - Firebase backend manager. Run on your own computer.
#
#   scripts/firebase.sh install <project-id> [location]   First setup: project, app, Firestore, rules, functions
#   scripts/firebase.sh deploy  [--skip-tests]            Test, then deploy rules, indexes and functions
#   scripts/firebase.sh reset                             Delete ALL Firestore data (accounts stay)
#   scripts/firebase.sh uninstall                         Delete functions and data, block access, remove local config
#   scripts/firebase.sh status                            Show project, functions and local config
#
# Options (any command): --project <id>  --dry-run (print commands, change nothing)  --yes (skip typed confirm)
# Needs: Node.js 20+ with npm. Java 11+ only for rules tests in "deploy".
# Debian/Ubuntu: sudo apt install nodejs npm   (and openjdk-21-jre-headless for rules tests)
set -Eeuo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
PACKAGE="com.gundil.lifetracking"
FUNCTIONS=(onAlertCreated onMessageCreated)
STATE=".gundil-firebase"          # local: saved region (gitignored)
FB="${FB:-npx --yes firebase-tools@latest}"

DRY=0; YES=0; SKIP_TESTS=0; PROJECT=""; ARGS=()
while [ $# -gt 0 ]; do
  case "$1" in
    --dry-run) DRY=1 ;;
    --yes|-y) YES=1 ;;
    --skip-tests) SKIP_TESTS=1 ;;
    --project) PROJECT="${2:?--project needs an id}"; shift ;;
    -h|--help) ARGS=(help) ;;
    *) ARGS+=("$1") ;;
  esac
  shift
done
CMD="${ARGS[0]:-help}"

say()  { printf '\n==> %s\n' "$*"; }
warn() { printf '!! %s\n' "$*" >&2; }
die()  { warn "$*"; exit 1; }
run()  { if [ "$DRY" = 1 ]; then printf '[dry-run] %s\n' "$*"; else "$@"; fi; }
fb()   { run $FB "$@"; }

# Firebase/Google Cloud project ID rule: 6-30 chars, lowercase letter first,
# then lowercase letters, digits or hyphens, no hyphen at the end.
valid_project_id() { [[ "$1" =~ ^[a-z][a-z0-9-]{4,28}[a-z0-9]$ ]]; }

# Stops early with install help when a needed tool is missing or too old.
preflight() { # $1 = "java" to also need Java
  local missing=()
  command -v node >/dev/null || missing+=("node")
  command -v npm  >/dev/null || missing+=("npm")
  command -v npx  >/dev/null || missing+=("npx")
  if [ "${1:-}" = java ]; then command -v java >/dev/null || missing+=("java"); fi
  if [ ${#missing[@]} -gt 0 ]; then
    warn "Missing: ${missing[*]}"
    warn "Debian/Ubuntu: sudo apt update && sudo apt install -y nodejs npm openjdk-21-jre-headless"
    warn "macOS: brew install node openjdk@21    Windows: use WSL, then the Debian command"
    warn "Or skip rules tests (no Java needed): $0 deploy --skip-tests"
    exit 1
  fi
  local major; major="$(node -p 'process.versions.node.split(".")[0]')"
  if [ "$major" -lt 20 ]; then
    die "Node.js $major is too old. Need 20+. See https://nodejs.org or use nvm."
  fi
}

# No browser here (SSH or no desktop): sign in with a code you paste.
login() {
  if [ -n "${SSH_CONNECTION:-}" ] || { [ -z "${DISPLAY:-}" ] && [ -z "${WAYLAND_DISPLAY:-}" ] && [ "$(uname)" = Linux ]; }; then
    echo "No browser on this machine: open the link below on any device, sign in, paste the code back here."
    fb login --no-localhost
  else
    fb login
  fi
}

project_id() {
  if [ -n "$PROJECT" ]; then echo "$PROJECT"; return; fi
  if [ -f .firebaserc ]; then
    node -e 'try{console.log(JSON.parse(require("fs").readFileSync(".firebaserc","utf8")).projects.default||"")}catch(e){}'
  fi
}
region() {
  if [ -n "${FUNCTION_REGION:-}" ]; then echo "$FUNCTION_REGION"; return; fi
  if [ -f "$STATE" ]; then sed -n 's/^region=//p' "$STATE"; return; fi
  echo "asia-southeast1"
}
need_project() {
  P="$(project_id)"
  [ -n "$P" ] || die "No project. Run 'install <project-id>' first, or pass --project <id>."
}
confirm() { # $1 = what will happen
  warn "$1"
  [ "$YES" = 1 ] && return 0
  [ "$DRY" = 1 ] && { echo "[dry-run] would ask to type '$P' to confirm"; return 0; }
  read -r -p "Type the project ID ($P) to continue: " answer
  [ "$answer" = "$P" ] || die "Not confirmed. Nothing changed."
}

cmd_install() {
  P="${ARGS[1]:-$PROJECT}"; [ -n "$P" ] || die "Usage: $0 install <project-id> [location]"
  valid_project_id "$P" || die "Invalid project ID '$P'. Use 6-30 chars: lowercase letter first, then a-z, 0-9 or '-', e.g. gundil-life-${P}."
  LOCATION="${ARGS[2]:-asia-southeast1}"
  [ "$DRY" = 1 ] || preflight
  say "Sign in to Firebase"; login

  if [ "$DRY" = 0 ] && $FB projects:list --json | grep -q "\"projectId\": \"$P\""; then
    say "Project $P exists"
  else
    say "Create project $P"
    if ! fb projects:create "$P" --display-name "Gundil Life Tracking"; then
      # The Google Cloud project may exist without Firebase (earlier half-done run): add Firebase to it.
      say "Add Firebase to existing Google Cloud project $P"
      if ! fb projects:addfirebase "$P"; then
        warn "Could not add Firebase to $P. Usual cause: Firebase terms not accepted yet."
        warn "1. Open https://console.firebase.google.com and accept the terms."
        warn "2. Click 'Create a project' > 'Add Firebase to Google Cloud project' > choose $P."
        warn "3. Run again: $0 install $P"
        warn "Details: firebase-debug.log"
        exit 1
      fi
    fi
  fi
  run sh -c "printf '{\n  \"projects\": {\n    \"default\": \"%s\"\n  }\n}\n' '$P' > .firebaserc"
  run sh -c "printf 'region=%s\n' '$LOCATION' > $STATE"

  say "Register Android app $PACKAGE"
  APP_ID=""
  if [ "$DRY" = 0 ]; then APP_ID="$(android_app_id)"; fi
  if [ -z "$APP_ID" ]; then
    fb apps:create ANDROID "Gundil Life Tracking" --package-name "$PACKAGE" --project "$P"
    [ "$DRY" = 1 ] || APP_ID="$(android_app_id)"
  fi

  say "Download app/google-services.json"
  fb apps:sdkconfig ANDROID "${APP_ID:-<app-id>}" --project "$P" -o app/google-services.json

  say "Create Firestore database in $LOCATION (skipped if it exists)"
  create_database

  PROJECT="$P"; SKIP_TESTS=1
  # On a deploy error, still show the manual steps (Blaze plan is the usual cause).
  trap 'warn "Deploy failed. Fix the error, then run: $0 deploy"; install_notes' ERR
  cmd_deploy
  trap - ERR
  install_notes
}

install_notes() {
  cat <<MSG

Install notes. Manual steps:
1. Turn on Email/Password sign-in:
   https://console.firebase.google.com/project/$P/authentication/providers
2. Functions need the Blaze plan. If deploy failed, upgrade here and run '$0 deploy':
   https://console.firebase.google.com/project/$P/usage/details
3. Build the app: ./gradlew assembleDebug  (starts in Live mode)
MSG
}

# A new project needs a few minutes before the Firestore API answers: retry.
create_database() {
  if [ "$DRY" = 1 ]; then fb firestore:databases:create "(default)" --location "$LOCATION" --project "$P"; return; fi
  local i out
  for i in 1 2 3 4 5 6; do
    if out="$($FB firestore:databases:create "(default)" --location "$LOCATION" --project "$P" 2>&1)"; then
      echo "$out"; return 0
    fi
    if grep -qiE "already exists|ALREADY_EXISTS" <<<"$out"; then echo "Database exists."; return 0; fi
    if grep -qiE "403|has not been used|disabled|propagate" <<<"$out" && [ "$i" -lt 6 ]; then
      echo "Firestore API is still starting. Retry $i/5 in 60 s..."
      sleep "${RETRY_SLEEP:-60}"
      continue
    fi
    echo "$out" >&2
    die "Could not create the Firestore database. Create it in the console (Build > Firestore Database > Create database, location $LOCATION), then run: $0 deploy"
  done
}

android_app_id() {
  $FB apps:list ANDROID --project "$P" --json | node -e '
    let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{
      const a=(JSON.parse(s).result||[]).find(x=>x.packageName===process.argv[1]);console.log(a?a.appId:"")})' "$PACKAGE"
}

cmd_deploy() {
  need_project
  if [ "$DRY" = 0 ]; then if [ "$SKIP_TESTS" = 0 ]; then preflight java; else preflight; fi; fi
  R="$(region)"
  say "Install function dependencies"
  run npm ci --prefix functions --no-audit --no-fund
  if [ "$SKIP_TESTS" = 0 ]; then
    say "Test functions"; run npm test --prefix functions
    say "Test Firestore rules (emulator)"
    run npm ci --prefix firebase/rules-test --no-audit --no-fund
    fb emulators:exec --only firestore --project demo-gundil "npm --prefix firebase/rules-test test"
    run rm -f firestore-debug.log
  fi
  say "Deploy Firestore rules and indexes to $P"
  fb deploy --only firestore --project "$P" --force

  say "Deploy push functions to $P (region $R). Needs the Blaze plan."
  if [ "$DRY" = 1 ]; then
    echo "[dry-run] FUNCTION_REGION=$R $FB deploy --only functions --project $P --force"
  elif ! FUNCTION_REGION="$R" $FB deploy --only functions --project "$P" --force; then
    FUNCS_FAILED=1
    warn "Functions not deployed (usual cause: free Spark plan). The app still works:"
    warn "phones show notifications themselves while sharing runs."
    warn "For push when the app is closed: upgrade to Blaze, then run: $0 deploy --skip-tests"
  fi
  if [ "$DRY" = 1 ]; then say "Dry run done. Nothing changed."
  elif [ "${FUNCS_FAILED:-0}" = 1 ]; then say "Rules deployed to $P. Functions not deployed (free plan)."
  else say "Rules and functions deployed to $P"; fi
}

wipe_data() {
  say "Delete all Firestore documents in $P"
  fb firestore:delete --all-collections --project "$P" --force
}

cmd_reset() {
  need_project
  [ "$DRY" = 1 ] || preflight
  confirm "RESET deletes ALL data in $P: circles, members, places, alerts, chat, drives, history, invites, push tokens. Accounts stay."
  wipe_data
  cat <<MSG

Reset done. Users can sign in again; each must create or join a circle.
To delete sign-in accounts too: https://console.firebase.google.com/project/$P/authentication/users
MSG
}

cmd_uninstall() {
  need_project
  [ "$DRY" = 1 ] || preflight
  R="$(region)"
  confirm "UNINSTALL deletes functions and ALL data in $P, blocks all app access and removes local Firebase config. The project itself stays."
  say "Delete functions (${FUNCTIONS[*]}) in $R"
  fb functions:delete "${FUNCTIONS[@]}" --region "$R" --project "$P" --force || warn "Some functions were not found."
  wipe_data
  say "Deploy deny-all rules"
  TMP="$(mktemp "${TMPDIR:-/tmp}/gundil-firebase-XXXXXX.json")"
  printf '{ "firestore": { "rules": "%s/firebase/firestore.deny.rules", "indexes": "%s/firebase/firestore.indexes.json" } }\n' "$ROOT" "$ROOT" > "$TMP"
  fb deploy --only firestore:rules --config "$TMP" --project "$P" --force
  rm -f "$TMP"
  say "Remove local config"
  run rm -f app/google-services.json .firebaserc "$STATE"
  cat <<MSG

Uninstall done. New app builds start in Demo mode.
To delete the whole project (stops all billing):
  https://console.firebase.google.com/project/$P/settings/general  > Delete project
Remove GitHub secrets GOOGLE_SERVICES_JSON / FIREBASE_* if you added them.
MSG
}

cmd_status() {
  P="$(project_id)"
  echo "Project:              ${P:-<none>}"
  echo "Functions region:     $(region)"
  echo "google-services.json: $([ -f app/google-services.json ] && echo present || echo missing '(app builds in Demo mode)')"
  [ -n "$P" ] || return 0
  say "Functions"; fb functions:list --project "$P" || true
}

case "$CMD" in
  install) cmd_install ;;
  deploy) cmd_deploy ;;
  reset) cmd_reset ;;
  uninstall) cmd_uninstall ;;
  status) cmd_status ;;
  help|*) sed -n '2,12p' "$0" | sed 's/^# \{0,1\}//' ;;
esac
