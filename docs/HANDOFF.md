# Handoff: "Signal Vision" app (working title)

## The idea

A phone app that shows the invisible signals around you, mainly to **find security cameras** near you, and later to map Wi-Fi, Bluetooth, cell and other signals.

It started on a vacation at a remote property. The place had perimeter security (lasers, alarms) and obviously several cameras, but I could only spot one. I wanted something like Google Maps that shows the cameras around me.

The inspiration for the visuals is the braindance editor in Cyberpunk 2077 (the mission "The Information"). You switch between layers (visual, audio, thermal) and signals float over the real scene. The end goal is an AR overlay of real signals on the camera view.

## What already exists (and the gap)

- **Hidden-camera detector apps** (Peek, Glint, CamSafe and many clones) combine Wi-Fi network scans, Bluetooth scans, IR detection, lens-glint detection and a magnetometer. They're built for **indoor room checks** (hotels/Airbnb), are full of weekly subscriptions and clones, and the magnetometer mode mostly gives false positives.
- **Camera maps:** OpenStreetMap has crowdsourced camera locations (`man_made=surveillance`), shown by sites like "Surveillance under Surveillance". DeFlock maps license-plate (ALPR) cameras.
- **Wardriving:** WiGLE maps Wi-Fi networks from GPS-tagged scans.
- **Shodan / Insecam** find internet-exposed cameras, but their locations come from IP addresses, which are only accurate to about the city level. That's useless for finding a camera on a specific property.

**The gap:** nobody combines a **map of known cameras** with **on-the-spot detection outdoors** and a **signal heatmap/AR view**.

## Feature layers

### 1. Camera map
- Pull cameras near the user from OpenStreetMap through the Overpass API (`man_made=surveillance`, plus tags such as `surveillance:type`, `camera:type`, `camera:direction`).
- Optional: an ALPR layer from DeFlock data, if its license and API allow it.
- Let users add cameras they spot. Could submit back to OSM; OSM has its own rules and needs an account.

### 2. On-the-spot detection
- **IR LED detection (best outdoor method at night).** Night-vision LEDs (usually 850 nm) look like purple/white dots to phone sensors. The front camera often has a weaker IR filter. Detect small, bright, steady spots that are low in saturation or purple-tinted in the live camera feed. 940 nm "no-glow" LEDs are much harder to see.
- **Lens glint.** Use the flashlight and look for small, sharp spots that reflect light straight back (the cat's-eye effect). Cycling color filters helps.
- **Wi-Fi scan (Android only).** Match BSSID vendor prefixes (OUI) to camera makers (Hikvision, Dahua, Reolink, TP-Link Tapo, Ezviz, Imou, Xiaomi…) and flag SSIDs that look like cameras. **Big limitation:** a normal scan only sees *access points*. A camera that has joined a router as a client is invisible unless it broadcasts its own AP (common in setup mode and on cheap cameras). Stock Android has no monitor mode.
- **Bluetooth (BLE) scan.** Some cameras advertise over BLE for setup. Flag known vendors and service UUIDs.
- **Signal-strength "hot/cold" mode.** Walk toward a selected Wi-Fi or BLE source while its signal strength gets stronger.

### 3. Signal mapping and heatmap
- Log (signal, RSSI, GPS position, time) while walking. Build heatmaps per source, and estimate where a source is from the points where its signal was strongest (weighted centroid as a first version, trilateration later).
- Sources: Wi-Fi APs, BLE devices, cell towers (cell ID and signal strength), GPS satellites.

### 4. AR "braindance" view (end goal)
- Overlay detected and mapped signals on the live camera view (ARCore), with switchable layers: cameras, Wi-Fi, BLE, cell, IR.

### 5. Optional extras / later
- **Ultrasound** layer from the microphone (near 18–22 kHz; phone mics sample at 44.1/48 kHz). Some ads and TVs use ultrasonic beacons.
- **Magnetometer** layer, labeled clearly as low-reliability.
- **UWB** precise distance and direction on supported phones (only with compatible devices).
- **RTL-SDR dongle** over USB-C (OTG), through an rtl_tcp driver app: ADS-B planes, 433 MHz devices, LoRa, etc.
- **LiDAR** depth on iPhone Pro, if an iOS version ever happens.

## Platform notes

**Android first.** iOS apps can't scan nearby Wi-Fi at all; they can only see devices on the network the phone has joined. Native Kotlin is probably the safest choice for low-level sensor and camera access, but this is open.

Android points to check:
- `WifiManager.startScan()` is throttled: about 4 scans per 2 minutes for foreground apps since Android 9. It needs location permission and location turned on (or `NEARBY_WIFI_DEVICES` on Android 13+). Design the heatmap around few scans per minute. Developer options has a toggle that turns throttling off, which helps for testing.
- Wi-Fi RTT (`WifiRttManager`) gives distance to 802.11mc-capable APs only.
- BLE: `BLUETOOTH_SCAN` permission on Android 12+.
- Cell info: `TelephonyManager.getAllCellInfo()` (needs location permission).
- GPS satellites: `GnssStatus` callbacks.
- Camera: CameraX/Camera2 for frame analysis; check that the front camera can be used for IR.
- Maps: MapLibre or osmdroid, which fit OSM data well.
- OUI vendor list: the IEEE OUI registry, or Wireshark's `manuf` file.

## Legal and ethical boundaries (hard rules)

- **Show where cameras are, never access them.** No live feeds, no logins, no exploiting exposed cameras the way Insecam does. Accessing other people's devices breaks Brazil's Lei 12.737 (the "Carolina Dieckmann" law) and LGPD.
- Scanning only reads signals that are broadcast publicly. No deauth attacks, no connecting to networks the user doesn't own.
- Be careful with stored scan data (MAC addresses + GPS). Keep it on the device by default.
- Store review: avoid calling it a "spy" app. Present it as privacy/awareness.

## Suggested roadmap

1. **MVP:** Android app showing a map with OSM cameras around the user.
2. IR LED / lens-glint detector using the live camera.
3. Wi-Fi + BLE scanner with camera-vendor flagging and a hot/cold finder.
4. GPS-tagged logging, heatmap and source-location estimates.
5. User-added cameras.
6. AR overlay with switchable layers.
7. Extras (ultrasound, UWB, SDR).

## Open questions

- Stack: native Kotlin vs. cross-platform?
- Is an iOS version worth it given the limits (camera map + IR/glint only)?
- Contributing back to OSM vs. a separate database for user-added cameras?
- Monetization: free/open-source, or a paid version without the subscription-trap model these apps usually use?
