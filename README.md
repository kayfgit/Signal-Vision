# Signal Vision

**TL;DR**
- An Android app that shows the invisible signals around you: the Wi-Fi networks and Bluetooth devices nearby, which way and how far away they are (a guided finder with a big arrow), how strong they are in the room (in AR), where they are on a map as you walk around, and infrared light.
- Signals that look like they come from cameras are flagged, and a map shows the cameras volunteers have mapped on OpenStreetMap.
- **Tracker Guard**: switch it on once and the app checks for trackers in the background, warning you if an AirTag or similar tag seems to be following you, even with the app closed.
- **Room check**: a guided two-minute check of a hotel room or rental for camera signals, trackers, lenses and night-vision lights, with an honest answer at the end.
- It only listens: it never connects to devices or networks, and everything stays on the phone.
- Steps 1–4 of the plan in [docs/HANDOFF.md](docs/HANDOFF.md) are done, plus an AR view. Next: adding your own cameras to the map.
- To try it, install the APK from the latest CI run (or build it yourself, see below).

---

## Look

Blackout theme: true black, white as the only accent, and colour only where it means something (red for
camera-like or destructive, amber for warnings, green for good, plus the signal-strength colours). Controls over the
camera and the map float on translucent black. Screenshot tests render every main screen with sample data
(`app/src/test/snapshots/images/`), so changes to the look show up in review.

## Features (v0.19.0)

**Tracker Guard** (button at the top of Signals): tracker alerts without recording. About every 15 minutes
(Android's job scheduler decides, and waits longer when the phone is idle) the app listens for 10 seconds for
trackers only (AirTag and other Find My tags, Samsung SmartTag, Tile, Chipolo, Pebblebee, Find Hub tags) and takes one
location fix, from Wi-Fi and cell towers when it can. What it heard is kept in a small file on the phone, so checks
add up even though each may run in a fresh start of the app. The same rule as recording raises the alert. Needs
location set to "Allow all the time" (the sheet walks you through it) and notifications for the alert. Trackers that
change their address every few minutes (Samsung SmartTag) can be missed.

**Room check** (button at the top of Signals): a guided check for a hotel room or rental, full screen, about two
minutes.
1. *Listen* (40 s): walk around while it listens. Camera-like signals and trackers are rated by how sure the app is
   and how strong they got (strong means probably in the room or right next to it).
2. *Look for lenses*: the lens scanner with the flash blinking and a list of places to point it at.
3. *Look in the dark*: the IR scanner, lights off.

You answer the two camera steps yourself (*Nothing* / *I saw one* / *Skip*); the scanner's rings are only hints. The
result says *Nothing found*, *Worth a look* or *Something to check*, lists what was found (tap one to find it), and
always lists what no phone can see (cameras on the building's Wi-Fi, wired cameras, covered lenses). *Share* sends
it as text without addresses or location.

The app has five tabs.

- **Signals** (home): Wi-Fi networks and Bluetooth devices around you, strongest first.
  - Filters: All, Wi-Fi, Bluetooth, Cameras. Each row shows one detail (connected, camera-like, vendor or band) and
    signal bars; camera-like signals get a red or amber camera icon.
  - Flags signals from camera makers (by MAC prefix or Bluetooth company ID) and camera-like names
    (setup networks such as `Tapo_Cam_…`, `IPC365-…`, `EZVIZ_…`, `GW_AP_…`).
  - Tap a signal for the hot/cold finder: gauge, ticks that speed up as you get closer, warmer/colder, rough distance.
  - Unnamed Bluetooth devices show what they broadcast about themselves: AirPods and Beats models, AirTags and other
    trackers (Samsung, Tile, Chipolo, Pebblebee, Find Hub), Apple Watch, the device type, or at least the maker.
  - Devices that switch to a new private address are usually followed under the same entry while they stay nearby,
    as long as nothing else nearby looks the same.
  - Networks show who made the router, and hidden ones say how long their name is when the router gives it away.
    Networks from the same router are grouped ("Same router as Home-5G").
  - The info button in the finder shows everything a signal broadcasts: security, channel, Wi-Fi standard, devices
    connected, how busy the channel is, country, setup info (device name, maker, model), maker and address details.
  - **Tracker alerts**: when an AirTag, SmartTag, Tile or similar tag keeps turning up in different places you go
    (3 places at least 250 m apart over 10+ minutes), a notification and a red card warn you. "Find it" opens its
    finder; "It's mine" stops alerts about it. They work while recording, and with **Tracker Guard** on, also while
    the app is closed.
  - Name signals ("My watch") from the pencil in the finder or by long-pressing a row; names are saved on the phone and
    show everywhere, including Locate and the signal log.
  - Only sees devices that broadcast their own network or Bluetooth signal; Wi-Fi is limited to ~4 scans per 2 minutes
    by Android (Developer options › "Wi-Fi scan throttling" off makes it faster). The connected network is read every second.
- **Locate** (the second tab, no camera needed): pick a signal and the app points to it with a big arrow, a confidence
  wedge and a distance, and tells you the one thing to do next: *Turn slowly* (your body blocks the signal when it's
  behind you, which shows the direction), *Step aside* (so the next turn looks from a new angle), *walk* along the
  arrow, or *It's here* within about a metre. It follows you with the phone's rotation sensor and by counting your
  steps. With Wi-Fi access points that support round-trip-time ranging (802.11mc/az), it also measures the distance
  directly to 1–2 m. How it works and how accurate it is: [docs/LOCATING.md](docs/LOCATING.md).
- **AR view** (Locate › AR view, ARCore): the camera picture turns black and white and only the place the signal
  probably comes from keeps its colour, green fading to yellow at the most likely spot. On phones with ARCore depth,
  every pixel is placed in the room, so a wall, a door or a person in front of the source stays grey and hides it.
  The coloured area is small when the app is sure and wide when it isn't; the card at the bottom says what to do to
  sharpen it (the same steps as Locate). Rippling rings mark the most likely spot (an arrow at the screen edge when
  it's out of view).
  - **Layers** (button at the top): switch each on or off. *Signal glow* (the colour above), *Readings* (an orb
    where each reading was taken), *Mapped cameras* (OSM cameras and yours as coloured diamonds with type and distance,
    up to 150 m), *Logged signals* (estimated spots from the map's signal log), *IR lights* (the IR/Lens detector run on
    the AR camera picture) and *Cell signal* (mobile network type, operator, dBm and nearby cells).
  - Cameras and logged signals are placed with GPS and the compass: they line up better after moving around a bit,
    and can be several metres or a few degrees off.
- **Map**: MapLibre with free [OpenFreeMap](https://openfreemap.org) vector tiles (no API key), with a layer of
  cameras mapped on OpenStreetMap (`man_made=surveillance`, `highway=speed_camera`). Zoomed out, numbered bubbles show
  how many cameras each area has, worldwide; where the view holds up to 40 000 cameras (a whole country like Brazil,
  or all of South America) every one of them loads in a couple of seconds, and full details load as you zoom in.
  Data from [QLever](https://qlever.dev/osm-planet), with the public Overpass API servers as a backup close in.
  Kinds colour-coded and filterable, view cones, details card, nearest list (tap the camera count at the top),
  location puck, offline cache. Layers also has *Reload area* and *Clear cache*.
  - **Signal recording** (red dot button, also in the Signals header): logs the signals it hears with your GPS position
    while you walk, also with the screen off (a notification shows it's running and has a Stop button). Stored in
    a database on the phone only.
  - **Signal log**: every recorded signal with its number of readings; pick one to see where you measured it as
    coloured spots (pale weak → yellow strong) and where it probably is: a pin with a "probably within" circle, or a
    dashed rough area with a tip on how to walk to pin it down. A switch shows estimated pins for all signals.
    Delete one signal or the whole log at any time.
  - **Your cameras** (+ button): mark a camera you've spotted. Put the crosshair on it, then pick its type, which way it
    faces (slider, or point the phone and use its compass), what it watches, and an optional operator and note. Shown
    with a white ring; tap it to edit, move or delete it, or open the OpenStreetMap editor at that spot to share it.
    A signal in the log can be marked as a camera too. Kept on the phone; Layers › Your cameras exports them as GeoJSON.
- **IR / Lens**: the camera looks for infrared light and lens reflections.
  - *IR LEDs*: steady purple-white dots from night-vision illuminators. Self-test with a TV remote.
  - *Lens · blink*: blinks the flashlight and keeps only reflections that blink with it.
  - *Lens · steady*: flashlight on, for small sharp steady reflections.
  - Known issue: marks too many reflective surfaces; it will be tuned after more testing. See [docs/DEVICE-TESTING.md](docs/DEVICE-TESTING.md).

- **Extras** (experimental, each only listens):
  - *Ultrasound*: listens with the microphone for steady near-ultrasonic tones (17.5–22 kHz), the kind used by
    ad and retail tracking beacons. Waterfall, live spectrum, and a list of tones heard. Audio is analysed in memory
    and never recorded. Many phone mics barely hear above 20 kHz.
  - *Magnet*: magnetometer field strength in µT with a slowly adapting background and spike warning. Labelled low
    reliability: steel and the phone itself move it too.
  - *UWB*: says whether the phone has ultra-wideband and why apps can't scan for unknown UWB devices.
  - *SDR*: with an RTL-SDR dongle on USB-OTG and the free "SDR driver" app (or rtl_tcp on your network): spectrum
    around 433.92 / 868 / 915 MHz or any frequency, and an ADS-B decoder on 1090 MHz listing aircraft with callsign,
    altitude and position. Receive only.

See [CHANGELOG.md](CHANGELOG.md) for details.

## Install

1. Get `app-release.apk`: download the `signal-vision-apk` artifact from the latest
   [GitHub Actions](../../actions) run, or build it (below).
2. On the phone, allow "Install unknown apps" for your browser or file manager, then open the APK.
3. Requires Android 8.0+ on an ARM phone (virtually all phones).

Builds from this repo's CI are signed with the app's private key, so new builds install over old ones without
uninstalling. Builds made without that key (yours, or CI on a fork) use the Android debug key instead: they work,
but you have to uninstall the other version first.

## Build

Requirements: JDK 21, Android SDK with `platforms;android-37.2` (Gradle downloads everything else).

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleRelease        # -> app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest      # unit tests
./gradlew :app:verifyPaparazziDebug   # unit tests + screenshot tests (recordPaparazziDebug re-records them)
./gradlew :app:lintRelease            # Android Lint
./gradlew spotlessApply               # format (ktlint); spotlessCheck verifies
```

Signing: with no key set up, builds use the Android debug key. To sign with the app key, put it at
`keystore/signalvision.jks` and its password in `.env` as `SIGNING_PASSWORD=...` (both are gitignored).
CI gets them from the `SIGNING_KEYSTORE_BASE64` and `SIGNING_PASSWORD` repository secrets.

To run on an x86 emulator, add `"x86_64"` to `abiFilters` in `app/build.gradle.kts`.

To refresh the camera vendor list, follow the instructions at the top of `tools/gen_vendors.py`.

## How it works

| Piece | Where |
| --- | --- |
| OSM tag interpretation (kind, directions, compass points, ranges) | `app/src/main/java/app/signalvision/data/TagParser.kt` |
| Trying data sources in turn, pausing failing ones, error messages | `data/CameraFetcher.kt` |
| QLever SPARQL query and parsing (first source) | `data/QLeverEndpoint.kt` |
| Overpass query and parsing (backup sources) | `data/OverpassEndpoint.kt` |
| Grid-cell cache (0.02° cells, 7-day refresh, JSON file on device); zoomed-out overview (1° squares) | `data/CameraRepository.kt` |
| World camera counts (0.5° squares) and the overview's source interface | `data/CameraOverview.kt` |
| Location (plain `LocationManager`, no Play Services) | `data/LocationTracker.kt` |
| Map layers: clusters, glow points, cones, selection, location puck | `ui/map/CameraMapController.kt` |
| Screen state, scan debouncing, settings | `ui/MapViewModel.kt` |
| Compose UI (HUD, buttons, detail card, sheets) | `ui/MapScreen.kt`, `ui/Panels.kt` |
| Camera frame downsampling (keeps tiny LEDs) | `detect/Frame.kt` |
| Bright-spot finder: adaptive threshold, size/shape/isolation filters, colour | `detect/SpotDetector.kt` |
| Frame-to-frame tracking, confidence per mode, torch-blink matching | `detect/SpotTracker.kt`, `detect/TorchClock.kt` |
| Camera-buffer → screen coordinates (rotation, mirroring, centre crop) | `detect/PreviewMapper.kt` |
| Scanner screen: CameraX binding, torch, overlay, controls | `ui/detect/DetectViewModel.kt`, `ui/detect/DetectScreen.kt` |
| MAC helpers, camera-vendor lookup, camera name rules | `signals/Mac.kt`, `signals/VendorDb.kt`, `signals/CameraHeuristics.kt` |
| Signal smoothing, history, expiry; hot/cold maths | `signals/SignalStore.kt`, `signals/Finder.kt` |
| Wi-Fi and Bluetooth LE scanning (Android) | `data/WifiScanner.kt`, `data/BleScanner.kt` |
| Signal scan screen and finder | `ui/signals/SignalsViewModel.kt`, `ui/signals/SignalsScreen.kt` |
| Names you give signals: tidying, labels, the rename sheet | `signals/SignalNames.kt`, `ui/signals/RenameSheet.kt` |
| Bluetooth advertisement parsing, device identification, Bluetooth maker list | `signals/Advert.kt`, `signals/DeviceIdentifier.kt`, `assets/bt_makers.tsv` (`tools/gen_bt_makers.py`) |
| One set of scanners shared by the screens and the recorder | `signals/SignalHub.kt` |
| Which readings to log, GPS → local metres, 4 m heat cells, outdoor source estimate | `log/SampleGate.kt`, `log/SampleRecorder.kt`, `log/LocalFrame.kt`, `log/SourceLocator.kt` |
| Signal log database (Room) and the recording service | `log/SignalLogDb.kt`, `log/RecorderService.kt` |
| Signal log on the map: record button, log sheet, card, heat and estimate layers | `ui/log/SignalLogViewModel.kt`, `ui/log/SignalLogUi.kt`, `ui/map/CameraMapController.kt` |
| AR maths (world → screen, edge arrows, depth pixel → world), readings along your walk | `ar/ArMath.kt`, `ar/DepthMath.kt`, `ar/SignalTrail.kt` |
| Locate: Bayesian locator (path loss, body shadow, correlated shadowing, round-trip-time ranges), its probability map, the step-by-step guide, step counting | `locate/Locator.kt`, `locate/Heat.kt`, `locate/Guide.kt`, `locate/StepCounter.kt` |
| Locate screen and its pose loop; motion-sensor pose; Wi-Fi round-trip-time ranging | `ui/locate/LocateScreen.kt`, `ui/locate/LocateState.kt`, `data/MotionPose.kt`, `data/RttRanger.kt` |
| Locate simulator, before/after benchmark, camera vs motion-sensor benchmark | `app/src/test/java/app/signalvision/locate/LocateSim.kt`, `LocatorBenchmarkTest.kt`, `MotionLocateBenchmarkTest.kt` |
| Path-loss fit used for the map's signal estimates | `ar/SourceModel.kt` |
| AR view: ARCore session, the glow (black-and-white camera picture, depth, probability map; OpenGL shader), overlay, signal picker | `ui/ar/ArRenderer.kt`, `ui/ar/BackgroundRenderer.kt`, `ui/ar/ArState.kt`, `ui/ar/ArScreen.kt` |
| Tabs | `ui/NavBar.kt`, `MainActivity.kt` |
| Camera vendor list (generated, see below) | `app/src/main/assets/vendors.tsv`, `tools/gen_vendors.py` |

Stack: Kotlin 2.5, Jetpack Compose (Material 3), MapLibre Android 13.8, CameraX 1.7, ARCore 1.58, Room 2.8 (KSP), OkHttp 5, kotlinx.serialization,
Gradle 9.9 / AGP 9.5. Native Kotlin was chosen because later steps need low-level camera, Wi-Fi, BLE and sensor access.

## Privacy and legal

- **Only listen, never access.** No connecting to devices or networks, no camera feeds, no logins, no exploiting anything.
- Your location never leaves the phone. Network traffic is only map tiles and the camera lookup
  (QLever or Overpass), which contains the bounding box of the map area you're viewing.
- Cached data stays on the device and is excluded from cloud backup and device transfer.
- The scanner analyses camera frames in memory on the phone. Nothing is recorded, saved or uploaded.
- The signal scan only reads what Wi-Fi networks and Bluetooth devices broadcast openly. It never connects,
  pairs or sends anything to them, and the list (addresses included) stays in memory on the phone.
- Tracker Guard is off until you turn it on. It keeps only the trackers heard (address-based id and name), where you
  were when you heard them (one point per 250 m) and when, in a file on the phone that forgets anything older than
  4 hours.
- Recording is off until you start it. The signal log (signal addresses and names, strength, GPS position, time)
  is stored in a database on the phone only, excluded from backups, and can be deleted from the map's signal log.
- Cameras you add stay on the phone (same database) unless you export them or add them to OpenStreetMap yourself.
- Names you give signals stay on the phone (same database, excluded from backups).
- The AR cell layer reads the signal strength the phone's modem already reports, in memory only.
- Extras › Ultrasound analyses microphone audio in memory, about 85 ms at a time, and never records or sends it.
  The microphone is only on while that section is open. The SDR only receives.
- Device identification uses formats documented by [furiousMAC/continuity](https://github.com/furiousMAC/continuity),
  [OpenPods](https://github.com/adolfintel/OpenPods) and [AirGuard](https://github.com/seemoo-lab/AirGuard); only
  the facts (message types, model numbers, UUIDs) are used, no code.
- Vendor data: IEEE MAC registry via [oui-data](https://github.com/silverwind/oui-data) (BSD-2-Clause) and Bluetooth SIG
  company IDs via [bluetooth-numbers](https://github.com/koenvervloesem/bluetooth-numbers-database) (MIT).
- Camera data © OpenStreetMap contributors, [ODbL](https://opendatacommons.org/licenses/odbl/).
  Tiles © OpenFreeMap / OpenMapTiles. Please respect the
  [Overpass usage policy](https://dev.overpass-api.de/overpass-doc/en/preface/commons.html).
- OSM coverage depends on volunteers: an empty area doesn't mean there are no cameras.

## Roadmap

From [docs/HANDOFF.md](docs/HANDOFF.md):

1. ~~MVP: map with OSM cameras around the user~~ (v0.1.0)
2. ~~IR LED / lens-glint detector using the live camera~~ (v0.2.0)
3. ~~Wi-Fi + BLE scanner with camera-vendor flagging and a hot/cold finder~~ (v0.3.0)
4. ~~GPS-tagged logging, heatmap and source-location estimates~~ (v0.6.0)
5. ~~User-added cameras~~ (v0.7.0)
6. ~~AR overlay with switchable layers~~ (v0.8.0: surfaces, readings, cameras, logged signals, IR, cell)
   - ~~Guided finder that points to the source~~ (v0.12.0: Locate)
7. ~~Extras (ultrasound, magnetometer, UWB, SDR)~~ (v0.9.0: LoRa is shown on the spectrum, not decoded)
