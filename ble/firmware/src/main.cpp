// LevelGuage BLE firmware: MPU6050 angles over Bluetooth LE.
// Protocol: see ../../PROTOCOL.md
#include <Adafruit_MPU6050.h>
#include <Adafruit_Sensor.h>
#include <NimBLEDevice.h>
#include <Preferences.h>
#include <Wire.h>

#if __has_include("passkey.h")
#include "passkey.h"
#else
#error "Create include/passkey.h from include/passkey.h.example and choose a 6-digit passkey"
#endif
static_assert(BLE_PASSKEY >= 100000 && BLE_PASSKEY <= 999999, "BLE_PASSKEY must be 6 digits");

#define SERVICE_UUID "8049a5e9-c276-46f4-aa35-135125375f5f"
#define ANGLES_UUID  "4fd818f1-7bc1-48b6-8ed8-e88b4ec88467"
#define CONFIG_UUID  "ddd32991-d620-4b2a-a727-7bacbb48c976"
#define COMMAND_UUID "8b135ebc-3fb6-4319-9765-e1f87c5be80a"

constexpr uint32_t SAMPLE_INTERVAL_MS = 200;  // 5 Hz
constexpr uint8_t CMD_ZERO_NOW = 0x01;
constexpr uint8_t CMD_CLEAR_ZERO = 0x02;

// Wire format of the config characteristic (little-endian, ESP32 is LE).
struct __attribute__((packed)) Config {
  uint16_t rollZone;    // centidegrees
  uint16_t pitchZone;   // centidegrees
  uint16_t wheelbase;   // cm
  uint16_t drawbar;     // cm
};

Adafruit_MPU6050 mpu;
Preferences prefs;
Config config = {50, 50, 237, 400};
float rollOffset = 0, pitchOffset = 0;  // degrees
bool mpuOk = false;

NimBLECharacteristic *anglesChar, *configChar;

// Raw (uncorrected) angles in degrees. Returns false if the sensor read fails.
bool readRaw(float &roll, float &pitch) {
  if (!mpuOk) return false;
  sensors_event_t a, g, t;
  if (!mpu.getEvent(&a, &g, &t)) return false;
  roll = atan2(a.acceleration.y, a.acceleration.z) * 180.0 / PI;
  pitch = atan2(-a.acceleration.x,
                sqrt(a.acceleration.y * a.acceleration.y + a.acceleration.z * a.acceleration.z)) *
          180.0 / PI;
  return true;
}

void saveConfig() { prefs.putBytes("config", &config, sizeof(config)); }
void saveOffsets() {
  prefs.putFloat("rollOff", rollOffset);
  prefs.putFloat("pitchOff", pitchOffset);
}

class ConfigCallbacks : public NimBLECharacteristicCallbacks {
  void onWrite(NimBLECharacteristic *c, NimBLEConnInfo &) override {
    NimBLEAttValue v = c->getValue();
    if (v.size() != sizeof(Config)) return;  // ignore malformed writes
    Config n;
    memcpy(&n, v.data(), sizeof(n));
    // Sanity limits: zones up to 10 deg, lengths up to 20 m.
    if (n.rollZone > 1000 || n.pitchZone > 1000 || n.wheelbase > 2000 || n.drawbar > 2000) {
      c->setValue((uint8_t *)&config, sizeof(config));  // revert to stored value
      return;
    }
    config = n;
    saveConfig();
  }
};

class CommandCallbacks : public NimBLECharacteristicCallbacks {
  void onWrite(NimBLECharacteristic *c, NimBLEConnInfo &) override {
    NimBLEAttValue v = c->getValue();
    if (v.size() != 1) return;
    float r, p;
    switch (v.data()[0]) {
      case CMD_ZERO_NOW:
        if (readRaw(r, p)) {
          rollOffset = r;
          pitchOffset = p;
          saveOffsets();
        }
        break;
      case CMD_CLEAR_ZERO:
        rollOffset = pitchOffset = 0;
        saveOffsets();
        break;
    }
  }
};

class ServerCallbacks : public NimBLEServerCallbacks {
  void onConnect(NimBLEServer *, NimBLEConnInfo &info) override {
    Serial.printf("Client connected: %s\n", info.getAddress().toString().c_str());
  }
  // Pairing finished. Anything that did not end up encrypted and authenticated (passkey
  // entered) is dropped, so nothing is exposed over an unsecured link.
  void onAuthenticationComplete(NimBLEConnInfo &info) override {
    if (!info.isEncrypted() || !info.isAuthenticated()) {
      Serial.println("Pairing failed, disconnecting");
      NimBLEDevice::getServer()->disconnect(info.getConnHandle());
    } else {
      Serial.println("Paired and encrypted");
    }
  }
  void onDisconnect(NimBLEServer *, NimBLEConnInfo &, int reason) override {
    Serial.printf("Client disconnected (reason %d)\n", reason);
    NimBLEDevice::startAdvertising();  // allow reconnect
  }
};

void setup() {
  Serial.begin(115200);

  prefs.begin("levelguage", false);
  prefs.getBytes("config", &config, sizeof(config));  // keeps defaults if absent
  rollOffset = prefs.getFloat("rollOff", 0);
  pitchOffset = prefs.getFloat("pitchOff", 0);

  Wire.begin();
  if (mpu.begin()) {
    mpuOk = true;
    mpu.setAccelerometerRange(MPU6050_RANGE_16_G);
    mpu.setFilterBandwidth(MPU6050_BAND_5_HZ);
  } else {
    // Keep running so the app can still connect; angles read as 0 and the
    // problem shows in the serial log.
    Serial.println("MPU6050 not found");
  }

  NimBLEDevice::init("LevelGuage");
  // Bonding + man-in-the-middle protection + LE Secure Connections. The device only
  // "displays" a fixed passkey, so the phone asks the user to type it in.
  NimBLEDevice::setSecurityAuth(true, true, true);
  NimBLEDevice::setSecurityIOCap(BLE_HS_IO_DISPLAY_ONLY);
  NimBLEDevice::setSecurityPasskey(BLE_PASSKEY);
  NimBLEServer *server = NimBLEDevice::createServer();
  server->setCallbacks(new ServerCallbacks());
  NimBLEService *svc = server->createService(SERVICE_UUID);

  // *_AUTHEN: the link must be encrypted with an authenticated (passkey) bond, else the
  // phone is told "insufficient authentication" and Android starts pairing.
  anglesChar = svc->createCharacteristic(
      ANGLES_UUID, NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::READ_AUTHEN | NIMBLE_PROPERTY::NOTIFY);
  configChar = svc->createCharacteristic(
      CONFIG_UUID, NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::READ_AUTHEN | NIMBLE_PROPERTY::WRITE |
                       NIMBLE_PROPERTY::WRITE_AUTHEN);
  configChar->setCallbacks(new ConfigCallbacks());
  configChar->setValue((uint8_t *)&config, sizeof(config));
  NimBLECharacteristic *cmd = svc->createCharacteristic(
      COMMAND_UUID, NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_AUTHEN);
  cmd->setCallbacks(new CommandCallbacks());

  NimBLEAdvertising *adv = NimBLEDevice::getAdvertising();
  adv->addServiceUUID(SERVICE_UUID);
  adv->setName("LevelGuage");
  adv->start();
  Serial.println("Advertising as LevelGuage");
}

void loop() {
  static uint32_t last = 0;
  if (millis() - last < SAMPLE_INTERVAL_MS) return;
  last = millis();

  float r = 0, p = 0;
  if (readRaw(r, p)) {
    int16_t out[2] = {(int16_t)lroundf((r - rollOffset) * 100.0f),
                      (int16_t)lroundf((p - pitchOffset) * 100.0f)};
    anglesChar->setValue((uint8_t *)out, sizeof(out));
    anglesChar->notify();  // no-op when nobody is subscribed
  }
}
