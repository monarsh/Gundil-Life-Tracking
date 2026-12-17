# Supabase backend

Gundil can keep its data on Supabase (free hosted Postgres with live updates).
You need no home server and no Tailscale: it works on any internet connection.

## Set up (one time, about 10 minutes)

1. Go to https://supabase.com and sign up.
2. Click **New project**.
   - Region: **Southeast Asia (Singapore)**, the closest region to Malaysia.
   - Database password: make a strong one and keep it. The app does not need it.
3. Open **SQL Editor > New query**.
   - Paste all of [`server/supabase/gundil.sql`](../server/supabase/gundil.sql).
   - Click **Run**. The result is "Success. No rows returned".
   - If a notice says "Daily cleanup not scheduled", open **Database > Extensions**, turn on **pg_cron**, and run the file again.
4. Open **Authentication > Sign In / Providers > Email**.
   - Turn off **Confirm email**, then save.
   - Reason: the free plan sends only a few emails each hour, so confirmation links can be late.
   - If you keep it on, each person opens the email link before the first sign-in.
5. Copy two values:
   - **Project URL**: Project Settings > Data API, for example `https://abcdefgh.supabase.co`.
   - **Publishable key**: Project Settings > API Keys, `sb_publishable_...`.
   - Never use the **secret** or **service_role** key. The app refuses it.
6. On each phone, open the app.
   1. Tap **Server** (sign-in screen or Settings).
   2. Choose **Supabase**.
   3. Paste the URL and the key.
   4. Tap **Test connection**, then **Save**. The app restarts.
7. Each person makes a new account (Firebase and PocketBase accounts do not move).
8. One person creates the circle. The others join with the invite code.

To run the SQL file again after an app update, repeat step 3. The file is safe to run again.

## Move from Firebase or PocketBase

The app moves your places, chat and alerts when you switch servers:

1. Sign in on the old server. Tap **Server**, choose the new server, then **Save**.
   - The app saves your places, chat and alerts (last 30 days) and your settings, then restarts.
2. Make your account on the new server.
3. One person creates the circle. Use the same name as before: the data goes to the circle with the same name.
4. The others join with the new invite code.
5. In the **Move to new server** question, tap **Move**.
   - It also shows in Settings: **Move data from old server**.
   - Places already there are not doubled, so each family member can tap Move.
   - Smart Life rules follow the new places.

Limits of the move:
- Accounts and circles do not move: each person makes a new account.
- Copied chat and alerts are stored as sent by you, with the original name and time.
- Alerts from the last 10 minutes do not move, so Smart Life rules do not run again.
- Location history, activity and drives do not move: they fill again within days.

## Free plan limits

| Limit | Free plan | Gundil use (family of 4, about 2 h driving each a day) |
|---|---|---|
| Realtime messages | 2 million a month | about 260,000 (13%) |
| Download (egress) | 5 GB a month | about 0.5 GB (10%) |
| Database | 500 MB | small: history kept 2 days, activity 8 days, alerts 30 days |
| Active projects | 2 | 1 |
| Inactive pause | after 1 week with no use | daily use keeps it active |
| Backups | none | export settings in the app (Settings > Backup) |

The Gundil use column is an estimate, not a measurement. Check real use each week:
Supabase dashboard > **Organization > Usage**.

### How the app saves messages and data

- Driving: location is sent at most every 10 s, or after a 30 m move. GPS still reads every 5 s.
- The trail (recent path line) is sent at most every 30 s, not with every location.
- One location update changes your row in all your circles with one request.
- Each row change counts once for every phone that has the map open (Supabase counts each delivery).
- Your own circle list listens only for joins and leaves, not for your own location updates.

## If a project is paused

Supabase pauses a free project after 1 week with no use. The app then cannot connect.
Open the Supabase dashboard and click **Restore project**. Data is kept.

## Notes

- Push notifications: the Supabase backend has none. Alerts show while the location service runs, as with PocketBase.
- Data rules: you see only your circles. See the policies in `server/supabase/gundil.sql`.
- Test locally: `npx supabase start`, run the SQL file with psql on port 54322, then run the tests with `SB_URL=http://127.0.0.1:54321 SB_KEY=<publishable key>`.
