/*
  GPS MODULE TEST  (ESP32 + NEO-6M / 7M / 8M)
  -------------------------------------------
  Standalone test, separate from the main box sketch.

  Wiring:
    GPS TX  -> ESP32 GPIO16 (RX2)
    GPS RX  -> ESP32 GPIO17 (TX2)
    GPS VCC -> 3V3,  GPS GND -> GND

  Open Serial Monitor at 115200 baud.
  Library: "TinyGPSPlus" by Mikal Hart.

  What you should see:
    - Raw NMEA lines ($GPGGA, $GPRMC ...) = wiring and baud are OK.
    - Status line every 2 s: satellites, fix, lat/lon, etc.
    - "NO DATA" warning = TX/RX swapped, wrong pins, or no power.
*/

#include <TinyGPS++.h>

#define GPS_RX_PIN  16     // ESP32 RX2  <- GPS TX
#define GPS_TX_PIN  17     // ESP32 TX2  -> GPS RX
#define GPS_BAUD    9600

#define SHOW_RAW_NMEA  false   // true = print every raw sentence (very spammy)

HardwareSerial GPSSerial(2);
TinyGPSPlus gps;

// Satellites the module can SEE (even before it has a fix), from the GSV sentence
TinyGPSCustom gpSatsInView(gps, "GPGSV", 3);
TinyGPSCustom gnSatsInView(gps, "GNGSV", 3);

unsigned long lastReport = 0;

void setup() {
  Serial.begin(115200);
  delay(300);
  GPSSerial.begin(GPS_BAUD, SERIAL_8N1, GPS_RX_PIN, GPS_TX_PIN);
  Serial.println("\n[GPS TEST] started. Place the antenna near a window or outdoors.");
  Serial.println("[GPS TEST] First fix can take 1-5 minutes (cold start).");
}

void loop() {
  while (GPSSerial.available()) {
    char c = GPSSerial.read();
    if (SHOW_RAW_NMEA) Serial.write(c);
    gps.encode(c);
  }

  if (millis() - lastReport < 3000) return;
  lastReport = millis();

  Serial.println("------------------------------------");

  if (gps.charsProcessed() < 10) {
    Serial.println("NO DATA from GPS. Check: TX/RX crossed, pins 16/17, power, baud 9600.");
    return;
  }

  Serial.printf("Characters : %lu   Good sentences: %lu   Failed checksums: %lu\n",
                (unsigned long)gps.charsProcessed(),
                (unsigned long)gps.passedChecksum(),
                (unsigned long)gps.failedChecksum());
  Serial.printf("Sats used  : %s   Sats in view: %s   (need 4+ used for a fix)\n",
                gps.satellites.isValid() ? String(gps.satellites.value()).c_str() : "0",
                gpSatsInView.isValid() ? gpSatsInView.value()
                : (gnSatsInView.isValid() ? gnSatsInView.value() : "?"));

  if (gps.location.isValid()) {
    Serial.println("FIX        : YES");
    Serial.printf("Latitude   : %.6f\n", gps.location.lat());
    Serial.printf("Longitude  : %.6f\n", gps.location.lng());
    Serial.printf("Fix age    : %lu ms\n", (unsigned long)gps.location.age());
    if (gps.altitude.isValid()) Serial.printf("Altitude   : %.1f m\n", gps.altitude.meters());
    if (gps.hdop.isValid())     Serial.printf("HDOP       : %.2f (lower is better)\n", gps.hdop.hdop());
    if (gps.date.isValid() && gps.time.isValid())
      Serial.printf("UTC        : %04d-%02d-%02d %02d:%02d:%02d\n",
                    gps.date.year(), gps.date.month(), gps.date.day(),
                    gps.time.hour(), gps.time.minute(), gps.time.second());
    Serial.printf("Map        : https://maps.google.com/?q=%.6f,%.6f\n",
                  gps.location.lat(), gps.location.lng());
  } else {
    Serial.println("FIX        : NO (searching for satellites...)");
  }
}
