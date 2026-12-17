/*
  REMOTE TRANSMITTER  (ESP32 38-pin, built-in Bluetooth Classic / SPP)
  --------------------------------------------------------------------
  Sends one packet per button press over the ESP32's on-board Bluetooth
  to the main box and waits for an ACK. Retries (reconnecting if needed)
  when no ACK arrives. No external radio module is required.

  Uses the "BluetoothSerial" library bundled with the ESP32 Arduino core.
  Board: any classic ESP32 (ESP32-S3 / C3 have NO Bluetooth Classic).
  Partition scheme: choose one with enough app space (e.g. "Huge APP")
  if the sketch does not fit, since Bluetooth stack is large.
*/

#include <BluetoothSerial.h>
#include <esp_system.h>
#include <esp_mac.h>        // esp_read_mac / ESP_MAC_BT

#if !defined(CONFIG_BT_ENABLED) || !defined(CONFIG_BLUEDROID_ENABLED)
#error Bluetooth is not enabled. Select a classic ESP32 board.
#endif

// ======================= Bluetooth =========================
// Name of the main box (must match BOX_BT_NAME in main_box_receiver.ino)
#define BOX_BT_NAME     "VortexBox"
#define REMOTE_BT_NAME  "VortexRemote"
#define CONNECT_TIMEOUT_MS 10000

// Bluetooth MAC of the main box. Flash main_box_receiver first, open its
// Serial Monitor, and copy the line "For the remote use: {...}" here.
// Left as zeros it falls back to connecting by name (unreliable).
uint8_t BOX_MAC[6] = {0x38, 0x3E, 0x51, 0x6F, 0xFA, 0xB6};   // main box 38:3E:51:6F:FA:B6

BluetoothSerial SerialBT;

// ======================= buttons ===========================
// Each button connects its GPIO to GND when pressed
// (internal pull-ups used). Avoid GPIO 34-39 (no internal pull-up).
#define PIN_BTN_VENTILATOR  13
#define PIN_BTN_DIALYSIS    25
#define PIN_BTN_OXYGEN      27
#define PIN_BTN_WHEELCHAIR  32
#define PIN_BTN_CANCEL      33
#define PIN_BTN_EVACUATE     4

// Status LED (on-board LED on most 38-pin boards; set to -1 to disable)
#define PIN_STATUS_LED       2

// Active buzzer: + leg to GPIO 21, other leg to GND (-1 disables)
#define PIN_BUZZER          21

// ======================= Protocol (same on both sides) ===================
#define PKT_MAGIC  0xA5   // data packet marker
#define ACK_MAGIC  0x5A   // acknowledgement marker

enum ButtonId : uint8_t {
  BTN_VENTILATOR = 1,
  BTN_DIALYSIS   = 2,
  BTN_OXYGEN     = 3,
  BTN_WHEELCHAIR = 4,
  BTN_CANCEL     = 5,
  BTN_EVACUATE   = 6
};

// Packet: [MAGIC][button][seq][checksum]   checksum = MAGIC ^ button ^ seq
// ACK:    [ACK_MAGIC][seq][button]

#define MAX_RETRIES    5
#define ACK_TIMEOUT_MS 1200
#define DEBOUNCE_MS    40

struct Button {
  uint8_t pin;
  uint8_t id;
  const char* name;
  bool lastReading;
  bool stableState;
  unsigned long lastChange;
};

Button buttons[] = {
  { PIN_BTN_VENTILATOR, BTN_VENTILATOR, "VENTILATOR",         true, true, 0 },
  { PIN_BTN_DIALYSIS,   BTN_DIALYSIS,   "DIALYSIS",           true, true, 0 },
  { PIN_BTN_OXYGEN,     BTN_OXYGEN,     "OXYGEN CYLINDER",    true, true, 0 },
  { PIN_BTN_WHEELCHAIR, BTN_WHEELCHAIR, "WHEELCHAIR PATIENT", true, true, 0 },
  { PIN_BTN_CANCEL,     BTN_CANCEL,     "CANCEL",             true, true, 0 },
  { PIN_BTN_EVACUATE,   BTN_EVACUATE,   "EVACUATE",           true, true, 0 },
};
const int NUM_BUTTONS = sizeof(buttons) / sizeof(buttons[0]);

uint8_t seqCounter = 0;

// Buzzer rings for 500 ms on ANY button press
void ringBuzzer() {
  if (PIN_BUZZER < 0) return;
  digitalWrite(PIN_BUZZER, HIGH);
  delay(500);
  digitalWrite(PIN_BUZZER, LOW);
}

void setLed(bool on) {
  if (PIN_STATUS_LED >= 0) digitalWrite(PIN_STATUS_LED, on ? HIGH : LOW);
}

// Make sure the link to the main box is up. Returns true if connected.
bool ensureConnected() {
  if (SerialBT.connected()) return true;
  bool haveMac = false;
  for (int i = 0; i < 6; i++) if (BOX_MAC[i]) haveMac = true;

  // Try the MAC first (no scan). If that fails, fall back to the name once.
  for (int method = (haveMac ? 0 : 1); method < 2 && !SerialBT.connected(); method++) {
    SerialBT.disconnect();                     // clear any half-open state
    delay(100);
    if (method == 0) {
      Serial.println("[REMOTE] connecting by MAC address ...");
      SerialBT.connect(BOX_MAC);
    } else {
      Serial.printf("[REMOTE] connecting to \"%s\" by name ...\n", BOX_BT_NAME);
      SerialBT.connect(BOX_BT_NAME);
    }
    unsigned long start = millis();
    while (!SerialBT.connected() && millis() - start < CONNECT_TIMEOUT_MS) delay(50);
  }
  if (SerialBT.connected()) Serial.println("[REMOTE] Bluetooth link up");
  else Serial.println("[REMOTE] connect failed (is the main box powered and in range?)");
  return SerialBT.connected();
}

// Send packet and wait for matching ACK. Returns true if acknowledged.
bool sendWithAck(uint8_t buttonId) {
  uint8_t seq = ++seqCounter;

  for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
    if (!ensureConnected()) {
      Serial.printf("  no link (attempt %d/%d)\n", attempt, MAX_RETRIES);
      delay(random(50, 250));
      continue;
    }

    while (SerialBT.available()) SerialBT.read();   // flush stale bytes

    uint8_t pkt[4] = { PKT_MAGIC, buttonId, seq, (uint8_t)(PKT_MAGIC ^ buttonId ^ seq) };
    SerialBT.write(pkt, sizeof(pkt));
    SerialBT.flush();

    // Wait for the 3-byte ACK, resyncing on the ACK magic byte
    unsigned long start = millis();
    while (millis() - start < ACK_TIMEOUT_MS) {
      if (SerialBT.available() >= 3 && SerialBT.peek() != ACK_MAGIC) {
        SerialBT.read();                              // drop garbage byte
        continue;
      }
      if (SerialBT.available() >= 3) {
        uint8_t m = SerialBT.read();
        uint8_t s = SerialBT.read();
        uint8_t b = SerialBT.read();
        if (m == ACK_MAGIC && s == seq && b == buttonId) return true;
      }
      delay(2);
    }
    Serial.printf("  no ACK (attempt %d/%d)\n", attempt, MAX_RETRIES);
    delay(random(50, 250));         // random back-off
  }
  return false;
}

void setup() {
  Serial.begin(115200);
  delay(300);
  Serial.println("\n[REMOTE] starting");

  if (PIN_STATUS_LED >= 0) pinMode(PIN_STATUS_LED, OUTPUT);
  if (PIN_BUZZER >= 0) pinMode(PIN_BUZZER, OUTPUT);
  for (int i = 0; i < NUM_BUTTONS; i++) pinMode(buttons[i].pin, INPUT_PULLUP);

  // true = act as Bluetooth master (initiates the connection to the box)
  if (!SerialBT.begin(REMOTE_BT_NAME, true)) {
    Serial.println("[REMOTE] Bluetooth init FAILED");
    while (true) { setLed(true); delay(150); setLed(false); delay(150); }
  }

  // Print this remote's Bluetooth MAC: put it in ALLOWED_REMOTE_MAC in main_box_receiver.ino
  uint8_t mac[6];
  esp_read_mac(mac, ESP_MAC_BT);
  Serial.printf("[REMOTE] My Bluetooth MAC: %02X:%02X:%02X:%02X:%02X:%02X\n",
                mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]);
  Serial.printf("[REMOTE] For the box use: {0x%02X, 0x%02X, 0x%02X, 0x%02X, 0x%02X, 0x%02X}\n",
                mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]);

  Serial.println("[REMOTE] Bluetooth ready. Press a button.");
  ensureConnected();                 // optional early connect; retried on press
}

void loop() {
  unsigned long now = millis();

  // Keep the link up in the background so a press is delivered instantly
  static unsigned long lastLinkCheck = 0;
  if (!SerialBT.connected() && now - lastLinkCheck > 5000) {
    ensureConnected();
    lastLinkCheck = millis();
  }

  for (int i = 0; i < NUM_BUTTONS; i++) {
    Button &b = buttons[i];
    bool reading = digitalRead(b.pin);   // LOW = pressed

    if (reading != b.lastReading) {
      b.lastReading = reading;
      b.lastChange = now;
    }
    if ((now - b.lastChange) > DEBOUNCE_MS && reading != b.stableState) {
      b.stableState = reading;
      if (b.stableState == LOW) {        // new press
        Serial.printf("[REMOTE] pressed: %s\n", b.name);
        setLed(true);
        ringBuzzer();                    // rings on every button press
        bool ok = sendWithAck(b.id);
        Serial.println(ok ? "[REMOTE] delivered (ACK received)"
                          : "[REMOTE] FAILED: no ACK from main box");
        setLed(false);
        if (!ok) {                       // 3 quick blinks = failure
          for (int k = 0; k < 3; k++) { setLed(true); delay(100); setLed(false); delay(100); }
        }
      }
    }
  }
}
