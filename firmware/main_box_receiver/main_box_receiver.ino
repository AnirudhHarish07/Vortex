/*
  MAIN BOX RECEIVER  (classic ESP32, 38-pin)
  ------------------------------------------
  Two modes, because Bluetooth + Wi-Fi + HTTPS do not fit in RAM together:

  NORMAL mode (default)  - Bluetooth only (+ GPS).
    * Receives button packets from the remote over built-in Bluetooth
      Classic (SPP), ACKs them, only allowed MACs can connect.
    * Adds the box position (hardcoded, or GPS NEO-6M).
    * Prints  BOX|id|msg|event|age|mains|outage|lat|lon|live|batt  on USB.
    * Saves each press to flash (survives power loss) and, when idle,
      restarts into UPLOAD mode.

  UPLOAD mode (after a short restart) - Wi-Fi only.
    * Joins the phone hotspot, POSTs every saved alert to the backend with
      header x-device-token, then restarts back into NORMAL mode.
    * If the upload fails, the alerts stay saved and it retries later with
      a growing delay (15 s, 30 s, 45 s, 60 s).

  Libraries: "TinyGPSPlus" by Mikal Hart (Library Manager).
  Board: ESP32 Dev Module, Partition Scheme = "Huge APP (3MB No OTA/1MB SPIFFS)".
  Needs secrets.h next to this file (copy secrets.example.h) holding
  WIFI_SSID, WIFI_PASSWORD and DEVICE_TOKEN.

  GPS wiring:  GPS TX -> GPIO16,  GPS RX -> GPIO17,  VCC -> 3V3,  GND -> GND
*/

#include <BluetoothSerial.h>
#include <TinyGPS++.h>
#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <HTTPClient.h>
#include <Preferences.h>
#include <esp_system.h>
#include <esp_bt.h>          // esp_bt_controller_mem_release
#include <esp_mac.h>         // esp_read_mac / ESP_MAC_BT
#include "secrets.h"         // WIFI_SSID, WIFI_PASSWORD, DEVICE_TOKEN (git-ignored)

#if !defined(CONFIG_BT_ENABLED) || !defined(CONFIG_BLUEDROID_ENABLED)
#error Bluetooth is not enabled. Select a classic ESP32 board.
#endif

// Defined before any function so the Arduino auto-prototypes can see them
struct PendingAlert {
  uint32_t msg;
  char     event;
  double   lat, lon;
  bool     live;
  uint32_t pressedAt;        // millis() when received, used for age_s
};

struct StoredAlert {         // what is kept in flash
  uint32_t msg;
  double   lat, lon;
  uint32_t ageSec;
  char     event;
  uint8_t  live;
};

// ============================== SETTINGS ==============================

// ---- Box identity and telemetry ----
#define BOX_ID        "BOX-014"          // must match the key in the server's DEVICE_TOKENS
#define BOX_LAT       13.032             // hardcoded / fallback position
#define BOX_LON       80.178
#define USE_HARDCODED_LOCATION  true     // true = always send BOX_LAT/LON as a live position
                                         // false = use the GPS module
#define BOX_MAINS     1                  // 1 = mains present
#define BOX_BATT_PCT  70

// ---- Bluetooth ----
#define BOX_BT_NAME   "VortexBox"
// Only these devices may connect. Remote all zeros = allow any device.
const uint8_t ALLOWED_REMOTE_MAC[6] = {0x38, 0x3E, 0x51, 0x6E, 0x25, 0x4A};  // remote 38:3E:51:6E:25:4A
const uint8_t ALLOWED_PHONE_MAC[6]  = {0x00, 0x00, 0x00, 0x00, 0x00, 0x00};  // optional LifeLine phone app

// ---- Wi-Fi / backend ----
#define BACKEND_URL        "https://vortex-pgfo.onrender.com/api/alerts"
#define BACKEND_HOST       "vortex-pgfo.onrender.com"   // only used for the DNS diagnostic
#define WIFI_CONNECT_MS    20000
#define HTTP_TIMEOUT_MS    15000          // Render can be slow to wake up
#define TLS_HANDSHAKE_S    30
#define QUEUE_SIZE         16             // alerts kept while offline

// ---- GPS (NEO-6M) ----
#define GPS_RX_PIN         16             // ESP32 pin wired to GPS TX
#define GPS_TX_PIN         17             // ESP32 pin wired to GPS RX
#define GPS_BAUD           9600
#define GPS_FIX_MAX_AGE_MS 10000

#define PIN_STATUS_LED     2              // -1 disables

// ---- Protocol (same as the remote) ----
#define PKT_MAGIC  0xA5
#define ACK_MAGIC  0x5A
// Packet: [MAGIC][button][seq][checksum]   checksum = MAGIC ^ button ^ seq
// ACK:    [ACK_MAGIC][seq][button]
#define DUPLICATE_WINDOW_MS 10000         // same seq+button inside this = remote retry

// ============================== STATE ==============================

Preferences     prefs;
BluetoothSerial SerialBT;
HardwareSerial  GPSSerial(2);
TinyGPSPlus     gps;

volatile bool btAuthorized    = false;    // current Bluetooth client is allowed
volatile bool btRejectPending = false;    // an unknown device connected: drop it

PendingAlert  queueBuf[QUEUE_SIZE];
int           qHead = 0, qCount = 0;
unsigned long nextUploadAt = 0;           // earliest time to restart into upload mode

double   lastLat = BOX_LAT, lastLon = BOX_LON;
uint32_t msgCounter = 0;
uint8_t  lastSeq = 0, lastButton = 0;
bool     haveLast = false;
unsigned long lastPacketAt = 0;           // last valid packet (any)
unsigned long lastReportAt = 0;           // last NEW press that was reported

// ============================== HELPERS ==============================

bool macSet(const uint8_t *m) {
  for (int i = 0; i < 6; i++) if (m[i]) return true;
  return false;
}

const char* eventCode(uint8_t id) {
  switch (id) {
    case 1: return "V";   // VENTILATOR
    case 2: return "D";   // DIALYSIS
    case 3: return "O";   // OXYGEN
    case 4: return "W";   // WHEELCHAIR
    case 5: return "C";   // CANCEL
    case 6: return "E";   // EVACUATE
    default: return nullptr;
  }
}

void blink() {
  if (PIN_STATUS_LED < 0) return;
  digitalWrite(PIN_STATUS_LED, HIGH); delay(60); digitalWrite(PIN_STATUS_LED, LOW);
}

// Returns true if the position is "live"; updates lastLat/lastLon.
bool gpsLive() {
  if (USE_HARDCODED_LOCATION) {
    lastLat = BOX_LAT;
    lastLon = BOX_LON;
    return true;
  }
  if (gps.location.isValid() && gps.location.age() < GPS_FIX_MAX_AGE_MS) {
    lastLat = gps.location.lat();
    lastLon = gps.location.lng();
    return true;
  }
  return false;
}

// ============================== ALERT QUEUE (kept in flash) ==============================

void enqueueAlert(const PendingAlert &a) {
  if (qCount == QUEUE_SIZE) { qHead = (qHead + 1) % QUEUE_SIZE; qCount--; }   // drop oldest
  queueBuf[(qHead + qCount) % QUEUE_SIZE] = a;
  qCount++;
}

void saveQueue() {
  if (qCount == 0) { prefs.putUChar("n", 0); return; }
  StoredAlert arr[QUEUE_SIZE];
  for (int i = 0; i < qCount; i++) {
    const PendingAlert &a = queueBuf[(qHead + i) % QUEUE_SIZE];
    arr[i].msg    = a.msg;
    arr[i].lat    = a.lat;
    arr[i].lon    = a.lon;
    arr[i].ageSec = (millis() - a.pressedAt) / 1000;
    arr[i].event  = a.event;
    arr[i].live   = a.live ? 1 : 0;
  }
  prefs.putBytes("q", arr, qCount * sizeof(StoredAlert));
  prefs.putUChar("n", (uint8_t)qCount);
}

void loadQueue() {
  qHead = 0;
  qCount = 0;
  uint8_t n = prefs.getUChar("n", 0);
  if (n == 0 || n > QUEUE_SIZE) return;
  StoredAlert arr[QUEUE_SIZE];
  if (prefs.getBytes("q", arr, n * sizeof(StoredAlert)) != n * sizeof(StoredAlert)) return;
  for (int i = 0; i < n; i++) {
    PendingAlert &a = queueBuf[i];
    a.msg       = arr[i].msg;
    a.event     = arr[i].event;
    a.lat       = arr[i].lat;
    a.lon       = arr[i].lon;
    a.live      = arr[i].live != 0;
    a.pressedAt = millis() - arr[i].ageSec * 1000UL;
  }
  qCount = n;
}

// ============================== BACKEND UPLOAD (upload mode only) ==============================

// POST one alert. Returns true when it should leave the queue
// (stored, or rejected for good with a 4xx).
bool postAlert(const PendingAlert &a) {
  char body[256];
  snprintf(body, sizeof(body),
    "{\"box\":\"%s\",\"msg\":%lu,\"event\":\"%c\",\"age_s\":%lu,\"mains\":%d,"
    "\"lat\":%.6f,\"lon\":%.6f,\"live\":%d,\"batt\":%d,\"route\":\"wifi\"}",
    BOX_ID, (unsigned long)a.msg, a.event,
    (unsigned long)((millis() - a.pressedAt) / 1000),
    BOX_MAINS, a.lat, a.lon, a.live ? 1 : 0, BOX_BATT_PCT);

  HTTPClient http;
  WiFiClientSecure secure;
  bool https = String(BACKEND_URL).startsWith("https");
  if (https) {
    secure.setInsecure();                    // no certificate check (fine for a demo)
    secure.setHandshakeTimeout(TLS_HANDSHAKE_S);
    http.begin(secure, BACKEND_URL);
  } else {
    http.begin(BACKEND_URL);
  }
  http.setTimeout(HTTP_TIMEOUT_MS);
  http.addHeader("Content-Type", "application/json");
  http.addHeader("x-device-token", DEVICE_TOKEN);

  int code = http.POST((uint8_t*)body, strlen(body));
  Serial.printf("[BOX] backend POST msg=%lu -> HTTP %d\n", (unsigned long)a.msg, code);
  if (code > 0) {
    // e.g. {"saved":true,"duplicate":false,"id":7,...}  duplicate:true = server ignored it
    Serial.printf("[BOX]   server says: %s\n", http.getString().c_str());
  }

  if (code < 0) {                            // connection-level failure: print why
    char tlsErr[100] = "";
    if (https) secure.lastError(tlsErr, sizeof(tlsErr));
    IPAddress ip;
    Serial.printf("[BOX]   error: %s | TLS: %s\n", http.errorToString(code).c_str(), tlsErr);
    Serial.printf("[BOX]   IP %s  RSSI %d dBm  free heap %u  largest block %u\n",
                  WiFi.localIP().toString().c_str(), WiFi.RSSI(),
                  (unsigned)ESP.getFreeHeap(), (unsigned)ESP.getMaxAllocHeap());
    Serial.printf("[BOX]   DNS: %s\n",
                  WiFi.hostByName(BACKEND_HOST, ip) == 1 ? ip.toString().c_str() : "FAILED");
  }
  http.end();
  return (code >= 200 && code < 300) || (code >= 400 && code < 500);
}

// UPLOAD mode: Wi-Fi only. Sends everything saved, then restarts into NORMAL mode.
void runUploadMode() {
  prefs.putUChar("mode", 0);                 // next boot is NORMAL, even if this one crashes
  loadQueue();
  Serial.printf("\n[BOX] UPLOAD mode: %d alert(s) saved, free heap %u, largest block %u\n",
                qCount, (unsigned)ESP.getFreeHeap(), (unsigned)ESP.getMaxAllocHeap());

  bool ok = false;
  if (qCount > 0) {
    WiFi.mode(WIFI_STA);
    WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
    Serial.printf("[BOX] Wi-Fi connecting to \"%s\"", WIFI_SSID);
    unsigned long start = millis();
    while (WiFi.status() != WL_CONNECTED && millis() - start < WIFI_CONNECT_MS) {
      delay(250);
      Serial.print('.');
    }
    Serial.println();

    if (WiFi.status() == WL_CONNECTED) {
      Serial.printf("[BOX] Wi-Fi up, IP %s, free heap %u, largest block %u\n",
                    WiFi.localIP().toString().c_str(),
                    (unsigned)ESP.getFreeHeap(), (unsigned)ESP.getMaxAllocHeap());
      ok = true;
      while (qCount > 0) {
        if (!postAlert(queueBuf[qHead])) { ok = false; break; }
        qHead = (qHead + 1) % QUEUE_SIZE;
        qCount--;
      }
    } else {
      Serial.println("[BOX] Wi-Fi connect FAILED (hotspot on? 2.4 GHz? mobile data on?)");
    }
  } else {
    ok = true;
  }

  saveQueue();                               // keep whatever was not sent
  uint8_t fails = prefs.getUChar("fails", 0);
  prefs.putUChar("fails", ok ? 0 : (fails < 10 ? fails + 1 : fails));
  Serial.println(ok ? "[BOX] upload done, returning to normal mode"
                    : "[BOX] upload failed, alerts kept, will retry later");
  delay(300);
  ESP.restart();
}

// NORMAL mode: when alerts are waiting and the remote is quiet, restart into upload mode.
void maybeStartUpload() {
  unsigned long now = millis();
  if (qCount == 0 || now < nextUploadAt) return;
  if (SerialBT.available() || now - lastPacketAt < 1500) return;   // remote still talking
  Serial.println("[BOX] restarting into UPLOAD mode (Bluetooth pauses for a few seconds)");
  saveQueue();
  prefs.putUChar("mode", 1);
  delay(200);
  ESP.restart();
}

// ============================== BLUETOOTH ==============================

// Runs when a device connects: only allowed MAC addresses are kept.
void btEvent(esp_spp_cb_event_t event, esp_spp_cb_param_t *param) {
  if (event == ESP_SPP_SRV_OPEN_EVT) {
    const uint8_t *a = param->srv_open.rem_bda;
    bool ok = !macSet(ALLOWED_REMOTE_MAC)                       // no restriction configured
           || memcmp(a, ALLOWED_REMOTE_MAC, 6) == 0
           || (macSet(ALLOWED_PHONE_MAC) && memcmp(a, ALLOWED_PHONE_MAC, 6) == 0);
    btAuthorized    = ok;
    btRejectPending = !ok;
    Serial.printf("[BOX] Bluetooth client %02X:%02X:%02X:%02X:%02X:%02X %s\n",
                  a[0], a[1], a[2], a[3], a[4], a[5], ok ? "ACCEPTED" : "REJECTED");
  } else if (event == ESP_SPP_CLOSE_EVT) {
    btAuthorized = false;
  }
}

void sendAck(uint8_t seq, uint8_t button) {
  uint8_t ack[3] = { ACK_MAGIC, seq, button };
  SerialBT.write(ack, sizeof(ack));
  SerialBT.flush();
}

// ============================== SETUP ==============================

void setup() {
  Serial.begin(115200);
  delay(300);
  if (PIN_STATUS_LED >= 0) pinMode(PIN_STATUS_LED, OUTPUT);

  prefs.begin("vortex", false);
  // Message numbers continue after a restart. The server ignores a repeated
  // (box, msg) pair as a duplicate, so the first boot starts from a random
  // high number that cannot clash with test or seed data already stored.
  if (prefs.isKey("msgn")) {
    msgCounter = prefs.getUInt("msgn", 0);
  } else {
    msgCounter = 1000 + (esp_random() % 900000000UL);
    prefs.putUInt("msgn", msgCounter);
  }

  if (prefs.getUChar("mode", 0) == 1) {           // UPLOAD mode: never returns
    runUploadMode();
  }

  // ---------------- NORMAL mode ----------------
  loadQueue();
  uint8_t fails = prefs.getUChar("fails", 0);
  nextUploadAt = fails == 0 ? 3000UL : 15000UL * (fails < 4 ? fails : 4);

  esp_bt_controller_mem_release(ESP_BT_MODE_BLE); // only Bluetooth Classic is used
  SerialBT.register_callback(btEvent);
  if (!SerialBT.begin(BOX_BT_NAME)) {             // slave: waits for the remote
    Serial.println("[BOX] Bluetooth init FAILED (is this a classic ESP32?)");
    while (true) delay(1000);
  }
  Serial.printf("[BOX] NORMAL mode. Bluetooth ready as \"%s\"\n", BOX_BT_NAME);

  uint8_t mac[6];
  esp_read_mac(mac, ESP_MAC_BT);
  Serial.printf("[BOX] Bluetooth MAC: %02X:%02X:%02X:%02X:%02X:%02X\n",
                mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]);
  Serial.printf("[BOX] For the remote use: {0x%02X, 0x%02X, 0x%02X, 0x%02X, 0x%02X, 0x%02X}\n",
                mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]);
  Serial.println(macSet(ALLOWED_REMOTE_MAC) ? "[BOX] Only the allowed remote may connect"
                                            : "[BOX] WARNING: any device may connect (set ALLOWED_REMOTE_MAC)");

  GPSSerial.begin(GPS_BAUD, SERIAL_8N1, GPS_RX_PIN, GPS_TX_PIN);
  Serial.println(USE_HARDCODED_LOCATION ? "[BOX] Using hardcoded location"
                                        : "[BOX] GPS started (fix can take 1-5 min outdoors)");
  Serial.printf("[BOX] %d alert(s) waiting to upload, free heap %u\n", qCount, (unsigned)ESP.getFreeHeap());
}

// ============================== LOOP ==============================

void loop() {
  while (GPSSerial.available()) gps.encode(GPSSerial.read());    // feed the GPS parser

  maybeStartUpload();

  // Drop any device that is not allowed, and ignore what it sends
  if (btRejectPending) {
    btRejectPending = false;
    SerialBT.disconnect();
  }
  if (SerialBT.hasClient() && !btAuthorized) {
    while (SerialBT.available()) SerialBT.read();
    return;
  }

  // Wait for a full 4-byte packet, resyncing on the magic byte
  if (SerialBT.available() >= 1 && SerialBT.peek() != PKT_MAGIC) {
    SerialBT.read();
    return;
  }
  if (SerialBT.available() < 4) return;

  uint8_t magic  = SerialBT.read();
  uint8_t button = SerialBT.read();
  uint8_t seq    = SerialBT.read();
  uint8_t sum    = SerialBT.read();

  if (magic != PKT_MAGIC || sum != (uint8_t)(magic ^ button ^ seq)) return;   // corrupt
  const char* code = eventCode(button);
  if (!code) return;

  unsigned long now = millis();
  lastPacketAt = now;
  sendAck(seq, button);

  // A repeat of the same seq+button just after the last one is the remote
  // retrying because an ACK was lost: ACK again but do not report it twice.
  if (haveLast && seq == lastSeq && button == lastButton &&
      now - lastReportAt < DUPLICATE_WINDOW_MS) return;

  haveLast     = true;
  lastSeq      = seq;
  lastButton   = button;
  lastReportAt = now;
  uint32_t msg = ++msgCounter;
  prefs.putUInt("msgn", msgCounter);              // keep message numbers unique across restarts

  bool live = gpsLive();

  // BOX|id|msg|event|age|mains|outage|lat|lon|live|batt
  Serial.printf("BOX|%s|%lu|%s|0|%d|0|%.6f|%.6f|%d|%d\n",
                BOX_ID, (unsigned long)msg, code,
                BOX_MAINS, lastLat, lastLon, live ? 1 : 0, BOX_BATT_PCT);

  PendingAlert a;
  a.msg = msg; a.event = code[0]; a.lat = lastLat; a.lon = lastLon;
  a.live = live; a.pressedAt = (uint32_t)now;
  enqueueAlert(a);
  saveQueue();                                    // survive a power loss
  blink();
}
