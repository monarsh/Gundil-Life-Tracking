#!/usr/bin/env bash
# Gundil Life Tracking - own server (PocketBase) behind Tailscale. Run on your Debian/Ubuntu machine.
#
#   scripts/pocketbase.sh install     Install PocketBase + Gundil server files, start the service,
#                                     make a dashboard admin, install Tailscale, print the app address
#   scripts/pocketbase.sh update      Copy new Gundil server files (and --version binary), restart
#   scripts/pocketbase.sh status      Service, health, Tailscale address
#   scripts/pocketbase.sh admin       Make or reset the dashboard admin (superuser)
#   scripts/pocketbase.sh backup      Stop, archive the data folder, start (file in the current folder)
#   scripts/pocketbase.sh uninstall   Stop and remove the service and program; --purge also deletes data
#
# Options: --version <x.y.z> (PocketBase version)  --dry-run (print commands, change nothing)
#          --yes (no questions)  --purge (uninstall: delete data too)
# Needs: sudo, curl, unzip, systemd. The phones need the Tailscale app on the same tailnet.
set -Eeuo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PB_VERSION="0.40.6"
PB_HOME="${PB_HOME:-/opt/gundil-pocketbase}"      # program and server files
PB_DATA="${PB_DATA:-/var/lib/gundil-pocketbase}"  # database (keep backups of this)
PB_USER="${PB_USER:-gundil}"
PORT="${PORT:-8090}"
UNIT="gundil-pocketbase"
UNIT_FILE="${UNIT_FILE:-/etc/systemd/system/$UNIT.service}"
SYSTEMCTL="${SYSTEMCTL:-systemctl}"
TAILSCALE="${TAILSCALE:-tailscale}"
DOWNLOAD="${DOWNLOAD:-https://github.com/pocketbase/pocketbase/releases/download}"

ORIG_ARGS=("$@")
DRY=0; YES=0; PURGE=0; ARGS=()
while [ $# -gt 0 ]; do
  case "$1" in
    --dry-run) DRY=1 ;;
    --yes|-y) YES=1 ;;
    --purge) PURGE=1 ;;
    --version) PB_VERSION="${2:?--version needs x.y.z}"; shift ;;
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
ask()  { # ask "question" -> 0 for yes
  [ "$YES" = 1 ] && return 0
  local a; read -r -p "$1 [y/N] " a; [[ "$a" =~ ^[Yy] ]]
}

need_root() {
  [ "$DRY" = 1 ] && return 0
  [ "$(id -u)" = 0 ] && return 0
  command -v sudo >/dev/null || die "Run as root, or install sudo."
  exec sudo -E "$0" "${ORIG_ARGS[@]}"
}

arch() {
  case "$(uname -m)" in
    x86_64|amd64) echo amd64 ;;
    aarch64|arm64) echo arm64 ;;
    armv7l|armv7|armhf) echo armv7 ;;
    *) die "This CPU ($(uname -m)) has no PocketBase build. Use amd64, arm64 or armv7." ;;
  esac
}

valid_version() { [[ "$1" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; }

# Downloads PocketBase, checks the published SHA-256, puts the program in $PB_HOME.
install_binary() {
  valid_version "$PB_VERSION" || die "Version must look like 0.40.6"
  local a zip tmp
  a="$(arch)"; zip="pocketbase_${PB_VERSION}_linux_${a}.zip"
  say "Download PocketBase $PB_VERSION ($a)"
  if [ "$DRY" = 1 ]; then printf '[dry-run] download %s/v%s/%s, check sha256, unzip to %s\n' "$DOWNLOAD" "$PB_VERSION" "$zip" "$PB_HOME"; return; fi
  command -v unzip >/dev/null || { apt-get update -qq && apt-get install -y -qq unzip; }
  tmp="$(mktemp -d)"
  curl -fsSL -o "$tmp/$zip" "$DOWNLOAD/v$PB_VERSION/$zip"
  curl -fsSL -o "$tmp/checksums.txt" "$DOWNLOAD/v$PB_VERSION/checksums.txt"
  (cd "$tmp" && grep " $zip\$" checksums.txt | sha256sum -c --status) || die "Checksum does not match. Download stopped."
  mkdir -p "$PB_HOME"
  unzip -o -q "$tmp/$zip" pocketbase -d "$PB_HOME"
  chmod 755 "$PB_HOME/pocketbase"
  rm -rf "$tmp"
}

copy_server_files() {
  say "Copy Gundil server files"
  [ -d "$ROOT/server/pocketbase/pb_migrations" ] || die "Missing $ROOT/server/pocketbase. Run from the app repository."
  run mkdir -p "$PB_HOME/pb_hooks" "$PB_HOME/pb_migrations"
  run rm -f "$PB_HOME"/pb_hooks/*.js
  run cp "$ROOT"/server/pocketbase/pb_hooks/*.js "$PB_HOME/pb_hooks/"
  run cp "$ROOT"/server/pocketbase/pb_migrations/*.js "$PB_HOME/pb_migrations/"
}

make_user() {
  if id "$PB_USER" >/dev/null 2>&1; then return; fi
  say "Make system user $PB_USER"
  run useradd --system --home-dir "$PB_DATA" --shell /usr/sbin/nologin "$PB_USER"
}

write_unit() {
  say "Write service $UNIT"
  local text
  text="[Unit]
Description=Gundil Life Tracking server (PocketBase)
After=network-online.target
Wants=network-online.target

[Service]
User=$PB_USER
Group=$PB_USER
ExecStart=$PB_HOME/pocketbase serve --http=127.0.0.1:$PORT --dir=$PB_DATA --hooksDir=$PB_HOME/pb_hooks --migrationsDir=$PB_HOME/pb_migrations
Restart=always
RestartSec=5
NoNewPrivileges=true
ProtectSystem=strict
ProtectHome=true
PrivateTmp=true
ReadWritePaths=$PB_DATA

[Install]
WantedBy=multi-user.target"
  if [ "$DRY" = 1 ]; then printf '[dry-run] write %s:\n%s\n' "$UNIT_FILE" "$text"; return; fi
  printf '%s\n' "$text" > "$UNIT_FILE"
}

pb_as_user() { # runs the pocketbase program as the service user, on the data folder
  run runuser -u "$PB_USER" -- "$PB_HOME/pocketbase" "$@" --dir="$PB_DATA" \
    --hooksDir="$PB_HOME/pb_hooks" --migrationsDir="$PB_HOME/pb_migrations"
}

make_admin() {
  say "Dashboard admin (superuser) for $(app_url)/_/"
  local email pass
  if [ "$DRY" = 1 ]; then printf '[dry-run] pocketbase superuser upsert <email> <password>\n'; return; fi
  if [ ! -t 0 ]; then warn "No terminal: skipped. Later run: $0 admin"; return; fi
  read -r -p "Admin email: " email
  read -r -s -p "Admin password (10+ characters): " pass; echo
  [ "${#pass}" -ge 10 ] || die "Password is too short."
  pb_as_user superuser upsert "$email" "$pass" >/dev/null
  echo "Admin saved."
}

wait_healthy() {
  [ "$DRY" = 1 ] && return 0
  local i
  for i in $(seq 1 30); do
    curl -fsS "http://127.0.0.1:$PORT/api/health" >/dev/null 2>&1 && return 0
    sleep 1
  done
  warn "Server did not answer. See: journalctl -u $UNIT -n 50"
  return 1
}

# ---- Tailscale ----

ts_dns() { # this machine's Tailscale name, e.g. home.tail1234.ts.net
  "$TAILSCALE" status --json 2>/dev/null | sed -n 's/.*"DNSName": *"\([^"]*\)".*/\1/p' | head -1 | sed 's/\.$//'
}

setup_tailscale() {
  say "Tailscale"
  if ! command -v "$TAILSCALE" >/dev/null; then
    ask "Tailscale is not installed. Install it now (official script from tailscale.com)?" || die "Tailscale is needed."
    if [ "$DRY" = 1 ]; then echo "[dry-run] curl -fsSL https://tailscale.com/install.sh | sh"
    else curl -fsSL https://tailscale.com/install.sh | sh; fi
  fi
  if [ "$DRY" = 0 ] && ! "$TAILSCALE" status >/dev/null 2>&1; then
    echo "Sign in to Tailscale (open the link it prints):"
    "$TAILSCALE" up
  fi
  # HTTPS on the tailnet with a real certificate. Needs MagicDNS + HTTPS on in the admin console.
  if run timeout 90 "$TAILSCALE" serve --bg --https=443 "http://127.0.0.1:$PORT"; then
    SCHEME=https
  else
    warn "Tailscale HTTPS is off. Turn on MagicDNS and HTTPS: https://login.tailscale.com/admin/dns"
    warn "Using plain http inside the tailnet for now (Tailscale still encrypts it). Run '$0 install' again later for https."
    run "$TAILSCALE" serve --bg --http=80 "http://127.0.0.1:$PORT"
    SCHEME=http
  fi
}

app_url() {
  local dns; dns="$(ts_dns || true)"
  if [ -n "$dns" ]; then echo "${SCHEME:-https}://$dns"; else echo "http://127.0.0.1:$PORT"; fi
}

print_next() {
  local url; url="$(app_url)"
  cat <<EOF

==> Done. App address: $url
  On each phone:
   1. Install Tailscale and sign in to the same tailnet (or share this machine to their account).
   2. Open Gundil > Server > Own server (PocketBase) > enter $url > Test connection > Save.
   3. Create an account, then create or join a circle.
  Dashboard (admin): $url/_/
  Status: $0 status   Backup: $0 backup
EOF
}

# ---- commands ----

cmd_install() {
  need_root
  install_binary
  copy_server_files
  make_user
  run mkdir -p "$PB_DATA"
  run chown -R "$PB_USER:$PB_USER" "$PB_DATA"
  write_unit
  pb_as_user migrate up >/dev/null   # makes the database and Gundil collections
  run "$SYSTEMCTL" daemon-reload
  run "$SYSTEMCTL" enable --now "$UNIT"
  wait_healthy
  setup_tailscale
  make_admin
  print_next
}

cmd_update() {
  need_root
  [ -x "$PB_HOME/pocketbase" ] || [ "$DRY" = 1 ] || die "Not installed. Run: $0 install"
  local cur=""
  [ "$DRY" = 1 ] || cur="$("$PB_HOME/pocketbase" --version 2>/dev/null | awk '{print $NF}')"
  if [ "$cur" != "$PB_VERSION" ]; then install_binary; fi
  copy_server_files
  run "$SYSTEMCTL" restart "$UNIT"   # new migrations run at start
  wait_healthy && echo "Updated. PocketBase $PB_VERSION."
}

cmd_status() {
  "$SYSTEMCTL" --no-pager status "$UNIT" | head -5 || true
  if curl -fsS "http://127.0.0.1:$PORT/api/health" >/dev/null 2>&1; then echo "Health: OK"; else echo "Health: no answer"; fi
  if command -v "$TAILSCALE" >/dev/null; then
    "$TAILSCALE" serve status 2>/dev/null || true
    echo "App address: $(app_url)"
  else
    echo "Tailscale: not installed"
  fi
}

cmd_admin() { need_root; make_admin; }

cmd_backup() {
  need_root
  local out; out="$PWD/gundil-pb-backup-$(date +%Y%m%d-%H%M%S).tar.gz"
  say "Backup to $out (the server stops for a few seconds)"
  run "$SYSTEMCTL" stop "$UNIT"
  run tar -czf "$out" -C "$PB_DATA" .
  run "$SYSTEMCTL" start "$UNIT"
  echo "Restore: stop the service, extract into $PB_DATA, chown -R $PB_USER:$PB_USER $PB_DATA, start."
}

cmd_uninstall() {
  need_root
  ask "Remove the Gundil server program and service?" || exit 0
  run "$SYSTEMCTL" disable --now "$UNIT" || true
  run rm -f "$UNIT_FILE"
  run "$SYSTEMCTL" daemon-reload
  command -v "$TAILSCALE" >/dev/null && run "$TAILSCALE" serve reset || true
  run rm -rf "$PB_HOME"
  if [ "$PURGE" = 1 ]; then
    if [ "$YES" != 1 ]; then
      local t; read -r -p "Type DELETE to delete all data in $PB_DATA: " t
      [ "$t" = DELETE ] || die "Data kept."
    fi
    run rm -rf "$PB_DATA"
    run userdel "$PB_USER" || true
    echo "Data deleted."
  else
    echo "Data kept in $PB_DATA (use --purge to delete)."
  fi
}

case "$CMD" in
  install) cmd_install ;;
  update) cmd_update ;;
  status) cmd_status ;;
  admin) cmd_admin ;;
  backup) cmd_backup ;;
  uninstall) cmd_uninstall ;;
  help|*) sed -n '2,15p' "$0" | sed 's/^# \{0,1\}//' ;;
esac
