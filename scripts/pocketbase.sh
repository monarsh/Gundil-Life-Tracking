#!/usr/bin/env bash
# Gundil Life Tracking - own server (PocketBase) on your LAN. Run on your Debian/Ubuntu machine.
# Phones reach it on the LAN, or away from home through your Tailscale subnet router.
#
#   scripts/pocketbase.sh install     Install PocketBase + Gundil server files, start the service,
#                                     make a dashboard admin, print the app address
#   scripts/pocketbase.sh update      Copy new Gundil server files (and --version binary), restart
#   scripts/pocketbase.sh status      Service, health, app address
#   scripts/pocketbase.sh admin       Make or reset the dashboard admin (superuser)
#   scripts/pocketbase.sh backup      Stop, archive the data folder, start (file in the current folder)
#   scripts/pocketbase.sh uninstall   Stop and remove the service and program; --purge also deletes data
#
# Options: --version <x.y.z> (PocketBase version)  --dry-run (print commands, change nothing)
#          --yes (no questions)  --purge (uninstall: delete data too)
#          --listen <ip> (install: listen on one address; default 0.0.0.0 = all, LAN included)
#          --port <n> (default 8090)
# Needs: sudo, curl, unzip, systemd. Give the server a fixed LAN IP (DHCP reservation in the router).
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
DOWNLOAD="${DOWNLOAD:-https://github.com/pocketbase/pocketbase/releases/download}"

ORIG_ARGS=("$@")
DRY=0; YES=0; PURGE=0; ARGS=(); LISTEN="${LISTEN:-0.0.0.0}"
while [ $# -gt 0 ]; do
  case "$1" in
    --dry-run) DRY=1 ;;
    --yes|-y) YES=1 ;;
    --purge) PURGE=1 ;;
    --listen) LISTEN="${2:?--listen needs an IP}"; shift ;;
    --port) PORT="${2:?--port needs a number}"; shift ;;
    --version) PB_VERSION="${2:?--version needs x.y.z}"; shift ;;
    -h|--help) ARGS=(help) ;;
    *) ARGS+=("$1") ;;
  esac
  shift
done
CMD="${ARGS[0]:-help}"
[[ "$PORT" =~ ^[0-9]+$ ]] || { echo "!! --port must be a number" >&2; exit 1; }
[[ "$LISTEN" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "!! --listen must be an IPv4 address" >&2; exit 1; }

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
ExecStart=$PB_HOME/pocketbase serve --http=$LISTEN:$PORT --dir=$PB_DATA --hooksDir=$PB_HOME/pb_hooks --migrationsDir=$PB_HOME/pb_migrations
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
  read -r -s -p "Admin password (6+ characters): " pass; echo
  [ "${#pass}" -ge 6 ] || die "Password is too short (6+ characters)."
  pb_as_user superuser upsert "$email" "$pass" >/dev/null
  echo "Admin saved."
}

wait_healthy() {
  [ "$DRY" = 1 ] && return 0
  local i
  for i in $(seq 1 30); do
    curl -fsS "http://$(health_host):$PORT/api/health" >/dev/null 2>&1 && return 0
    sleep 1
  done
  warn "Server did not answer. See: journalctl -u $UNIT -n 50"
  return 1
}

# ---- LAN ----

lan_ip() { # this machine's main LAN IPv4 (override with LAN_IP=...)
  if [ -n "${LAN_IP:-}" ]; then echo "$LAN_IP"; return; fi
  ip -4 route get 1.1.1.1 2>/dev/null | sed -n 's/.* src \([0-9.]*\).*/\1/p' | head -1
}

# Host to check health on: the listen address, or localhost when listening on all addresses.
health_host() {
  local l="$LISTEN"
  if [ -f "$UNIT_FILE" ]; then l="$(sed -n 's/.*--http=\([^ ]*\):[0-9]*.*/\1/p' "$UNIT_FILE" | head -1)"; fi
  if [ -z "$l" ] || [ "$l" = 0.0.0.0 ]; then echo 127.0.0.1; else echo "$l"; fi
}

app_url() {
  local ip; ip="$( [ "$LISTEN" != 0.0.0.0 ] && echo "$LISTEN" || lan_ip)"
  echo "http://${ip:-<server-lan-ip>}:$PORT"
}

# Debian with ufw on: the port must be open for phones on the LAN and the Tailscale subnet route.
open_firewall() {
  command -v ufw >/dev/null || return 0
  ufw status 2>/dev/null | grep -q "Status: active" || return 0
  if ask "Firewall (ufw) is on. Allow port $PORT/tcp so phones can reach the server?"; then
    run ufw allow "$PORT/tcp"
  else
    warn "Port $PORT stays closed. Phones cannot connect until you allow it."
  fi
}

print_next() {
  local url; url="$(app_url)"
  cat <<EOF

==> Done. App address: $url
  On each phone:
   1. At home: Wi-Fi on. Away: Tailscale app on, using your subnet router (route to this LAN).
   2. Open Gundil > Server > Own server (PocketBase) > enter $url > Test connection > Save.
   3. Create an account, then create or join a circle.
  Give this machine a fixed LAN IP (DHCP reservation in your router), or the address changes.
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
  run "$SYSTEMCTL" restart "$UNIT"   # picks up a changed address on a second install
  wait_healthy
  open_firewall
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
  if [ -f "$UNIT_FILE" ]; then
    LISTEN="$(sed -n 's/.*--http=\([^ ]*\):[0-9]*.*/\1/p' "$UNIT_FILE" | head -1)"
    PORT="$(sed -n 's/.*--http=[^ ]*:\([0-9]*\).*/\1/p' "$UNIT_FILE" | head -1)"
  fi
  "$SYSTEMCTL" --no-pager status "$UNIT" | head -5 || true
  if curl -fsS "http://$(health_host):$PORT/api/health" >/dev/null 2>&1; then echo "Health: OK"; else echo "Health: no answer"; fi
  echo "App address: $(app_url)"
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
  help|*) sed -n '2,18p' "$0" | sed 's/^# \{0,1\}//' ;;
esac
