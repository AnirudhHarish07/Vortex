/*
  MAIN BOX RECEIVER  (ESP32 38-pin, built-in Bluetooth Classic / SPP)
  -------------------------------------------------------------------
  Receives button packets from the remote over the ESP32's on-board
  Bluetooth, ACKs them, and prints one record per packet on USB serial
  for the backend serial bridge:

    BOX|id|msg|event|age|mains|outage|lat|lon|live|batt

  Uses the "BluetoothSerial" library bundled with the ESP32 Arduino core.
  Board: classic ESP32 only (S3 / C3 have no Bluetooth Classic).
*/

#include <BluetoothSerial.h>
#include <TinyGPS++.h>      // Library Manager: "TinyGPSPlus" by Mikal Hart
#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <HTTPClient.h>
#include <esp_system.h>
#include <esp_bt.h>         // esp_bt_controller_mem_release
#include <esp_mac.h>        // esp_read_mac / ESP_MAC_BT

// Defined before any function so the Arduino auto-prototypes can see it
struct PendingAlert {
  uint32_t msg;
  char     event;
  double   lat, lon;
  bool     live;
  uint32_t pressedAt;   // millis() when received, used for age_s
};

#if !defined(CONFIG_BT_ENABLED) || !defined(CONFIG_BLUEDROID_ENABLED)
#error Bluetooth is not enabled. Select a classic ESP32 board.
#endif

// ======================= Bluetooth =========================
// Must match BOX_BT_NAME in remote_transmitter.ino
#define BOX_BT_NAME "VortexBox"

BluetoothSerial SerialBT;

// Only this remote may connect. Flash remote_transmitter.ino, read the line
// "[REMOTE] For the box use: {...}" in its Serial Monitor and paste it here.
// All zeros = allow ANY device (not recommended).
const uint8_t ALLOWED_REMOTE_MAC[6] = {0x38, 0x3E, 0x51, 0x6E, 0x25, 0x4A};   // remote 38:3E:51:6E:25:4A

volatile bool btAuthorized = false;     // current client is the allowed remote
volatile bool btRejectPending = false;  // an unknown device connected: drop it

// Optional: the LifeLine phone app may also send requests (it acts like a remote button).
// Pair the phone with this box, connect once, then read the line
// "[BOX] Bluetooth client XX:XX:XX:XX:XX:XX REJECTED" in this Serial Monitor and paste the
// address here. All zeros = no phone allowed.
const uint8_t ALLOWED_PHONE_MAC[6] = {0x00, 0x00, 0x00, 0x00, 0x00, 0x00};

bool macRestrictionOn() {
  for (int i = 0; i < 6; i++) if (ALLOWED_REMOTE_MAC[i]) return true;
  return false;
}

bool phoneMacSet() {
  for (int i = 0; i < 6; i++) if (ALLOWED_PHONE_MAC[i]) return true;
  return false;
}

void btEvent(esp_spp_cb_event_t event, esp_spp_cb_param_t *param) {
  if (event == ESP_SPP_SRV_OPEN_EVT) {                 // a device connected to us
    const uint8_t *a = param->srv_open.rem_bda;
    bool ok = !macRestrictionOn() || memcmp(a, ALLOWED_REMOTE_MAC, 6) == 0 ||
                (phoneMacSet() && memcmp(a, ALLOWED_PHONE_MAC, 6) == 0);
    btAuthorized = ok;
    btRejectPending = !ok;
    Serial.printf("[BOX] Bluetooth client %02X:%02X:%02X:%02X:%02X:%02X %s\n",
                  a[0], a[1], a[2], a[3], a[4], a[5], ok ? "ACCEPTED" : "REJECTED");
  } else if (event == ESP_SPP_CLOSE_EVT) {
    btAuthorized = false;
  }
}

// ======================= Box identity / telemetry ==========
// BOX_LAT/BOX_LON are the fallback position used until the GPS gets a fix.
#define BOX_ID        "BOX-014"
#define BOX_LAT       13.032
#define BOX_LON       80.178
// true  = always send BOX_LAT/BOX_LON as a live GPS position (no GPS fix needed)
// false = use the real GPS module (BOX_LAT/BOX_LON only as fallback before a fix)
#define USE_HARDCODED_LOCATION  true
#define BOX_MAINS     1      // 1 = mains present
#define BOX_BATT_PCT  70

// ======================= GPS module (NEO-6M / NEO-7M / NEO-8M) ===========
// GPS TX  -> ESP32 GPIO16 (RX2)
// GPS RX  -> ESP32 GPIO17 (TX2)
// GPS VCC -> 3V3 (or 5V for modules with an on-board regulator), GPS GND -> GND
#define GPS_RX_PIN     16
#define GPS_TX_PIN     17
#define GPS_BAUD       9600
#define GPS_FIX_MAX_AGE_MS 10000   // fix older than this is no longer "live"

HardwareSerial GPSSerial(2);
TinyGPSPlus gps;

// Last good position (starts at the fallback constants)
double lastLat = BOX_LAT;
double lastLon = BOX_LON;

// Returns true if the GPS has a current fix; updates lastLat/lastLon.
bool gpsLive() {
  if (USE_HARDCODED_LOCATION) {       // behave as if the GPS reported this position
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

// ======================= Wi-Fi (mobile hotspot) + backend ================
// WIFI_SSID, WIFI_PASSWORD and DEVICE_TOKEN live in secrets.h (git-ignored).
// Copy secrets.example.h to secrets.h and fill it in. Use a 2.4 GHz hotspot.
#include "secrets.h"

// Full URL of the alert endpoint, e.g. "https://your-backend.example.com/api/alerts"
#define BACKEND_URL    "https://vortex-pgfo.onrender.com/api/alerts"
// DEVICE_TOKEN (in secrets.h) must match this box's entry in the server's DEVICE_TOKENS

#define HTTP_TIMEOUT_MS   6000
#define RETRY_INTERVAL_MS 3000
#define QUEUE_SIZE        16     // alerts buffered while offline

PendingAlert queueBuf[QUEUE_SIZE];
int qHead = 0, qCount = 0;
unsigned long lastAttempt = 0;
unsigned long lastWifiTry = 0;

void enqueueAlert(const PendingAlert &a) {
  if (qCount == QUEUE_SIZE) { qHead = (qHead + 1) % QUEUE_SIZE; qCount--; }  // drop oldest
  queueBuf[(qHead + qCount) % QUEUE_SIZE] = a;
  qCount++;
}

// POST one alert as JSON. Returns true when the server stored it (or already had it).
bool postAlert(const PendingAlert &a) {
  char body[256];
  snprintf(body, sizeof(body),
    "{\"box\":\"%s\",\"msg\":%lu,\"event\":\"%c\",\"age_s\":%lu,\"mains\":%d,"
    "\"lat\":%.6f,\"lon\":%.6f,\"live\":%d,\"batt\":%d,\"route\":\"wifi\"}",
    BOX_ID, (unsigned long)a.msg, a.event, (unsigned long)((millis() - a.pressedAt) / 1000),
    BOX_MAINS, a.lat, a.lon, a.live ? 1 : 0, BOX_BATT_PCT);

  HTTPClient http;
  WiFiClientSecure secure;
  bool https = String(BACKEND_URL).startsWith("https");
  if (https) {
    secure.setInsecure();      // skips certificate check; load the server CA for production
    secure.setHandshakeTimeout(20);   // seconds; Render may be slow to wake
    http.begin(secure, BACKEND_URL);
  } else {
    http.begin(BACKEND_URL);
  }
  http.setTimeout(HTTP_TIMEOUT_MS);
  http.addHeader("Content-Type", "application/json");
  http.addHeader("x-device-token", DEVICE_TOKEN);
  int code = http.POST((uint8_t*)body, strlen(body));
  Serial.printf("[BOX] backend POST msg=%lu -> HTTP %d\n", (unsigned long)a.msg, code);
  if (code < 0) {
    char tlsErr[100] = "";
    if (https) secure.lastError(tlsErr, sizeof(tlsErr));
    Serial.printf("[BOX]   error: %s | TLS: %s\n", http.errorToString(code).c_str(), tlsErr);
    Serial.printf("[BOX]   IP %s  RSSI %d dBm  free heap %u bytes\n",
                  WiFi.localIP().toString().c_str(), WiFi.RSSI(), (unsigned)ESP.getFreeHeap());
    IPAddress ip;
    Serial.printf("[BOX]   DNS lookup of server: %s\n",
                  WiFi.hostByName("vortex-pgfo.onrender.com", ip) == 1 ? ip.toString().c_str() : "FAILED");
  }
  http.end();
  // 2xx = stored. 4xx (bad data/token) will never succeed on retry, so drop it too.
  return (code >= 200 && code < 300) || (code >= 400 && code < 500);
}

// Keeps Wi-Fi connected and drains the queue; call every loop().
void networkService() {
  unsigned long now = millis();
  if (WiFi.status() != WL_CONNECTED) {
    if (now - lastWifiTry > 10000) {
      lastWifiTry = now;
      Serial.println("[BOX] Wi-Fi connecting...");
      WiFi.disconnect();
      WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
    }
    return;
  }
  if (qCount == 0 || (long)(now - lastAttempt) < 0) return;   // lastAttempt = next allowed time
  if (SerialBT.available()) return;      // a remote packet is arriving: handle it first

  // HTTPS needs more RAM than is free while the Bluetooth stack is running.
  // Switch Bluetooth off for the upload, then bring it back. The remote
  // reconnects on its own and retries any press made in the meantime.
  Serial.printf("[BOX] pausing Bluetooth for upload (free heap %u)\n", (unsigned)ESP.getFreeHeap());
  SerialBT.end();
  btAuthorized = false;
  delay(200);
  Serial.printf("[BOX] heap with Bluetooth off: %u\n", (unsigned)ESP.getFreeHeap());

  bool allSent = true;
  while (qCount > 0) {
    if (!postAlert(queueBuf[qHead])) { allSent = false; break; }
    qHead = (qHead + 1) % QUEUE_SIZE;
    qCount--;
  }

  SerialBT.register_callback(btEvent);
  if (SerialBT.begin(BOX_BT_NAME)) Serial.println("[BOX] Bluetooth back on");
  else Serial.println("[BOX] Bluetooth restart FAILED");

  // After a failure wait longer so Bluetooth isn't repeatedly taken down
  lastAttempt = allSent ? millis() : millis() + 12000;
}

#define PIN_STATUS_LED 2     // -1 disables

// ======================= Protocol (same on both sides) ===================
#define PKT_MAGIC  0xA5
#define ACK_MAGIC  0x5A

// Packet: [MAGIC][button][seq][checksum]   checksum = MAGIC ^ button ^ seq
// ACK:    [ACK_MAGIC][seq][button]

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

uint32_t msgCounter = 0;      // message number; retries reuse the same one
uint8_t  lastSeq = 0;
uint8_t  lastButton = 0;
uint32_t lastMsg = 0;
bool     haveLast = false;

void blink() {
  if (PIN_STATUS_LED < 0) return;
  digitalWrite(PIN_STATUS_LED, HIGH); delay(60); digitalWrite(PIN_STATUS_LED, LOW);
}

void sendAck(uint8_t seq, uint8_t button) {
  uint8_t ack[3] = { ACK_MAGIC, seq, button };
  SerialBT.write(ack, sizeof(ack));
  SerialBT.flush();
}

void setup() {
  Serial.begin(115200);
  delay(300);
  if (PIN_STATUS_LED >= 0) pinMode(PIN_STATUS_LED, OUTPUT);

  // We only use Bluetooth Classic: give the unused BLE memory back so the
  // HTTPS (TLS) upload has enough heap. Must run before SerialBT.begin().
  esp_bt_controller_mem_release(ESP_BT_MODE_BLE);
  Serial.printf("[BOX] free heap at start: %u bytes\n", (unsigned)ESP.getFreeHeap());

  SerialBT.register_callback(btEvent);         // checks who connects (MAC allow-list)
  if (!SerialBT.begin(BOX_BT_NAME)) {          // slave: waits for the remote
    Serial.println("[BOX] Bluetooth init FAILED");
    while (true) delay(1000);
  }
  Serial.printf("[BOX] Bluetooth ready as \"%s\"  (free heap %u bytes)\n",
                BOX_BT_NAME, (unsigned)ESP.getFreeHeap());

  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  Serial.printf("[BOX] Wi-Fi connecting to \"%s\"\n", WIFI_SSID);

  GPSSerial.begin(GPS_BAUD, SERIAL_8N1, GPS_RX_PIN, GPS_TX_PIN);
  Serial.println("[BOX] GPS started (waiting for fix, can take 1-5 min outdoors)");

  // Print this board's Bluetooth MAC: copy it into BOX_MAC in remote_transmitter.ino
  uint8_t mac[6];
  esp_read_mac(mac, ESP_MAC_BT);
  Serial.printf("[BOX] Bluetooth MAC: %02X:%02X:%02X:%02X:%02X:%02X\n",
                mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]);
  Serial.printf("[BOX] For the remote use: {0x%02X, 0x%02X, 0x%02X, 0x%02X, 0x%02X, 0x%02X}\n",
                mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]);
}

void loop() {
  // Feed GPS characters continuously
  while (GPSSerial.available()) gps.encode(GPSSerial.read());

  networkService();      // Wi-Fi reconnect + upload queued alerts

  // Kick out any device that is not the allowed remote, and ignore its data
  if (btRejectPending) {
    btRejectPending = false;
    SerialBT.disconnect();
  }
  if (SerialBT.hasClient() && !btAuthorized) {
    while (SerialBT.available()) SerialBT.read();
    return;
  }

  // Need a full 4-byte packet; resync on the magic byte
  if (SerialBT.available() >= 1 && SerialBT.peek() != PKT_MAGIC) {
    SerialBT.read();
    return;
  }
  if (SerialBT.available() < 4) return;

  uint8_t magic  = SerialBT.read();
  uint8_t button = SerialBT.read();
  uint8_t seq    = SerialBT.read();
  uint8_t sum    = SerialBT.read();

  if (magic != PKT_MAGIC || sum != (uint8_t)(magic ^ button ^ seq)) return;  // corrupt
  const char* code = eventCode(button);
  if (!code) return;

  sendAck(seq, button);

  // Duplicate (remote retried because an ACK was lost): ACK again, don't re-report
  if (haveLast && seq == lastSeq && button == lastButton) return;

  haveLast = true;
  lastSeq = seq;
  lastButton = button;
  lastMsg = ++msgCounter;

  // BOX|id|msg|event|age|mains|outage|lat|lon|live|batt
  bool live = gpsLive();
  Serial.printf("BOX|%s|%lu|%s|0|%d|0|%.6f|%.6f|%d|%d\n",
                BOX_ID, (unsigned long)lastMsg, code,
                BOX_MAINS, lastLat, lastLon, live ? 1 : 0, BOX_BATT_PCT);

  // Queue for upload to the backend (sent when Wi-Fi is up)
  enqueueAlert({ lastMsg, code[0], lastLat, lastLon, live, millis() });
  blink();
}
