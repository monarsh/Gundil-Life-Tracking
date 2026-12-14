# Own server: PocketBase on your LAN

Run the Gundil backend on your own Debian/Ubuntu machine instead of Firebase. It is free and
open source, with no write limits. The server is on your home LAN. Phones reach it at home on
Wi-Fi, and away from home through your Tailscale subnet router. The server itself needs no
Tailscale.

## What you need
- A Debian/Ubuntu machine on the LAN that stays on (PC, mini PC, Raspberry Pi 4/5). amd64, arm64 or armv7.
- A fixed LAN IP for it: make a DHCP reservation in your router.
- A Tailscale subnet router on the LAN that advertises the LAN subnet (for example 192.168.1.0/24),
  with the route approved in the Tailscale admin console. Only for use away from home.
- This repository on the server: `git clone https://github.com/monarsh/Gundil-Life-Tracking`.

## Set up the server
1. Run: `scripts/pocketbase.sh install`
   - Downloads PocketBase (checks the published SHA-256), copies `server/pocketbase`.
   - Makes the service `gundil-pocketbase`, listening on port 8090 on all addresses.
   - Opens port 8090 if the ufw firewall is on (asks first).
   - Asks for a dashboard admin email and password.
2. Note the "App address" it prints, for example `http://192.168.1.10:8090`.

Options: `--listen 192.168.1.10` listens on one address only; `--port 8091` changes the port.

## Set up each phone
1. Away from home: install the Tailscale app, sign in to your tailnet, and keep it on.
   Android uses the subnet route to reach the server. At home, Wi-Fi is enough.
2. Gundil > sign-in screen > Server > Own server (PocketBase) > enter the address >
   Test connection > Save. The app restarts.
3. Create an account. Create a circle, or join one with its invite code.
4. Optional: Settings > Backup > Import a settings file exported earlier: places and Smart Life rules come back.

## Security
- Plain http: the app allows it only for LAN and Tailscale addresses (192.168.x.x, 10.x.x.x,
  172.16-31.x.x, 100.64-127.x.x, .lan, .local, .home.arpa, .ts.net). Never for internet servers.
- Away from home, Tailscale encrypts the traffic up to your subnet router. On the LAN it is
  plain http: keep your Wi-Fi protected.
- Do not forward port 8090 on your internet router.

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
- If the server, the LAN or the Tailscale route is down, phones keep tracking but cannot send
  or receive updates.

## Server files
- `server/pocketbase/pb_migrations/`: collections and access rules.
- `server/pocketbase/pb_hooks/`: routes `/api/gundil/circles`, `/join`, `/leave` and the clean-up job.
- `server/pocketbase/test/rules.test.mjs`: rule tests. Run against a test server:
  `PB_URL=http://127.0.0.1:8090 node --test server/pocketbase/test/rules.test.mjs`
