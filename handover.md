# Handover

## Project
- Personal use only. No Google Play publish. Install by APK from GitHub releases (sideload).
- App: Gundil Life Tracking. Android family location sharing.
- Package: `com.gundil.lifetracking`. minSdk 26, targetSdk 35.
- Stack: Kotlin 2.1.21, Compose (BOM 2024.12.01), AGP 8.7.3, Gradle 8.14.3, osmdroid, Play Services Location, Firebase Auth + Firestore.
- Repo: `monarsh/Gundil-Life-Tracking` (public, renamed from `Gundil-Life360`). Branch: `main`.

## Current version
- `1.0.0-alpha.51` (versionCode 51). Tag `v1.0.0-alpha.51` (made by CI). Pre-release.
- alpha.51: "Move to new server" (user asked to sync settings and data across Firebase, PocketBase and Supabase; live 3-way sync advised against (3x writes, Firebase 20k/day, different ids); user chose Move with chat and alerts).
  - Settings were already phone-local (prefs), so they always survive a switch. Server data moved: places, chat, alerts (last 30 days, `SettingsBackup.CHAT_DAYS`). Not moved: accounts, circles, members, history, activity, drives.
  - `backup/ServerMove.kt`: `save` (before switch; `SettingsBackup.export(withChat = true, includeKeys = true)` into `filesDir/server_move.json` with `from` label), `pending` (counts), `run(context, repo, circleId)` (import then delete), `discard`.
  - `SettingsBackup` VERSION 3: circle entries may hold `messages` [{text, fromName, createdAt}] and `alerts` [{type, message, fromName, createdAt, lat, lng, placeId}]. Import target per saved circle: same id if member, else circle with the same name, else fallback (selected). Dedupe: places by id/name; messages by (createdAt, text); alerts by (createdAt, message). Alerts newer than 10 min skipped (`ALERT_MIN_AGE_MS`; SmartRule runs on alerts < 3 min old). Alert placeId remapped to new place. `selectedCircleId` from another server replaced by the fallback circle.
  - `Repository.importMessage/importAlert` (all 4 backends): written as me (rules need it), keeps createdAt and fromName. Chat: a bubble is "mine" only when fromUid is me AND fromName is my name, so moved messages of others show on the left with their name.
  - UI: `ServerDialog.switchTo` saves the move (30 s timeout) when the server really changes, someone is signed in, not Demo, and no unused move exists (the first server's data is kept). On failure: "Switch without moving" button. `MoveDialog` (after sign-in, in MainActivity): Move (needs a circle) / Later (until restart) / Discard (tap twice). Settings: "Move data from old server" button while a move waits.
  - Tests: `SettingsBackupTest.moveChatAlertsToNewServer` (Demo), `backup/ServerMoveIntegrationTest.pocketBaseToSupabase` (real PocketBase -> real Supabase: place, chat, alert with new place id, Smart Life rule remap; runs with PB_URL + SB_URL + SB_KEY; passed here and runs in CI). 147 unit tests, 0 skipped here.
  - Docs: `docs/supabase.md` "Move from Firebase or PocketBase".
  - Not tested on real phones or with Firebase (no Firebase emulator here).
- Earlier: `v1.0.0-alpha.50` (Supabase backend).
- alpha.50: Supabase backend (third choice; Firebase and PocketBase stay). User asked about Supabase free limits, then chose "Add Supabase + saving".
  - Server: `server/supabase/gundil.sql` (run once in SQL Editor; idempotent). Tables circles, members (PK circle_id+user_id; also live location), places, alerts, messages, drives, activity, history; snake_case; times bigint ms. RLS via `is_member(cid)` (security definer). members: read circle members, update own row only; rows made only by RPCs. places: circle members all ops. alerts/messages/drives/activity/history: read members, insert self + member, delete own. RPCs `create_circle(p_name)`, `join_circle(p_code)` (P0002 "No circle found for code X"), `leave_circle(p_circle)` (last out deletes circle; owner leaving passes ownership), `gundil_version()` (=1, app check). Realtime publication `supabase_realtime` for all tables but circles. pg_cron `gundil-cleanup` 03:17 -> `gundil_cleanup()` (history 2 d, activity/drives 8 d, alerts 30 d).
  - App `data/supabase/`: `SbClient` (OkHttp 4.12.0, new dependency; auth GoTrue password/signup/refresh/logout/user; REST; session in prefs `gundil_supabase`; token renewed 5 min before its hour ends; `errorText`), `SbRealtime` (one Phoenix WebSocket `/realtime/v1/websocket?apikey&vsn=1.0.0`, one channel per list, `postgres_changes` listens (event, filter) pairs; heartbeat 25 s; sends renewed access_token; Reset on join reply ok and on system ok; backoff reconnect; closes 5 s after last list), `SbMapping`, `SupabaseRepository` (liveList with ("*", circle filter) + ("DELETE", null): Supabase does not deliver filtered deletes; circles() listens only INSERT on own user_id + DELETE, so own location updates cost no messages; publishLocation = one PATCH members?user_id=eq.me for all circles; inserts for all circles in one POST array). `ServerConfig`: `Backend.SUPABASE`, `supabaseUrl`, `supabaseKey`, `normalizeKey` (publishable or anon JWT; refuses sb_secret_ and service_role), `label`. `ServerDialog`: Supabase choice with URL + key + Test connection. Sign-up with "Confirm email" on: message to open the email link.
  - Saving (all backends): `PowerMode.DRIVING` minMove 30 m (was 15) and `publishEveryMs` 10 s -> `PublishGate.minIntervalMs` (force still sends at once). `TrailGate` (LiveTrail.kt): trail sent at most every 30 s, at once on live-state change or clear; `MyLocation.trail` null = keep stored trail (Firebase merge omits it, PocketBase/Supabase omit the field, Demo keeps it). Map already joins trail end to the pin.
  - Tests: `SupabaseIntegrationTest` (two users at once: rules, live join, live location, null trail kept, places incl. live delete, alerts with/without location, activity, drives, chat, history, name change, leave/owner pass; errors) runs when SB_URL and SB_KEY are set; passed here against local `supabase start` (CLI 3.6.0, Docker). `SbMappingTest`, `ServerConfigTest.supabaseKeys`, `PublishGateTest.drivingSendsAtMostEveryTenSeconds`, `LiveTrailTest.trailGoesEveryThirtySeconds`. 145 unit tests, 0 skipped here.
  - CI: step starts local Supabase (npx supabase@3.6.0, without studio etc.), applies the SQL with psql, sets SB_URL/SB_KEY; on failure it warns and the test skips.
  - Docs `docs/supabase.md` (setup, limits table with estimates, saving, pause). README line.
  - Not tested: a real supabase.com project (cloud API key check: local stack accepts any key), real phones.
- Earlier: `v1.0.0-alpha.49` (arrivals from GPS fixes).
- alpha.49: user report: at a saved place, no "arrived" alert (device: Teyes car head unit). Arrivals came only from Android geofence ENTER (can be minutes late; a car unit sleeps seconds after parking; `setInitialTrigger(0)` gives no ENTER when already inside). Now `PlaceState.onFix(places, lat, lng, acc, speed)` returns `Changes(arrived, left)`: arrive = fix accuracy <= 100 m, inside max(radius,100 m), speed <= 8.3 m/s (`PASS_BY_MPS`, drive-past filter), last state outside; unknown state is only recorded (no alert at app start, so Smart Life arrive rules do not run). `LocationService` posts ARRIVE and LEAVE from it. `PlaceState.undo` after a failed `postAlert` (service and `GeofenceReceiver`), so the next fix tries again. `PlaceState` calls are under one lock (receiver and service). Geofence ENTER still works; the shared state stops double alerts. Tests: `PlaceStateTest` (5 new). 135 unit tests. Not checked on the head unit yet.
- Earlier: `v1.0.0-alpha.48` (map clip fix).
- alpha.48: user photo (Teyes car head unit, wide layout): NavigationRail labels cut on the right. Cause: osmdroid MapView in Compose `AndroidView` draws outside its bounds (not clipped), over the rail. Fix: `modifier.clipToBounds()` on both `AndroidView`s in `OsmMap.kt` (OsmMap, PlacePreviewMap). Test `ui/components/MapClipTest` (Robolectric NATIVE graphics, draws the window to a bitmap; `captureToImage` times out in Robolectric): fails before the fix, passes after. 130 unit tests. Not checked on the head unit yet.
- Earlier: `v1.0.0-alpha.47` (Settings button on all pages).
- alpha.47: Settings button on all pages except Settings. `MapScreen(..., onSettings)` adds a Settings FAB under the map style button (Map page has no top bar). `MainActivity` top bar shows the Settings icon on the Smart Life page too. 129 unit tests.
- Earlier: `v1.0.0-alpha.46` (map style button).
- alpha.46: `MapScreen.MapStyleButton` (internal): Layers FAB under Check in, dropdown of `MapStyle` entries (check icon on current), calls `MapStyle.set` (same pref as Settings > Map). Test `ScreensTest.mapStyleButtonSwitchesStyle`. 129 unit tests.
- Earlier: `v1.0.0-alpha.45` (map styles, weekly tile refresh).
- alpha.45: "use latest Malaysia map". Map data stays OpenStreetMap (live community data). `GundilApp`: osmdroid `expirationOverrideDuration` = 7 days (`MapStyle.TILE_MAX_AGE_MS`), `MapStyle.load`. `ui/components/MapStyles.kt`: `MapStyle` STANDARD (MAPNIK), CLEAR (`OSM_HOT` https://{a,b,c}.tile.openstreetmap.fr/hot/), SATELLITE (`ESRI_IMAGERY` World_Imagery + `ESRI_LABELS` Reference/World_Boundaries_and_Places overlay; Esri URLs are z/y/x); prefs `gundil_map`; `current` StateFlow. CARTO was tried and dropped: its tiles now say "API KEY REQUIRED" (checked by downloading a KL tile). `OsmMap.rememberMapStyle(mapView)` sets the tile source, inverts colours in dark theme except satellite, adds labels overlay (first) and `CopyrightOverlay` (last) after each overlays.clear(); used by `OsmMap` and `PlacePreviewMap`. Settings > Map: style chips, note, "Refresh map now" (`SqlTileWriter().purgeCache()`). All tile URLs checked here (HTTP 200, KL tile viewed). Test `MapStyleTest`. 128 unit tests (2 PocketBase integration tests skip without PB_URL; CI runs them).
- Earlier: `v1.0.0-alpha.44` (6-char passwords).
- alpha.44: user's first real install (Debian 13 trixie, server 192.168.70.12:8090) stopped at the admin password check (script wanted 10+). Now 6+: script `make_admin` checks >= 6; migration `1765800000_gundil_password_min6.js` sets password min 6 on `users` and `_superusers` (PocketBase default 8; app sign-up allows 6). Tested: 6-char superuser and user OK, 5-char user refused, rules tests 7/7. Fix for the user: `git pull`, `scripts/pocketbase.sh install` again (idempotent; applies the new migration).
- Earlier: `v1.0.0-alpha.43` (LAN server).
- alpha.43: user setup = server on the home LAN behind a Tailscale subnet router (router advertises the LAN). No Tailscale on the server. `scripts/pocketbase.sh`: all Tailscale code, `--no-magicdns` and `gundil.conf` removed; PocketBase listens `--listen` (default 0.0.0.0) `--port` (default 8090); `lan_ip` from `ip -4 route get 1.1.1.1` (env LAN_IP overrides); `health_host` and `status` read the address from the unit file; `open_firewall` asks to `ufw allow <port>/tcp` when ufw is active; prints a reminder to reserve a fixed LAN IP. App: `ServerConfig.isPrivateHost` (replaces isTailscaleHost) allows http for 10/8, 172.16/12, 192.168/16, 100.64/10 and .ts.net/.lan/.local/.home.arpa names; ServerDialog placeholder `http://192.168.1.10:8090`; network error text mentions Wi-Fi and Tailscale. Docs `docs/own-server.md` rewritten. Tests: `ServerConfigTest` updated; script tested here with real PocketBase + fake systemctl (install, status, rules tests 7/7, bad --listen). 125 unit tests.
- Earlier: `v1.0.0-alpha.42` (Tailscale IP mode, replaced by alpha.43).
- alpha.42: user does not want MagicDNS. `scripts/pocketbase.sh install --no-magicdns`: MODE=ip saved in `$PB_HOME/gundil.conf` (update/status read it); Tailscale set up first, PocketBase `--http=<tailscale ip -4>:8090`, unit After/Wants tailscaled.service (Restart=always covers boot before the IP exists), `tailscale serve reset`, app address `http://100.x.y.z:8090`. Default mode (serve) now stops with a hint to use `--no-magicdns` when Tailscale HTTPS fails (old http fallback needed a MagicDNS name). App code unchanged (it already allows http for 100.64.0.0/10). Tested here with fake systemctl/tailscale (IP 127.0.0.1) + real PocketBase: install, status, rules tests 7/7.
- Earlier: `v1.0.0-alpha.41` (own server).
- alpha.41: own-server backend (user chose PocketBase + Tailscale over Firebase; Firebase kept as an option until the user asks to remove it).
  - Server `server/pocketbase/` for PocketBase v0.40.6 (`PB_VERSION` in `scripts/pocketbase.sh`). Migration `pb_migrations/1765700000_gundil_init.js`: collections circles (name, inviteCode unique, owner, members[]; list/view members only; create/update superuser only; delete owner), members (id = first 15 hex of sha256("circleId:userId"); circle, user, name, lat, lng, accuracy, speedMps, battery, charging, sharing, updatedAt, moving, trail json; unique (circle,user); own row only, circle/user fixed), places (circle members), alerts/messages/drives/activity/history (circle members read; create as self; no update; delete own). Hooks `pb_hooks/gundil.pb.js` + helper `gundil.js` (require from `__hooks`): POST `/api/gundil/circles` {name}, `/api/gundil/join` {code} (404 "No circle found for code X"), `/api/gundil/leave` {circleId}; all make or remove the member row; cron `gundil-cleanup` 03:17 (history > 2 d, activity/drives > 8 d, alerts > 30 d). Tests `server/pocketbase/test/rules.test.mjs` (node --test, needs PB_URL), 7 tests.
  - App: `data/ServerConfig.kt` (`Backend` FIREBASE/POCKETBASE, url; prefs `gundil_server`; `normalizeUrl`: https, or http only for 100.64.0.0/10 or *.ts.net). `ServiceLocator` picks PocketBase when chosen and url set, else Firebase, else Demo. `Repository.backendLabel`. `data/pocketbase/`: `PbClient` (HttpURLConnection, token in prefs `gundil_pocketbase`, refresh when > 1 day old, `errorText`; PATCH set by reflection only on desktop JVM tests), `PbRealtime` (one SSE stream `/api/realtime`, subscribes whole collections, Reset on each connect, backoff 1-30 s, closes the stream on a background thread (closing on the caller thread blocked up to 5 min), keeps the stream 5 s after the last list ends), `PbMapping`, `PocketBaseRepository` (`liveList`: REST load + realtime changes; circle ids cached 60 s; `check(context, url)` = health + Gundil route present). UI `ui/screens/ServerDialog.kt` (`ServerButton` on AuthScreen and Settings; Test connection; Save restarts the app with `restartApp`). `res/xml/network_security_config.xml` allows cleartext (guarded by `normalizeUrl`). No push with PocketBase (location service shows alerts). Server address not in settings export (needed before sign-in).
  - `scripts/pocketbase.sh` install|update|status|admin|backup|uninstall, options --version --dry-run --yes --purge; env overrides PB_HOME PB_DATA PORT UNIT_FILE SYSTEMCTL TAILSCALE DOWNLOAD (used for tests with fakes). Service `gundil-pocketbase` as user `gundil`, 127.0.0.1:8090, data `/var/lib/gundil-pocketbase`, program `/opt/gundil-pocketbase`. Tailscale: install script if missing, `tailscale up`, `tailscale serve --bg --https=443` (fallback `--http=80`). Tested here with real download and fake systemctl/tailscale: install, update, status, backup, uninstall --purge.
  - CI `android.yml`: downloads PocketBase (checksum), starts it with the server files, runs `rules.test.mjs`, sets PB_URL so `PocketBaseIntegrationTest` (sign up, circle, realtime member update, places, alerts, activity, chat, join, leave) runs. Tests: `ServerConfigTest`, `PbMappingTest`, `PocketBaseIntegrationTest`. 125 unit tests.
  - Not tested on real phones or a real Tailscale tailnet.
- alpha.40: real-time tracking while moving. `PowerMode.DRIVING` now HIGH 5 s (min 2 s), publish move 15 m, heartbeat 30 s; `MOVING` now HIGH 10 s (min 5 s), 10 m, 60 s. Still and saver modes unchanged. `location/LiveTrail.kt` (pure): `moving` = "DRIVING" (speed > 6.7 m/s, or DRIVING power mode and not in a stay), "MOVING" (>= 0.8 m/s, not in a stay) or ""; `trail` = fixes >= 25 m apart, accuracy <= 50 m, last 60, cleared on stay (`ActivityTracker.isStaying`). `LocationService` sends `moving` + `trail` in `MyLocation`; a change of `moving` forces a publish (`sentMoving`). Member doc fields `moving`, `trail` (no rules change: own member doc is free-form). `Member.isLive(now)` = sharing, moving not blank, fix < 2 min (`LIVE_MAX_AGE_MS`); `isDriving` also true when moving == DRIVING. `statusLine(now)` -> "Live · Driving 72 km/h · just now"; `liveText()`. Map: markers persist per uid and slide 1.2 s to new positions (`slide`, `Slide` in relatedObject; jump over 5 km); live trail polyline in member colour; `MapController.follow` keeps zoom. MapScreen: 10 s clock `now`; follow toggle (Navigation icon) shown when a member is focused; focusing a live member turns follow on; picking a day or activity turns it off. ActivityPanel `live` line. Demo: Ayah drives with a trail. Firestore writes: driving about 12 per minute per circle (Spark free tier 20k writes/day). Tests: `LiveTrailTest`, `FormatTest.liveStatus`. 115 unit tests.
- alpha.39: fix `ScreensTest.activityPanelShowsStaysTripsAndSpeeding`: sample data now anchored at 23:59 today (it failed at 00:00 UTC when entries fell on the day before). alpha.38 has no tag or release (CI failed on that test). App code same as alpha.38.
- alpha.38 (no release):
- alpha.38: member activity log. `location/ActivityTracker.kt` (pure, fed in fix order by `LocationService.onFix`): STAY = within 100 m of an anchor fix for 5 min (rough fixes > 100 m accuracy only extend `lastNear`); trip between stays, dropped if it never goes 200 m from its start; DRIVE if top speed >= 25 km/h else WALK; speeding >= 110 km/h, merged within 60 s, max 50; path thinned to points >= 50 m apart, max 300. Place name from `GeofenceSync.places()` (inside radius). Model `data.Activity` (kind string STAY/WALK/DRIVE, flat `path` [lat,lng,...], flat `speeding` [lat,lng,kmh,time,...]). Firestore `circles/{cid}/activity/{id}`; `Repository.activities(cid)` (last 7 days by endAt, limit 500) and `recordActivity` (written to all my circles). Rules: members read; create own uid only, path <= 600, speeding <= 200 numbers; delete own. Rules NOT auto-deployed (no secrets): user runs `scripts/firebase.sh deploy`; until then activity writes fail (shown as Location status error). UI: tap a member on map -> `ui/screens/ActivityPanel.kt` replaces the member list (day chips, summary, list; tap entry = select + `MapController.fit`); `OsmMap(activities, selectedActivity, onActivityClick)` draws walk green, drive blue, stay pins "P", speeding red "!". Ongoing stay/trip shows only when it ends; tracker state is in memory (lost if the service restarts). Format helpers `clock`, `duration`, `Activity.title`, `dayKey`, `dayLabel`. Demo data `demoActivities` (Ayah). Tests: `ActivityTrackerTest`, `FormatTest` (3 new), `ScreensTest.activityPanelShowsStaysTripsAndSpeeding`, rules test `activity`. 111 unit tests, 15 rules tests.
- Earlier: `v1.0.0-alpha.37` (places in export).
- alpha.37: backup format version 2 adds `places`: [{circleId, circleName, places:[{id, name, lat, lng, radiusM}]}] (`SettingsBackup.exportPlaces`, suspend `export(context, repo, includeKeys)`). Suspend `import(context, repo, json, fallbackCircleId)`: target = same circle if still a member, else selected circle; skip if same id or same name (case-insensitive) exists; else `repo.addPlace` (now returns the new id; Firebase writes only name/lat/lng/radiusM); then settings + Smart Life; rules remapped old place id -> (circle, new id). Version 1 files still import. Test: `SettingsBackupTest.placesExportAndRestore`.
- Earlier: `v1.0.0-alpha.36` (seconds in times).
- alpha.36: run log time "d MMM HH:mm:ss" (`SmartHome.run`; old log lines keep their old format). Alerts list: `dateTime(ms)` ("d MMM yyyy, HH:mm:ss", `ui/components/Format.kt`) + `timeAgo`. Test: `FormatTest.dateTimeHasSeconds`.
- Earlier: `v1.0.0-alpha.35` (arrive jitter filter).
- alpha.35: user report: members "arrived" many times while not moving (geofence jitter; worse with alpha.32 LOW_POWER fixes). `location/PlaceState.kt` (prefs `gundil_place_state`, inside/outside per place id on this phone): ENTER posts only if not already inside; EXIT posts only if `clearlyOutside` (fix accuracy <= 100 m and distance > max(radius,100) + max(50 m, accuracy)), using `event.triggeringLocation` else a fresh HIGH_ACCURACY fix (8 s); `onFix` in LocationService (fresh fixes < 2 min old) posts LEAVE for missed departures. `GeofenceSync` keeps places in memory + prefs `gundil_geofences` (for a cold process). `LocationService.steady()`: in still modes a rough fix that agrees with the best recent fix is published as the best fix. Known limit: if a phone is off while leaving and comes back inside, its "arrived" is suppressed (state still inside). Tests: `PlaceStateTest`.
- Earlier: `v1.0.0-alpha.34` (CI mirror).
- alpha.34: CI test step uses `-ProbolectricRepo=https://maven-central.storage-download.googleapis.com/maven2/`, and on failure runs the tests once more on Maven Central. Reason: Robolectric `MavenArtifactFetcher` IOException (rate limit) failed alpha.19 and alpha.33 CI. App code unchanged. If CI still fails on downloads: `gh api -X POST repos/monarsh/Gundil-Life-Tracking/actions/runs/<id>/rerun-failed-jobs`.
- Earlier: `v1.0.0-alpha.33` (Smart Life thread and retry fixes; CI needed a re-run).
- alpha.33: user screenshot of Recent runs: ✓ at 05:00, 07:26, 12:59 (rule works); ✗ "null" at 16:02/16:03/16:22 (Test now) and ✗ "Unable to resolve host openapi-sg.iotbing.com" at 09:43/14:44. User says Tuya itself is fine. Causes: `SmartHome.run` ran blocking HTTP on the caller's thread; Test now calls it from the UI scope -> NetworkOnMainThreadException (null message). DNS: no retry. Fixes: `run` wraps body in `withContext(Dispatchers.IO)`; `TuyaClient.call` retries IOException 4 tries (waits 2 s, 5 s, 12 s; `sleep` injectable), token fetch uses `callOnce` (no nested retry); header `Connection: close`; `SmartHome.errorText` (UnknownHost/timeout text, else message or class name). Tests: `TuyaRetryTest`.
- Earlier: `v1.0.0-alpha.32` (motion sensor power management).
- alpha.32: power management (user: "not battery saver, reduce battery in power management"; saver setting kept). `location/MotionSensor.kt`: Activity Recognition transitions (STILL, WALKING/RUNNING/BICYCLE -> ON_FOOT, IN_VEHICLE), `MotionReceiver` sets `MotionSensor.motion` StateFlow (in-process; service collects it). Permission ACTIVITY_RECOGNITION (API 29+, asked with location in MainActivity; button in Location status). `PowerMode.RESTING` (Accuracy.LOW = PRIORITY_LOW_POWER, 15 min, batched) when sensor says STILL, unless a fix left the spot < 2 min ago (`PowerPolicy.TRUST_LOCATION_MS`). Sensor IN_VEHICLE -> DRIVING at once; ON_FOOT -> MOVING. Charging -> MOVING. On wake from STILL: one balanced `getCurrentLocation`. `PowerMode.accuracy` enum replaces `highAccuracy`. History write needs >= 50 m move (FirebaseRepository). Geofences (place alerts, Smart Life) are OS-level and keep working in RESTING. Tests: PowerPolicyTest (+5).
- Earlier: `v1.0.0-alpha.31` (place preview map).
- alpha.31: `PlacePreviewMap(lat, lng, radiusM)` in `ui/components/OsmMap.kt` (own MapView, touch off, circle + pin, `zoomToBoundingBox` x1.3, waits for first layout). Shown in `PlaceDialog` above Position; centre from `previewPoint(spot, ...)`. User decided: radius minimum stays 100 m (no 10 m).
- Earlier: `v1.0.0-alpha.30` (export file name).
- alpha.30: export file name `gundil-lifetracking-settings-YYYYMMDD.json` (user request). File format unchanged (`format` stays "gundil-settings").
- Earlier: `v1.0.0-alpha.29` (no switch text box).
- alpha.29: user asked again to remove the switch text box. The last one was the "Switch code" fallback (shown when `switches()` failed or was empty). Now: error text + Retry (`switchRetry` re-runs the load). Save for a SWITCH rule needs a loaded switch, or the same device as the saved rule. Picker shows names only (no code). No text fields remain in the rule dialog.
- Earlier: `v1.0.0-alpha.28` (switch names only from Smart Life).
- alpha.28: user confirmed switch names from Tuya are now correct (alpha.26 fix works). User asked to remove the editable switch name: field removed; name always from `TuyaClient.ruleSwitchName(switches, code)`. "Refresh devices" re-reads switches for each SWITCH rule device and updates `switchName` and `targetName` in rules.
- Earlier: `v1.0.0-alpha.27` (settings export/import).
- alpha.27: settings backup. `backup/SettingsBackup.kt`: `export(context, includeKeys)` -> JSON {format "gundil-settings", version 1, appVersion, exportedAt, settings{emergencyNumber, sharingEnabled, includePreReleases, batterySaver, selectedCircleId}, smartLife{config{region, homeId, [accessId, secret]}, devices, scenes, rules}}. `import` checks format/version and applies; no keys in file keeps existing keys. Not in file: last update check, skipped version, run log, last run times, Firebase data. UI: Settings > Backup (SAF CreateDocument/OpenDocument), checkbox "Include Smart Life keys" (default on). `MainViewModel.exportSettings/importSettings`, `settingsVersion` re-keys BatterySaverSection. Tests: `SettingsBackupTest`.
- Earlier: `v1.0.0-alpha.26` (editable rules, switch names).
- alpha.26: (1) Rules editable: `RuleDialog(rule: SmartRule?)` for add and edit; keeps id and enabled; Save off if the rule's circle is not the selected circle. (2) Switch-name bug: `multiple-names` result is a JSON array of {identifier, name}; alpha.23 read it as an object, so names were lost. `TuyaClient.customNames(shadow, multi)` now reads that array and `GET /v2.0/cloud/thing/{id}/shadow/properties` (`properties[].custom_name`, wins). `TuyaSwitch.custom`. (3) Free "Switch name" field in the rule dialog (user name wins once typed). Tests: `CustomNamesTest`. Confirmed by user on a real device in alpha.28 session.
- Earlier: `v1.0.0-alpha.25` (radius number input).
- alpha.25: `PlaceDialog` radius = slider (100–1000 m, 10 m steps) + number field (100–5000 m), kept in sync; constants MIN_RADIUS/SLIDER_MAX/MAX_RADIUS in `PlacesScreen.kt`. Test: `ScreensTest.placeRadiusFromNumberInput`.
- Earlier: `v1.0.0-alpha.24` (editable places).
- alpha.24: editable places. `Repository.updatePlace` (Firebase: merge name/lat/lng/radiusM on `circles/{cid}/places/{id}`; rules already allow member writes). `MainViewModel.updatePlace` also renames `placeName` in Smart Life rules with that place id. `PlacesScreen`: shared `PlaceDialog` for add/edit, position Keep / My location / Map centre; delete confirm. `GeofenceSync` key now includes the name (geofence id holds it). Test: `DemoRepositoryTest.placeUpdateKeepsId`.
- Earlier: `v1.0.0-alpha.23` (Tuya switch names).
- alpha.23: Tuya switch names. `TuyaClient.switches(deviceId)` -> `TuyaSwitch(code, name)`: Boolean functions from `/v1.0/devices/{id}/functions`; name = custom channel name from `GET /v1.0/devices/{id}/multiple-names` (best effort; endpoint not confirmed with a real account) > function `name` > code made readable (`TuyaClient.switchName`). `SmartAction.switchName` stored; empty for one-switch devices. Rule dialog: Switch picker by name; manual code field only if the list fails. Tests: `SwitchNameTest`.
- Earlier: `v1.0.0-alpha.22` (power modes, battery saver).
- alpha.22: power management. `location/PowerPolicy.kt`: `PowerMode` {DRIVING high accuracy 10 s, MOVING balanced 30 s, STILL 3 min, SAVER_MOVING 2 min, SAVER_STILL 10 min}, each with PublishGate min move and heartbeat (still 10 min, saver still 20 min). `MotionState`: still after 5 min within max(60 m, accuracy); driving = speed > 6.7 m/s in last 3 min. `PowerPolicy.saverOn`: charging = off; setting ON/OFF; AUTO = system power save or battery <= 20%. `LocationService.applyPowerMode` re-requests updates only on mode change; listens to power-save and charger broadcasts; saver uses setMaxUpdateDelayMillis batching. Setting `Settings.batterySaver` (Settings > Battery saver); `LocationService.powerSettingChanged`. Members listener only for circles with an enabled ALL_AWAY rule (`SmartHome.allAwayCircles`, updated by `SmartHomeStore.rules` setter). Tests: `PowerPolicyTest`.
- Earlier: `v1.0.0-alpha.21` (logo and icon).
- alpha.21: new logo and icon. Sources `docs/brand/icon.svg`, `docs/brand/logo.svg` (PNG exports next to them). Android: `drawable/ic_launcher_background.xml` (gradient #00C9A7 -> #3D5AFE), `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml` (themed icon), `app_logo.xml` (full rounded icon, used on AuthScreen), `ic_notification.xml`. Change the SVG and the XML together. AuthScreen now scrolls (verticalScroll); ScreensTest uses performScrollTo and waits for the exact demo user.
- Earlier: `v1.0.0-alpha.20` (Smart Life All away).
- alpha.20: Smart Life trigger ALL_AWAY ("All away").
- Earlier: `v1.0.0-alpha.19` (Smart Life automation).
- alpha.19: Smart Life (Tuya) automation. See section "Smart Life (alpha.19)".
- Earlier: `v1.0.0-alpha.18` (emergency number empty).
- Earlier: `v1.0.0-alpha.17` (self update).
- Emergency number: empty by default (user request: no 999). Empty: SOS dialog hides "SOS + call" and points to Settings. A value the user saved earlier stays.
- Earlier: `v1.0.0-alpha.16` (members-after-join and indoor location fixes).
- Earlier: `v1.0.0-alpha.15` (first Live mode APK).
- Earlier: `v1.0.0-alpha.14` (script retry, separate deploys).
- Earlier: `v1.0.0-alpha.13` (on-device notification fallback).
- Earlier: `v1.0.0-alpha.12` (script: add Firebase to existing GCP project).
- Earlier: `v1.0.0-alpha.11` (script tool checks, headless login).
- Earlier: `v1.0.0-alpha.10` (backend script).
- Earlier: `v1.0.0-alpha.9` (chat, check-in, driving report, dark map).
- Earlier: `v1.0.0-alpha.8` (app tests in CI).
- Earlier: `v1.0.0-alpha.7` (tighter Firestore rules).
- Earlier: `v1.0.0-alpha.6` (Android Auto, tablet, fixed key).
- Earlier: `v1.0.0-alpha.5` (repo key config, but key file was not committed: random key).
- Earlier: `v1.0.0-alpha.4` (signing support, random key in CI).
- Earlier: `v1.0.0-alpha.3` (push notifications).
- Earlier: `v1.0.0-alpha.2` (rename + Firebase setup).
- Earlier: `v1.0.0-alpha.1` (old name Gundil Life360, package `com.gundil.life360`).

## Signing
- One fixed key signs every APK, so updates install over older versions.
- Key: `signing/repo-signing.jks`, committed on purpose (user chose no GitHub secrets). Alias `gundil`, passwords `gundil-public`.
- The repo is public, so anyone can copy the key. User accepted this risk for personal sideload use.
- Gradle uses the repo key by default. Env vars `SIGNING_STORE_FILE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD` override it.
- CI step "Show signing certificate" prints the SHA-256. Expected: `69:EE:D2:F1:3F:62:A9:0A:CE:75:A9:9E:DC:A3:F1:0D:D9:75:D3:8C:DF:B1:70:F4:29:B0:C3:09:7B:A4:06:76`.
- First fixed-key APK: `v1.0.0-alpha.6`. Older APKs (alpha.1–5) need one uninstall.
- `.gitignore` has `*.jks` plus exception `!signing/repo-signing.jks`. Keep the exception.
- Do not change the key. A new key needs one uninstall on each phone. `scripts/make-signing-key.sh` makes a private key if ever needed.

## Devices (user requirement: phone, tablet, car)
- Phone: bottom NavigationBar.
- Tablet / landscape (`screenWidthDp >= 600`): NavigationRail; MapScreen `wide` puts member panel left. `uses-feature` GPS, telephony, touchscreen are optional. SOS dial is wrapped in runCatching (no dialer on Wi-Fi tablets).
- Car: Android Auto via `androidx.car.app` 1.4.0, category POI. Code in `car/`: `GundilCarAppService` (allows all hosts: personal sideload), `MembersCarScreen` (PlaceListMapTemplate, members by distance, tap = navigate intent, refresh max every 10 s), `PlacesCarScreen`, `SosCarScreen`. User must enable Android Auto developer "Unknown sources".
- Not supported: Android Automotive OS (needs separate automotive build). Not tested on real car/DHU or tablet; no emulator in cloud session.

## Release rules (from user)
- Use semantic versioning.
- Publish every fix or change as a pre-release version with a tag (`vX.Y.Z-alpha.N`).
- Release production only when the user asks. Production concludes earlier pre-releases.
- Write production notes in `releases.md`.
- Update this file after every change. Commit and push to `main`.
- Runner: repo is public, so CI uses GitHub-hosted `ubuntu-latest`.

## How to release
1. Set `versionName` and `versionCode` in `app/build.gradle.kts`.
2. Update `releases.md` and this file.
3. Commit and push `main`.
4. CI (`.github/workflows/android.yml`) reads `versionName`, creates tag `v<versionName>` and the GitHub release with the APK. Versions with `-` become pre-releases. Bump the version for every change, or CI skips the release.
- Note: this cloud session cannot push tags. CI creates them.

## Code map
- `data/Repository.kt`: backend interface.
- `data/FirebaseRepository.kt`: live backend. Firestore layout in its header comment.
- `data/DemoRepository.kt`: offline backend with simulated members.
- `data/ServiceLocator.kt`: picks Firebase if `google-services.json` was present at build, else Demo.
- `location/LocationService.kt`: foreground service. Publishes location, syncs geofences, notifies alerts.
- `location/GeofenceSync.kt`, `GeofenceReceiver.kt`: place arrive/leave alerts.
- `location/BootReceiver.kt`: restarts sharing after reboot.
- `ui/MainViewModel.kt`: app state, `sendMessage`, `checkIn`. `ui/screens/*`: Auth, Map, Places, Chat, Alerts, Circle, Settings.
- Navigation tabs: Map, Places, Chat, Alerts, Circle. Settings opens from the gear icon in the top bar (not on Map tab).
- `location/DriveTracker.kt`: drive detection (start >= 6.7 m/s, end after 3 min < 2 m/s, min 0.5 km). Fed by LocationService; writes `circles/{cid}/drives`.
- Chat: `circles/{cid}/messages` (max 2000 chars). Push via function `onMessageCreated`, channel `chat`.
- Check-in: map button posts alert type `CHECK_IN`.
- Driving report: Circle screen, `List<Drive>.summaries()`.
- Dark map: `OsmMap` inverts tile colours when system dark theme is on.
- `firebase/firestore.rules`: security rules. Circles readable by members only. Join needs `invites/{code}` (get by code, no list); client writes `joinCode` with the `memberIds` update. History at `circles/{cid}/members/{uid}/history` (members only).
- `firebase/rules-test/`: 15 rules tests on the Firestore emulator: `npx firebase-tools emulators:exec --only firestore --project demo-gundil "npm --prefix firebase/rules-test test"`. CI runs them in `firebase-deploy.yml`.
- `firebase.json` points Firebase CLI to rules, indexes and functions.
- `scripts/firebase.sh`: Firebase backend manager, run on user's computer. Commands `install`, `deploy`, `reset`, `uninstall`, `status`. Options `--project`, `--dry-run`, `--yes`. `reset`/`uninstall` need the typed project ID. Region saved in `.gundil-firebase` (gitignored). `uninstall` deploys `firebase/firestore.deny.rules`. Env `FB` overrides the Firebase CLI command (used for tests with a fake CLI). Checks: project ID format, node/npm/npx (Node 20+), java for rules tests. Uses `login --no-localhost` over SSH or without a desktop.
- User machine: Debian 13 (trixie), over SSH likely. First run failed: no Node.js and project ID `1010` (invalid). Fixed in alpha.11.
- Second run: login OK; `projects:create gundil-life-1` made the Google Cloud project but failed to add Firebase. alpha.12: on create failure the script runs `projects:addfirebase`, else prints console steps (accept Firebase terms, "Add Firebase to Google Cloud project").
- Third run: Firebase added to `gundil-life-1`; Android app registered (App ID `1:125406796437:android:a6ff890339c011ea9e999c`); `app/google-services.json` downloaded on the user's Debian machine. Database create failed: Firestore API just enabled (403, propagation). alpha.14: retry database create; deploy rules and functions separately (functions failure on Spark is a warning); `app/google-services.json` no longer gitignored. User committed it (`efa5318`). From alpha.15 every APK starts in Live mode (Firebase project `gundil-life-1`). Demo mode now only appears in builds without that file.
- Confirmed by user: Firestore database created (asia-southeast1), rules deployed, Email/Password on. Functions not deployed (Spark plan).
- User test of alpha.15 found 2 bugs (fixed in alpha.16):
  1. Members list empty after create/join until app restart. Cause: listener started from local cache before server saw membership; PERMISSION_DENIED closes a Firestore listener for good. Fix: `FirebaseRepository.liveQuery` re-listens with backoff (1 s..30 s).
  2. "Waiting for location" indoors. Cause: `setMinUpdateDistanceMeters(15f)`; a phone at home never moved 15 m, and its first fix was sent before it had a circle. Fix: no min distance; `PublishGate` sends on 10 m move or every 2 min; immediate fix on start (`lastLocation` + `getCurrentLocation`); force send when circle list changes.
- Settings > Location status: permission, background, location on, notifications, battery optimisation, service running, last fix, last sent, last error; "Send my location now" (`LocationService.refresh`) and "Battery settings".
- Firebase project: `gundil-life-1`, region `asia-southeast1`, plan Spark (free) unless the user upgrades.
- User asked about cost. Spark (free) plan: no Cloud Functions, so no push. alpha.13 adds on-device fallback notifications.
- `scripts/firebase-setup.sh`: old name, forwards to `firebase.sh install`.
- `docs/firebase-setup.md`: Firebase guide and GitHub secrets list.
- `.github/workflows/firebase-deploy.yml`: tests functions; deploys rules + functions when `firebase/**`, `functions/**` or `firebase.json` change. Needs secrets `FIREBASE_SERVICE_ACCOUNT`, `FIREBASE_PROJECT_ID`. Deploy skips if missing. Optional repo variable `FUNCTION_REGION`.
- `functions/index.js`: Cloud Function `onAlertCreated`. Sends FCM data messages to circle members except sender. Removes dead tokens.
- `functions/message.js` + `functions/test/`: payload helpers and unit tests (`npm test`).
- `location/PushService.kt`: receives FCM data messages, shows notifications (SOS on high-priority channel).
- `data/PushTokens.kt`: saves token to `users/{uid}.fcmTokens` on sign-in and start; removes on sign-out.

## Build locally
- Needs Android SDK 35 and `local.properties` with `sdk.dir`.
- `./gradlew assembleDebug`. If Maven Central returns 429, add `--max-workers=1` and retry.

## Firebase status
- Setup files are ready. User has not created the Firebase project yet.
- No Google account is signed in to the cloud session. The user must run `scripts/firebase-setup.sh` or use the console.
- App shows friendly errors for: Email/Password off, rules not deployed, no Firestore database.

## Self update (alpha.17)
- `update/UpdateChecker.kt`: GitHub API `repos/monarsh/Gundil-Life-Tracking/releases?per_page=50` (public, no token). Picks highest SemVer above installed version (`update/Versions.kt`); GitHub list order is not version order. Skips drafts and releases without `.apk`. Option "Include pre-releases" (default on).
- `update/UpdateInstaller.kt`: downloads APK to `cacheDir/updates`, checks SHA-256 against asset `digest`, opens system installer via FileProvider `${applicationId}.updates` (`res/xml/update_paths.xml`). Needs `REQUEST_INSTALL_PACKAGES`; user allows "Install unknown apps" once.
- Auto check in `MainActivity.onResume`, max every 6 h; manual check in Settings > App updates. "Skip this version" stored in Settings.
- Android always shows its install confirm screen for sideloaded apps; silent update is not possible. Same signing key (repo key) is required, so this works from alpha.6+ installs.
- Release must keep the APK as a release asset (CI does this).

## Smart Life (alpha.19)
- User request: when a set circle member arrives at a set place, open the autogate or other Smart Life switches.
- `smarthome/TuyaClient.kt`: Tuya Cloud OpenAPI over HttpURLConnection. Token `GET /v1.0/token?grant_type=1`; device `GET /v1.0/devices/{id}` (owner_id = home id); `GET /v1.0/homes/{home}/devices`; scenes `GET /v1.1/homes/{home}/scenes`; run `POST /v1.0/homes/{home}/scenes/{id}/trigger`; command `POST /v1.0/devices/{id}/commands`; switch codes `GET /v1.0/devices/{id}/functions`. Data centers in `TuyaRegion` (Singapore default).
- `smarthome/TuyaSign.kt`: HMAC-SHA256 signing (new style with nonce and string-to-sign). Tested against Python vectors.
- `smarthome/SmartRule.kt`: rule = circle + place + members (empty = anyone) + ARRIVE/LEAVE + action (SCENE or SWITCH code on/off) + ask flag. `RuleMatcher`: same place by `Alert.placeId` (new field, set by GeofenceReceiver), or by message text for older app versions; max alert age 3 min; cooldown 5 min.
- `smarthome/SmartHomeStore.kt`: SharedPreferences `gundil_smarthome`: keys, home cache, rules, last run, log (20). Local only.
- `smarthome/SmartHome.kt`: `LocationService.watchCircles` calls `onAlerts` for each circle feed (own alerts too). Runs action on IO, posts result notification and log. Ask mode: notification with Run button -> `SmartActionReceiver`.
- UI: Settings > "Smart Life automation" -> route `smarthome` (`ui/screens/SmartHomeScreen.kt`): connect form, rules list (enable, Test now, Delete), Add rule dialog, recent runs.
- alpha.20: `RuleTrigger` enum {ARRIVE, LEAVE, ALL_AWAY} replaces AlertType in rules (stored names unchanged). ALL_AWAY: `SmartHome.onMembers` runs on each members update (LocationService feed now includes members). `Presence.state`: HOME within radius, AWAY beyond radius + max(50 m, accuracy), EDGE between; no location, paused or older than 30 min = AWAY. `Presence.allAway`: false if anyone HOME, null if anyone EDGE, else true. `EdgeTracker` fires on false->true only; first value after start sets state only. Cooldown 5 min applies. Tests: `PresenceTest`.
- User guide: `docs/smart-life.md`. Not tested with a real Tuya account (no keys in this session). Endpoints openapi-sg.iotbing.com and openapi.tuyaeu.com answer (checked with curl).

## Tests
- App: `./gradlew testDebugUnitTest` (102 tests incl. PlaceStateTest, TuyaRetryTest, SettingsBackupTest, CustomNamesTest, SwitchNameTest, PowerPolicyTest, PresenceTest, TuyaSign, RuleMatcher, SmartHomeStore, incl. SettingsTest, SemVer, UpdateChecker, incl. PublishGate, SeenIds, incl. DriveTracker, drive summaries, chat). JVM unit tests for data, format, distance; Robolectric + Compose tests for Auth, Circle, Settings screens (Demo mode). CI runs them before the APK build.
- Cloud session: Maven Central often returns 429. Use the Google mirror: `-I <init script adding https://maven-central.storage-download.googleapis.com/maven2/ first> -ProbolectricRepo=https://maven-central.storage-download.googleapis.com/maven2/`.
- Functions: `cd functions && npm test` (5). Rules: see firebase/rules-test (14).
- Not covered: MapScreen (osmdroid), car screens, LocationService, Firebase repository (needs emulator for Auth + Firestore).

## Known limits / next steps
- Push needs Blaze plan and a deployed function. Not tested end-to-end: no Firebase project exists yet.
- Notifications: LocationService listens to alerts and chat of all circles and shows them on the device (works on free Spark plan while sharing runs). On Blaze, FCM push also arrives; `Notifications.showOnce` + `SeenIds` (per process, 500 ids) show each id once. Closed app or stopped sharing on Spark: no notification.
- CI ships the debug build type, signed with the fixed key. Release build type (minify on) is not tested.
