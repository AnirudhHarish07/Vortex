# Vortex LifeLine Backend API

LifeLine accepts emergency-assistance messages from Wi-Fi devices and a USB LoRa receiver, ranks requests for responders, allocates resources, and exchanges records between a responder laptop and a cloud backend. The same Node.js 22 / Express service uses SQLite on the laptop and PostgreSQL on Supabase. The backend serves its responder dashboard at `/`.

## Run locally

In Windows Command Prompt, switch to the backend directory before running npm:

```cmd
cd backend
if not exist .env copy .env.example .env
node -v
npm install
npm start
```

Run `npm install` on a fresh checkout or after dependencies change. If Windows uses a different Node version, run the install and start commands under Node 22:

```cmd
npx --yes --package=node@22 -c "npm install"
npx --yes --package=node@22 -c "npm start"
```

Before first startup, configure your own credentials in `.env`. The server creates the bootstrap super admin when that username is absent. Changing the bootstrap password variable does not update an existing account. Use `npm run dev` to restart the server automatically when source changes.

- Dashboard: [http://localhost:4000](http://localhost:4000)
- Health check: [http://localhost:4000/health](http://localhost:4000/health)
- API base: `http://localhost:4000/api`

### Configuration

| Variable | Purpose and default |
| --- | --- |
| `PORT` | HTTP port, default `4000`. |
| `DATABASE_URL` | SQLite defaults to `sqlite://./lifeline.db`, relative to the working directory. Use a PostgreSQL connection string for Supabase. |
| `JWT_SECRET` | Persistent signing secret. Required in production. A development process without one generates a new secret at startup, invalidating earlier bearer tokens. |
| `DEVICE_TOKENS` | JSON object mapping each box ID to its dedicated token. Required in production. |
| `BOOTSTRAP_SUPERADMIN_USERNAME`, `BOOTSTRAP_SUPERADMIN_PASSWORD` | Initial dashboard super-admin credentials. |
| `DEFAULT_TRAVEL_MINUTES` | Non-negative travel estimate used in ranking. Defaults to `30`. |
| `ALLOWED_ORIGINS` | Comma-separated CORS origins for a separate browser frontend. Defaults to `http://localhost:3000,http://localhost:4000`. |
| `SERIAL_PATH`, `SERIAL_BAUD` | USB receiver port and baud rate. Defaults to `COM5` and `115200`. |
| `BRIDGE_TARGET` | Receiver API URL. Defaults to `http://127.0.0.1:4000/api/receiver/packet`. |
| `BRIDGE_ADMIN_TOKEN` | A responder, admin, or super-admin login bearer token for the serial bridge. |
| `SYNC_TOKEN` | Dedicated shared token for both backends and the sync worker. |
| `CLOUD_API_URL`, `LOCAL_API_URL` | Sync peer origins, without `/api`. The local origin defaults to `http://127.0.0.1:4000`. |
| `SYNC_CURSOR_FILE` | Worker cursor file. Defaults to `./.sync-cursor`. |

Use the configuration keys in [.env.example](.env.example). Keep real credentials in `.env` or the deployment environment and use synthetic household records for demos.

## API conventions

Use `Content-Type: application/json` for JSON request bodies. Requests are limited to 32 KB. Use ISO 8601 timestamps with an explicit timezone. Authenticated dashboards send `Authorization: Bearer <access_token>`. Device ingest uses the per-box `x-device-token` header. Sync uses `x-sync-token` or a responder bearer token.

Most errors use `{"error":"message"}`. Common statuses are `400` for invalid input, `401` for invalid authentication, `403` for insufficient access, `404` for missing records, and `409` for a state conflict. Login may return `423` for a temporary account lock or `429` for rate limiting.

## Endpoint reference

| Method and route | Access | Successful response |
| --- | --- | --- |
| `GET /` | Public | `200` dashboard HTML. Assets are served under `/static`. |
| `GET /health` | Public | `200` with `status`, `service`, `database`, and `timestamp`. |
| `POST /api/login` | Public | `200` with bearer token and account details. |
| `POST /api/alerts` | Device token matching the box | `200` with saved alert ID and duplicate flag. |
| `GET /api/alerts` | Signed in | `200` ranked alert array, including history. Families see only their own box. |
| `PATCH /api/alerts/:id/status` | Responder or above | `200` with `id`, `status`, and `priority_override`. |
| `GET /api/status` | Signed in | `200` with `last_synced` and active ranked `alerts`. Family alert scope applies. |
| `GET /api/households` | Signed in | `200` household array. Families see only their own household. |
| `GET /api/households/:boxId` | Signed in, own box for families | `200` household object. |
| `POST /api/households` | Responder or above | `201` when created or `200` when updated. |
| `PATCH /api/households/:boxId` | Signed in, own box for families | `200` updated household. |
| `GET /api/resources` | Responder or above | `200` resource array. |
| `POST /api/resources` | Responder or above | `201` resource with `id`, `type`, `location`, and `available`. |
| `POST /api/assignments` | Responder or above | `201` assignment, or `200` on an eligible retry of the same assignment. |
| `POST /api/admin/users` | Super admin | `201` with `id`, `username`, `role`, and `active`. |
| `PATCH /api/admin/users/:username/active` | Super admin | `200` with `username` and `active`. |
| `GET /api/places` | Public | `200` array of `id`, `name`, `type` (`HOSPITAL`, `MEDICAL`, `FIRE`, `NGO`), `lat`, `lon`, `phone`. Optional `?bbox=south,west,north,east`. |
| `POST /api/places` | Responder or above | `201` with the saved place. |
| `GET /api/hazards` | Public | `200` array of active hazard zones (`kind`, `title`, `note`, `lat`, `lon`, `radius_m`). |
| `POST /api/hazards` | Responder or above | `201` with the saved hazard. |
| `PATCH /api/hazards/:id` | Responder or above | `200` with the updated hazard; send `{"active":false}` to retire it. |
| `POST /api/quick-help` | Public | `201` when created, or `200` for a repeat. Returns `id`, `unverified`, and `saved`. |
| `POST /api/receiver/packet` | Responder or above | `200` with `saved`, `duplicate`, and `id`. |
| `GET /api/sync?since=<cursor>` | Sync token or responder and above | `200` with `households`, `alerts`, and `cursor`. |
| `POST /api/sync` | Sync token or responder and above | `200` with `{"saved":true}`. |

“Responder or above” means `responder`, `admin`, or `super_admin`. For paths with `:id`, use the database ID returned by the API. For URLs containing box IDs or usernames, encode the path component.

### Sign in and manage accounts

`POST /api/login` accepts `{"username":"demo-responder","password":"<password>"}` for staff or `{"box_id":"BOX-014","password":"<password>"}` for a family. The response contains `access_token`, `token_type` (`bearer`), `role`, `box_id` (null for staff), and `must_change_password`. Bearer tokens expire after 12 hours.

This PowerShell example signs in and uses the returned token. The username and password are the credentials configured on your laptop.

```powershell
$base = 'http://localhost:4000'
$credential = Get-Credential -Message 'LifeLine dashboard account'
$login = Invoke-RestMethod -Method Post -Uri "$base/api/login" -ContentType 'application/json' -Body (@{
  username = $credential.UserName
  password = $credential.GetNetworkCredential().Password
} | ConvertTo-Json)
$headers = @{ Authorization = "Bearer $($login.access_token)" }
Invoke-RestMethod -Uri "$base/api/alerts" -Headers $headers
```

Families with a temporary password must first send an authenticated `PATCH /api/households/<box-id>` containing `{"password":"<new-password>"}`. New passwords supplied through household or staff APIs must be 12–72 UTF-8 bytes.

A super admin creates staff with `POST /api/admin/users` using `username`, `password`, and optional `role` (`responder` by default, or `admin`). Use `PATCH /api/admin/users/<username>/active` with `{"active":false}` or `{"active":true}` to change access.

### Register a household

Submit this example to `POST /api/households` with a responder bearer token:

```json
{
  "box_id": "BOX-014",
  "address": "14 Demo Street",
  "floor": "2",
  "landmark": "Demo community hall",
  "lat": 13.032,
  "lon": 80.178,
  "contact1_name": "Demo Contact One",
  "contact1_phone": "0000000001",
  "contact2_name": "Demo Contact Two",
  "contact2_phone": "0000000002",
  "dependency": "OXYGEN",
  "can_walk": false,
  "backup_hours": 2,
  "next_dialysis_due": null,
  "consent": true
}
```

Registration requires a non-empty `box_id` of up to 64 characters and `consent: true`. Location, contacts, dependency, mobility, backup hours and next dialysis time support ranking and dispatch. The API generates and returns a `temporary_password` for a new household unless a password was supplied. When registration issues a supplied password, the response also includes it as `temporary_password`. PATCH accepts those household fields individually, including consent and password. The box ID cannot be changed. Responders receive a reduced household record when consent is absent.

### Send an alert over Wi-Fi

Set a device-specific entry such as `DEVICE_TOKENS={"BOX-014":"<unique-device-token>"}` on the server. On a physical device, target the laptop's LAN address or the deployed API URL. `localhost` on the device refers to the device itself.

```powershell
$deviceHeaders = @{ 'x-device-token' = '<unique-device-token>' }
$body = @{
  box = 'BOX-014'; msg = 32; event = 'O'; age_s = 0
  mains = 0; outage_s = 1500; lat = 13.032; lon = 80.178
  live = 0; batt = 70; rbatt = 60; route = 'wifi'
}
Invoke-RestMethod -Method Post -Uri "$base/api/alerts" -Headers $deviceHeaders -ContentType 'application/json' -Body ($body | ConvertTo-Json)
```

| Field | Meaning |
| --- | --- |
| `box`, `msg`, `event` | Required box ID, non-negative safe integer message number, and event name or code. |
| `age_s`, `pressed_at` | Optional elapsed seconds since press and optional explicit press timestamp. When absent, the backend derives press time from arrival and age. |
| `mains`, `live` | Optional mains state and live GPS flag. Accept Boolean values or `0`/`1` on the wire. |
| `outage_s` | Optional non-negative outage duration in seconds. |
| `lat`, `lon` | Optional latitude and longitude in decimal degrees. |
| `batt`, `rbatt` | Optional whole-number box and remote battery percentages from 0 to 100. |
| `route` | Optional transport label. Accepted values are `wifi`, `lora`, `quick-form`, and `sync`. Wi-Fi callers ordinarily omit it or send `wifi`. |

| Short code | Event |
| --- | --- |
| `V` | `VENTILATOR` |
| `D` | `DIALYSIS` |
| `O` | `OXYGEN` |
| `W` | `WHEELCHAIR` |
| `E` | `EVACUATE` |
| `C` | `CANCEL` |

Full names are also accepted. Use full names for `POWER_OFF`, `POWER_ON`, and `CHECKIN`. Event matching is case-insensitive. Retrying the same transmission should reuse the same `box` and `msg`. Once persisted, the backend responds with `{"saved":true,"duplicate":false,"id":1,"box":"BOX-014","msg":32}`. A repeated key returns the stored ID with `duplicate: true`. Cancellation withdraws the most recent eligible earlier assistance alert for that box and preserves history.

### Send an alert through the LoRa receiver

The receiver prints one newline-terminated record per packet:

```text
BOX|id|msg|event|age|mains|outage|lat|lon|live|batt
BOX|BOX-014|33|E|0|1|0|13.032|80.178|1|70
```

Run the backend on the laptop, connect the receiver over USB, and set `SERIAL_PATH` to its actual COM port. Configure `BRIDGE_ADMIN_TOKEN` with the staff bearer token from login, then run `npm run dev:bridge` in a separate terminal. Update the bridge token and restart the process when the token expires.

To test the receiver API without hardware:

```powershell
$packet = @{ line = 'BOX|BOX-014|33|E|0|1|0|13.032|80.178|1|70' }
Invoke-RestMethod -Method Post -Uri "$base/api/receiver/packet" -Headers $headers -ContentType 'application/json' -Body ($packet | ConvertTo-Json)
```

The receiver route records `route: "lora"`. This validates the server-side packet format. A physical end-to-end test also verifies that the unit transmits, the receiver prints the expected line, and the bridge opens the correct port.

### Review alerts and allocate resources

`GET /api/alerts` returns alert identity, event and timing, transport and device telemetry, location, status, `withdrawn`, `rank`, `priority_override`, `priority_reason`, `time_to_spare_s`, `estimated_backup`, `household`, and `assignments`. The dashboard fetches updated rankings every minute. Ranking uses priority level, time to spare, mobility, and wait time. Backup and travel times are estimates, and the draft triage rules still require medical review.

- Update an alert with `PATCH /api/alerts/<id>/status`, for example `{"status":"Reached"}`. Accepted values are `New`, `Assigned`, `Reached`, and `Closed`.
- Set `{"priority_override":"Now"}`, `"Soon"`, or `"Monitor"` on the same route. Send `{"priority_override":null}` to restore automatic ranking.
- Create a resource with `POST /api/resources` and `{"type":"Generator","location":"Demo depot","available":1}`. Only `type` is required. Availability defaults to one.
- Assign a resource with `POST /api/assignments` and `{"alert_id":1,"resource_id":2}`. The backend reserves one unit of availability and sets the alert to `Assigned` in the same transaction.
- Read `GET /api/status` for active alerts and the last successful worker sync. `last_synced` is null before a completion has been recorded.

### Submit an unverified quick-help request

Send `{"box":"UNREGISTERED-01","msg":1,"event":"EVACUATE"}` to `POST /api/quick-help`. It accepts the five assistance events and creates an unverified record for an unregistered box. A verified box receives a conflict. Use a demo box ID distinct from those assigned to physical devices.

### Exchange laptop and cloud records

1. Start one backend on the laptop and one on the cloud host.
2. Set the same dedicated `SYNC_TOKEN` on both servers and the worker. Set `CLOUD_API_URL` on the laptop and set `LOCAL_API_URL` if using a non-default laptop port.
3. Run `npm run dev:sync` on the laptop. It exchanges changes about once a minute, retries on failure, and tracks independent cursors for both servers.

Manual clients send `x-sync-token: <SYNC_TOKEN>`. `GET /api/sync` returns an initial snapshot when `since` is omitted. Subsequent pulls pass the URL-encoded cursor returned by that peer. `POST /api/sync` accepts `{"households":[...],"alerts":[...]}`, where items use the replication representation returned by GET. Household records require `box_id`, `consent`, and `updated_at`. Newer household records win, and alerts deduplicate by box and message number. The worker sends `{"complete":true}` to the laptop after exchange succeeds to update the dashboard timestamp. Sync covers household records and alert ingestion history. Account passwords, resource inventory, assignments, and responder status edits are local to their respective backend.

## Deployment and troubleshooting

- **Supabase:** Execute [supabase/schema.sql](supabase/schema.sql) in the SQL editor and set the server's `DATABASE_URL` to the PostgreSQL connection string. Keep the database connection details server-side. The schema enables row-level security on the application tables. Dashboard and device clients use the Express API.
- **Render or Docker:** See [render.yaml](render.yaml) and [Dockerfile](Dockerfile). Set database, signing, device, bootstrap, and optional sync configuration in the host environment. The default health endpoint is `/health`.
- **npm cannot find `package.json`:** Change into `backend` from the checkout root before running npm.
- **SQLite native module fails to load:** Use Node 22 both to install dependencies and to start the backend.
- **Dashboard login fails:** Check `/health` and the bootstrap values used when the database first created the account. Existing accounts retain their saved passwords.
- **The box cannot reach the API:** Check the unit's target host, LAN reachability, Windows firewall permissions, and whether its box ID matches a key in `DEVICE_TOKENS`.
- **LoRa packet arrives at the receiver but not the dashboard:** Check the bridge's COM port, serial speed, packet delimiter and field count, local API URL, and bearer-token expiry.
- **Last synced is empty:** Start the optional worker and wait for a successful exchange. Check the two origins and shared token if the worker keeps retrying.

Local Node 22 / SQLite tests exercised the Wi-Fi and receiver endpoints with simulated messages, concurrent duplicate submissions, ranking, assignments, family access, and the actual bidirectional worker with two local instances. Live Supabase, the physical radios, and the complete hardware demo remain to be verified.

## Importing real help locations

`node scripts/import-osm-places.js --bbox 12.85,80.05,13.30,80.35 --out places.json` downloads hospitals, clinics, pharmacies, fire stations and NGOs from OpenStreetMap (Overpass API). Add `--db` to also upsert them into the `places` table of the configured database. Data (c) OpenStreetMap contributors, ODbL.
