# Own server: PocketBase + Tailscale

Run the Gundil backend on your own Debian/Ubuntu machine instead of Firebase. It is free and
open source, with no write limits. Only devices in your Tailscale network (tailnet) can reach it.

## What you need
- A Debian/Ubuntu machine that stays on (PC, mini PC, Raspberry Pi 4/5). amd64, arm64 or armv7.
- A free Tailscale account. Check Tailscale's current free plan limits for users and devices.
- This repository on that machine: `git clone https://github.com/monarsh/Gundil-Life-Tracking`.

## Set up the server

### Without MagicDNS (Tailscale IP)
1. Run: `scripts/pocketbase.sh install --no-magicdns`
   - PocketBase listens only on this machine's Tailscale IP, port 8090. The LAN and the
     internet cannot reach it.
   - App address: `http://100.x.y.z:8090`. Plain http, but Tailscale encrypts all traffic.
   - The app allows plain http only for Tailscale addresses (100.64.0.0/10).
2. Note the "App address" it prints. The IP stays the same for this machine.

### With MagicDNS (https name)
1. Turn on MagicDNS and HTTPS certificates: https://login.tailscale.com/admin/dns
2. Run: `scripts/pocketbase.sh install`
   - Downloads PocketBase (checks the published SHA-256), copies `server/pocketbase`.
   - Makes the service `gundil-pocketbase` (listens on 127.0.0.1:8090 only).
   - Installs Tailscale if missing and signs in.
   - Runs `tailscale serve`: the app address is `https://<machine>.<tailnet>.ts.net`.
   - Asks for a dashboard admin email and password.
3. Note the "App address" it prints.

If Tailscale HTTPS is off, the script stops and tells you to use `--no-magicdns`.
To switch mode later, run `install` again with or without `--no-magicdns`. Data stays.

## Set up each phone
1. Install the Tailscale app. Sign in to the same tailnet. For family members with their own
   Tailscale account, share the server machine to them (admin console > Machines > Share).
2. Keep Tailscale on (Always-on VPN in Android settings helps).
3. Gundil > sign-in screen > Server > Own server (PocketBase) > enter the address >
   Test connection > Save. The app restarts.
4. Create an account. Create a circle, or join one with its invite code.
5. Optional: Settings > Backup > Import a settings file exported earlier: places and Smart Life rules come back.

## Daily use
- `scripts/pocketbase.sh status`: service, health, address.
- `scripts/pocketbase.sh update`: after `git pull`, copies new server files and restarts.
- `scripts/pocketbase.sh backup`: archives the database to the current folder. Keep copies elsewhere.
- `scripts/pocketbase.sh admin`: make or reset the dashboard admin.
- Dashboard: `<address>/_/` (users, data, logs).
- The server deletes history older than 2 days, activity and drives older than 8 days and
  alerts older than 30 days, each night at 03:17.

## Differences from Firebase
- Accounts and data do not move from Firebase. Everyone makes a new account on the server.
- No push from the server: alerts come through the app's location service, which stays running.
- If the server or Tailscale is off, phones keep tracking but cannot send or receive updates.

## Server files
- `server/pocketbase/pb_migrations/`: collections and access rules.
- `server/pocketbase/pb_hooks/`: routes `/api/gundil/circles`, `/join`, `/leave` and the clean-up job.
- `server/pocketbase/test/rules.test.mjs`: rule tests. Run against a test server:
  `PB_URL=http://127.0.0.1:8090 node --test server/pocketbase/test/rules.test.mjs`
