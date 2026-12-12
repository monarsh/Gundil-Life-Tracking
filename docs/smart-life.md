# Smart Life automation

Open an autogate or turn on switches when a circle member arrives at (or leaves) a place.

## How it works
- A member's phone enters a place geofence and posts an ARRIVE alert to the circle.
- The phone with Smart Life set up sees the alert (its location sharing must be on).
- It matches your rules and calls the Tuya Cloud API: run a Tap-to-Run scene, or send one switch command.
- Keys and rules stay on that phone. They are not stored in Firebase or GitHub.

## Set up (once)
1. Sign in at https://iot.tuya.com with a new Tuya developer account (free).
2. Cloud > Development > Create Cloud Project. Industry: Smart Home. Development method: Smart Home.
3. Data center: the one of your Smart Life account. Not sure: select several.
4. Keep the default API services (IoT Core, Authorization, Smart Home Scene Linkage).
5. Project > Devices > Link App Account > Add App Account. Scan the QR code with Smart Life (Me > scan icon).
6. Project > Overview: copy Access ID and Access Secret.
7. Smart Life app: open any device > pencil icon > Device Information. Copy Virtual ID.
8. Gundil app: Settings > Smart Life automation. Pick the data center, enter the 3 values, tap Connect.

## Autogate
1. Smart Life app: Scene > + > Tap-to-Run. Action: open the gate. Name it "Open gate".
2. Gundil app: Refresh devices, then Add rule: Arrives > Home > members > Run scene "Open gate".
3. Tap Test now to check.

## All away (close gate, turn off switches)
1. Smart Life app: make a Tap-to-Run scene, for example "Close gate" or "All lights off".
2. Gundil app: Add rule > All away > Home > tick 1, 2 or 3 members (none ticked = every member).
3. Then: Run scene "Close gate", or Switch > Turn off.
- The rule runs once, when the last chosen member leaves. It uses member locations, not one geofence alert.
- A member is home inside the place radius, away beyond radius + 50 m (or + GPS accuracy). Between the two, the rule waits.
- A phone with no location for 30 minutes, or with sharing paused, counts as away.
- After the app starts, the first check only learns the state. It does not run the action.

## Switch names
- Devices and switches show the names from the Smart Life app.
- Multi-gang switch: name each switch in Smart Life (device > pencil icon > switch names), then add the rule.
- No name in Smart Life: the app shows Tuya's name, or "Switch 1", "Switch 2".
- Names cannot be typed in Gundil. Rename in Smart Life, then tap Refresh devices: rules get the new names.

## Safety
- One run per rule every 5 minutes. Alerts older than 3 minutes are ignored.
- "Ask first" shows a notification with a Run button instead of running at once.
- Set up rules on one phone only. Two phones send two commands; a toggle-type gate then closes again.
- Geofence entry can take 1–3 minutes on Android. Use a place radius of 150–300 m so the gate opens before you reach it.

## Limits
- The Tuya IoT Core trial lasts about 1 month. Extend it free on the Tuya IoT Platform (Cloud > Cloud Services > IoT Core > extend trial), or rules stop with a Tuya error.
- The phone that runs rules must have location sharing on and internet.
