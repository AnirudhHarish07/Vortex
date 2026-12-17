/*
  MAIN-BOX RECEIVER  (ESP32 38-pin + LoRa module)
  ------------------------------------------------
  Receives button packets from the remote, validates them, replies with an
  ACK, and updates the alert state. Output actions (buzzer, relay, display)
  are left as clearly marked hooks.

  Library required (Arduino Library Manager): "LoRa" by Sandeep Mistry
  (SX1276/SX1278 modules). Different module => use its own library.

  Pins and radio settings are assigned below. Assumes an SX1278/SX1276 LoRa
  module (e.g. Ra-02 / RFM95) wired to the ESP32 default VSPI pins.
*/

#include <SPI.h>
#include <LoRa.h>

// ======================= LoRa module =======================
#define LORA_SCK    18
#define LORA_MISO   19
#define LORA_MOSI   23
#define LORA_SS      5
#define LORA_RST    14
#define LORA_DIO0   26

// Radio settings: MUST match the remote exactly.
#define LORA_FREQ_HZ   433E6
#define LORA_SF        9
#define LORA_BW_HZ     125E3
#define LORA_CR_DENOM  5
#define LORA_SYNCWORD  0x42
#define LORA_TX_POWER  17

// Optional outputs on the main box (-1 = unused)
#define PIN_BUZZER        -1
#define PIN_STATUS_LED     2

// ======================= Protocol (same on both sides) ===================
#define PKT_MAGIC  0xA5
#define ACK_MAGIC  0x5A

enum ButtonId : uint8_t {
  BTN_VENTILATOR = 1,
  BTN_DIALYSIS   = 2,
  BTN_OXYGEN     = 3,
  BTN_WHEELCHAIR = 4,
  BTN_CANCEL     = 5,
  BTN_EVACUATE   = 6
};

// Alert state held by the main box
bool alertVentilator = false;
bool alertDialysis   = false;
bool alertOxygen     = false;
bool alertWheelchair = false;
bool alertEvacuate   = false;

uint8_t lastSeq = 0;
bool    haveSeq = false;

const char* buttonName(uint8_t id) {
  switch (id) {
    case BTN_VENTILATOR: return "VENTILATOR";
    case BTN_DIALYSIS:   return "DIALYSIS";
    case BTN_OXYGEN:     return "OXYGEN CYLINDER";
    case BTN_WHEELCHAIR: return "WHEELCHAIR PATIENT";
    case BTN_CANCEL:     return "CANCEL";
    case BTN_EVACUATE:   return "EVACUATE";
    default:             return "UNKNOWN";
  }
}

void printStatus() {
  Serial.println("---- ALERT STATUS ----");
  Serial.printf("Ventilator : %s\n", alertVentilator ? "ACTIVE" : "-");
  Serial.printf("Dialysis   : %s\n", alertDialysis   ? "ACTIVE" : "-");
  Serial.printf("Oxygen     : %s\n", alertOxygen     ? "ACTIVE" : "-");
  Serial.printf("Wheelchair : %s\n", alertWheelchair ? "ACTIVE" : "-");
  Serial.printf("EVACUATE   : %s\n", alertEvacuate   ? "ACTIVE" : "-");
  Serial.println("----------------------");
}

// Hook: drive your real outputs here (buzzer, relays, display, MQTT...)
void updateOutputs() {
  bool any = alertVentilator || alertDialysis || alertOxygen ||
             alertWheelchair || alertEvacuate;
  if (PIN_STATUS_LED >= 0) digitalWrite(PIN_STATUS_LED, any ? HIGH : LOW);
  if (PIN_BUZZER >= 0)     digitalWrite(PIN_BUZZER, alertEvacuate ? HIGH : LOW);
  // add your own actions here
}

void handleButton(uint8_t id) {
  switch (id) {
    case BTN_VENTILATOR: alertVentilator = true; break;
    case BTN_DIALYSIS:   alertDialysis   = true; break;
    case BTN_OXYGEN:     alertOxygen     = true; break;
    case BTN_WHEELCHAIR: alertWheelchair = true; break;
    case BTN_EVACUATE:   alertEvacuate   = true; break;
    case BTN_CANCEL:     // clears everything
      alertVentilator = alertDialysis = alertOxygen = false;
      alertWheelchair = alertEvacuate = false;
      break;
  }
  updateOutputs();
  printStatus();
}

void sendAck(uint8_t seq, uint8_t buttonId) {
  delay(30);   // let the remote switch to receive mode
  LoRa.beginPacket();
  LoRa.write(ACK_MAGIC);
  LoRa.write(seq);
  LoRa.write(buttonId);
  LoRa.endPacket();
}

void setup() {
  Serial.begin(115200);
  delay(300);
  Serial.println("\n[MAIN BOX] starting");

  if (PIN_STATUS_LED >= 0) pinMode(PIN_STATUS_LED, OUTPUT);
  if (PIN_BUZZER >= 0)     pinMode(PIN_BUZZER, OUTPUT);

  SPI.begin(LORA_SCK, LORA_MISO, LORA_MOSI, LORA_SS);
  LoRa.setPins(LORA_SS, LORA_RST, LORA_DIO0);

  if (!LoRa.begin(LORA_FREQ_HZ)) {
    Serial.println("[MAIN BOX] LoRa init FAILED - check wiring/pins/frequency");
    while (true) delay(1000);
  }
  LoRa.setSpreadingFactor(LORA_SF);
  LoRa.setSignalBandwidth(LORA_BW_HZ);
  LoRa.setCodingRate4(LORA_CR_DENOM);
  LoRa.setSyncWord(LORA_SYNCWORD);
  LoRa.setTxPower(LORA_TX_POWER);
  LoRa.enableCrc();

  LoRa.receive();
  Serial.println("[MAIN BOX] listening...");
}

void loop() {
  int size = LoRa.parsePacket();
  if (size == 0) return;

  if (size != 4) {                       // wrong length: discard
    while (LoRa.available()) LoRa.read();
    return;
  }

  uint8_t magic = LoRa.read();
  uint8_t btn   = LoRa.read();
  uint8_t seq   = LoRa.read();
  uint8_t csum  = LoRa.read();
  int rssi = LoRa.packetRssi();
  float snr = LoRa.packetSnr();

  if (magic != PKT_MAGIC || csum != (uint8_t)(magic ^ btn ^ seq) ||
      btn < BTN_VENTILATOR || btn > BTN_EVACUATE) {
    Serial.println("[MAIN BOX] invalid packet ignored");
    LoRa.receive();
    return;
  }

  Serial.printf("[MAIN BOX] %s (seq %u, RSSI %d dBm, SNR %.1f)\n",
                buttonName(btn), seq, rssi, snr);

  // Always ACK (the remote may have missed an earlier ACK),
  // but only act once per sequence number (ignore retries).
  bool duplicate = haveSeq && seq == lastSeq;
  sendAck(seq, btn);
  if (!duplicate) {
    lastSeq = seq;
    haveSeq = true;
    handleButton(btn);
  } else {
    Serial.println("[MAIN BOX] duplicate retry, ACK resent only");
  }

  LoRa.receive();                        // back to listening
}
