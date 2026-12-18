# LifeLine (Android, Kotlin)

Offline-first companion app for the LifeLine box. Jetpack Compose + Room + osmdroid + Play Services location.

## Open and run
1. Install Android Studio (it bundles JDK 17 and downloads Gradle 8.9 and the Android SDK).
2. File > Open > this `android` folder, let Gradle sync, then Run on a phone (a real device is best: GPS, SMS and calls do not work on most emulators).

## Screens
- **Me**: patient details, emergency contacts, nearest help, "I'm safe" / "Share location" SMS.
- **Map**: live device GPS, box location + distance, hospitals / medical / fire / NGO markers with type + radius filters, save-area-offline.
- **Emergency**: numbers, cellular-signal banner, one-tap rescue call, queued SOS SMS when there is no signal.
- **SOS button** (hold) and **shake x3** (with confirmation) on every screen.

## Replace before field use
- `data/SeedPlaces.kt` is sample data with approximate coordinates and no phone numbers.
- Emergency numbers in `ui/EmergencyScreen.kt` are India defaults; confirm for your district.

## Cloud sync (backend)
- **Me tab > Cloud sync > Sign in** with the box ID and the password your responder registered (first login asks you to choose a new one, 12 to 72 characters). The server address defaults to the Render URL used by the box firmware; for a responder laptop on the same Wi-Fi use e.g. `http://192.168.1.20:4000`.
- Synced both ways: address, floor, landmark, box location, two contacts, dependency, can-walk, backup hours, next dialysis, consent. **Name, age, blood group, allergies, conditions and medications never leave the phone** (the backend has no fields for them).
- Edits made offline are marked pending and pushed on the next sync (manual "Sync now", app start, or every 15 min with a network). If a responder changed the record since your last sync, your edits win and the app tells you.
- "My requests" shows your alerts' status (New, Assigned, Reached, Closed) from the last sync.
- The app cannot raise alerts on the server itself (`POST /api/alerts` needs the box's device token). Alerts go through the box, below.

## Bluetooth link to the box
The phone acts like a remote button: Emergency tab > "Alert through your LifeLine box". The box uploads over its own Wi-Fi, so it works with no phone signal.
1. Pair the phone with **VortexBox** in Android Bluetooth settings.
2. In `firmware/main_box_receiver/main_box_receiver.ino` set `ALLOWED_PHONE_MAC` to the phone's Bluetooth address. Send one request from the app, then copy the address from the box's Serial Monitor line `[BOX] Bluetooth client XX:XX:XX:XX:XX:XX REJECTED` and re-flash.
3. The SOS button also sends an EVACUATE request through the box when it is paired.
The box only answers with an ACK, so the app shows "confirmed", not battery or last-alert status (that would need a firmware change).

## Added in round 3
- **Power cut countdown** (Me tab): tap "Power is out" and the app counts down your *Backup power (hours)* with notifications at 60 min, 30 min and when it should be empty. It is an estimate; it does not read the box's mains sensor.
- **Reminders**: daily medication alarms, plus dialysis reminders (6 pm the day before, 7 am on the day) from *Next dialysis*. Alarms are inexact (a few minutes late in Doze) so no special permission is needed. Re-armed after reboot.
- **Missed-alert protection**: if the box does not confirm a request, a red card stays on the Emergency tab (Retry / Call 112 / Text my contacts) and a high-priority notification is posted.
- **Real help locations**: `app/src/main/assets/places.json` is a 1,847-place OpenStreetMap export for Chennai (hospitals, clinics and pharmacies, fire stations, NGOs). Regenerate or change the area with `node backend/scripts/import-osm-places.js --bbox S,W,N,E --out <file>`. If the server has its own `/api/places` list it replaces the bundled one (refreshed at most daily). Map data (c) OpenStreetMap contributors, ODbL.
- **Hazard zones**: responders publish circles (flood, fire, cyclone, blocked road...) via the backend; the app caches them, draws them on the map and warns when you or your box is inside one.
- **Walking route**: "Show route" on a place draws a route from an OSRM-compatible server (default: public FOSSGIS foot service, light use only; run your own OSRM for real use). The last route is saved and shown when offline. Turn-by-turn that works with no connection at all is **not** included; without a saved route you still get distance and direction.
- **Medical ID**: Me tab > Open Medical ID. Big blood group, allergies, conditions, medications, one-tap contact calls, a QR code of the same details (English labels for paramedics), read-aloud and share-as-text.
- **Languages**: English, Tamil, Hindi (Me tab > Language), including notifications and SMS text. The Tamil and Hindi translations were written without a native review. Have a speaker check the emergency wording before real use.

## Hazard / place API (backend)
`GET /api/places[?bbox=s,w,n,e]` and `GET /api/hazards` are public. Responders (signed-in) can add:
```
POST /api/hazards  {"kind":"FLOOD","title":"Adyar flooding","lat":13.0067,"lon":80.2573,"radius_m":800,"note":"Avoid Sardar Patel Rd"}
PATCH /api/hazards/:id  {"active":false}
POST /api/places   {"name":"Relief camp","type":"NGO","lat":13.04,"lon":80.23,"phone":"+91..."}
```
`kind` is FLOOD, FIRE, CYCLONE, ROAD_BLOCKED, POWER_OUTAGE or OTHER; `type` is HOSPITAL, MEDICAL, FIRE or NGO. There is no dashboard screen for this yet.

## Known limits
- Never compiled or run on a device yet.
- Room schema changes currently wipe local data (pre-release `fallbackToDestructiveMigration`). Add real migrations before real users.
- Cleartext HTTP is allowed so a laptop on the LAN works; use https for the internet.
