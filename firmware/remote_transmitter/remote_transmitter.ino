/*
  REMOTE TRANSMITTER  (ESP32 38-pin + LoRa module)
  -------------------------------------------------
  Sends one LoRa packet per button press and waits for an ACK from the
  main box. Retries if no ACK arrives.

  Library required (Arduino Library Manager): "LoRa" by Sandeep Mistry
  (works with SX1276/SX1278 modules, e.g. RFM95, Ra-02).
  >>> If your module is different (SX126x, LLCC68, E22...), this library
  >>> will NOT work: replace the LoRa calls with your module's library.

  Pins and radio settings are assigned below. Assumes an SX1278/SX1276 LoRa
  module (e.g. Ra-02 / RFM95) wired to the ESP32 default VSPI pins.
*/

#include <SPI.h>
#include <LoRa.h>

// ======================= LoRa module =======================
// LoRa module wiring (ESP32 GPIO -> module pin)
#define LORA_SCK    18
#define LORA_MISO   19
#define LORA_MOSI   23
#define LORA_SS      5   // chip select (NSS)
#define LORA_RST    14   // reset
#define LORA_DIO0   26   // DIO0 / IRQ

// Radio settings. MUST be identical on both boards.
#define LORA_FREQ_HZ   433E6   // 433E6 for a 433 MHz module (match your module's label and local rules)
#define LORA_SF        9       // spreading factor 6..12
#define LORA_BW_HZ     125E3   // bandwidth
#define LORA_CR_DENOM  5       // coding rate 4/5 .. 4/8
#define LORA_SYNCWORD  0x42    // private network ID (avoid 0x34, used by LoRaWAN)
#define LORA_TX_POWER  17      // dBm, 2..20; check legal limit

// ======================= buttons ===========================
// Each button connects its GPIO to GND when pressed
// (internal pull-ups used). Avoid GPIO 34-39 (no internal pull-up) and
// pins used above.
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

// Send packet and wait for matching ACK. Returns true if acknowledged.
bool sendWithAck(uint8_t buttonId) {
  uint8_t seq = ++seqCounter;

  for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
    LoRa.beginPacket();
    LoRa.write(PKT_MAGIC);
    LoRa.write(buttonId);
    LoRa.write(seq);
    LoRa.write((uint8_t)(PKT_MAGIC ^ buttonId ^ seq));
    LoRa.endPacket();               // blocks until sent

    LoRa.receive();                 // listen for ACK
    unsigned long start = millis();
    while (millis() - start < ACK_TIMEOUT_MS) {
      int size = LoRa.parsePacket();
      if (size == 3) {
        uint8_t m = LoRa.read();
        uint8_t s = LoRa.read();
        uint8_t b = LoRa.read();
        if (m == ACK_MAGIC && s == seq && b == buttonId) {
          LoRa.idle();
          return true;
        }
      } else {
        while (LoRa.available()) LoRa.read();   // discard unexpected data
      }
      delay(2);
    }
    Serial.printf("  no ACK (attempt %d/%d)\n", attempt, MAX_RETRIES);
    delay(random(50, 250));         // random back-off
  }
  LoRa.idle();
  return false;
}

void setup() {
  Serial.begin(115200);
  delay(300);
  Serial.println("\n[REMOTE] starting");

  if (PIN_STATUS_LED >= 0) pinMode(PIN_STATUS_LED, OUTPUT);
  if (PIN_BUZZER >= 0) pinMode(PIN_BUZZER, OUTPUT);
  for (int i = 0; i < NUM_BUTTONS; i++) pinMode(buttons[i].pin, INPUT_PULLUP);

  SPI.begin(LORA_SCK, LORA_MISO, LORA_MOSI, LORA_SS);
  LoRa.setPins(LORA_SS, LORA_RST, LORA_DIO0);

  if (!LoRa.begin(LORA_FREQ_HZ)) {
    Serial.println("[REMOTE] LoRa init FAILED - check wiring/pins/frequency");
    while (true) { setLed(true); delay(150); setLed(false); delay(150); }
  }
  LoRa.setSpreadingFactor(LORA_SF);
  LoRa.setSignalBandwidth(LORA_BW_HZ);
  LoRa.setCodingRate4(LORA_CR_DENOM);
  LoRa.setSyncWord(LORA_SYNCWORD);
  LoRa.setTxPower(LORA_TX_POWER);
  LoRa.enableCrc();

  Serial.println("[REMOTE] LoRa ready. Press a button.");
}

void loop() {
  unsigned long now = millis();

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
