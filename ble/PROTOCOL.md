# LevelGuage BLE protocol (v1)

The ESP32 advertises as `LevelGuage` and exposes one GATT service. All
multi-byte values are **little-endian**. Angles are in **centidegrees**
(0.01°), so `-123` means -1.23°.

| Item | UUID | Properties | Payload |
|---|---|---|---|
| Service | `8049a5e9-c276-46f4-aa35-135125375f5f` | | |
| Angles | `4fd818f1-7bc1-48b6-8ed8-e88b4ec88467` | read, notify | `int16 roll, int16 pitch` (4 bytes) |
| Config | `ddd32991-d620-4b2a-a727-7bacbb48c976` | read, write | `uint16 rollZone, uint16 pitchZone, uint16 wheelbase, uint16 drawbar` (8 bytes) |
| Command | `8b135ebc-3fb6-4319-9765-e1f87c5be80a` | write | `uint8 opcode` (1 byte) |

## Angles
Already corrected by the stored zero offsets. Sent at 5 Hz while a client is
subscribed. The signs are whatever the MPU6050 axes give when mounted (same
maths as the old web firmware). Which direction means "raise left" depends on
how the board is mounted, so the app should have a sign flip setting, to be
confirmed on the van.

## Config
Stored in the ESP32's flash. Units: zones in centidegrees (50 = ±0.50°),
wheelbase and drawbar in centimetres. The phone app reads this on connect and
writes the whole 8-byte record to change it. A write of the wrong length is
ignored.

## Command opcodes
| Opcode | Meaning |
|---|---|
| `0x01` | Zero now: current roll/pitch become 0 (device must be level) |
| `0x02` | Clear zero offsets |

## Security
All three characteristics require an **encrypted, authenticated** link. The device uses LE Secure Connections
with bonding and MITM protection, and a fixed 6-digit **passkey** that the user types on the phone
(device I/O capability: display only). Without a bond, reads and writes fail with ATT error 5
(insufficient authentication) or 15 (insufficient encryption). The device disconnects any central whose
pairing does not end encrypted and authenticated.

The central should pair **before** discovering services (the Android app calls `createBond()` right after
connecting if the device is not bonded). Reads and writes are enforced by the device. Whether the stack
also refuses an unbonded central's notification subscription has not been tested, so do not rely on notifications
being private.

The passkey is set at build time (`firmware/include/passkey.h`, not in git). It protects against casual or
accidental access, not a determined attacker who can watch the pairing: a static passkey is the same for
every pairing, so anyone who learns it can pair. Keep it private, and change it and reflash if it leaks.
