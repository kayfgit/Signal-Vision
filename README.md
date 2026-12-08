# Signal Vision

**TL;DR**
- An Android app that shows the security cameras around you on a map.
- Camera locations come from OpenStreetMap, where volunteers map them. The app only shows where cameras are and never connects to them.
- This is step 1 of the plan in [docs/HANDOFF.md](docs/HANDOFF.md). Later steps add live detection (IR LEDs, lens glint, Wi-Fi/Bluetooth) and an AR view.
- To try it, install the APK from the latest CI run (or build it yourself, see below).

---

## Features (v0.1.2)

- **Camera map**: MapLibre with free [OpenFreeMap](https://openfreemap.org) vector tiles (no API key). Dark, Streets and Light styles.
- **OpenStreetMap cameras**: `man_made=surveillance` and `highway=speed_camera`, loaded for the visible area
  once you zoom in (zoom ≥ 12.5). The data comes first from [QLever](https://qlever.dev/osm-planet), with the
  public Overpass API servers as a backup.
- **Kinds, colour-coded and filterable**: fixed, dome, PTZ, ALPR (license-plate readers), speed/traffic, guard posts, unknown.
- **View cones** from `camera:direction` / `direction`, shown when zoomed in.
- **Details card**: distance and direction from you, facing, public/outdoor/indoor, operator, raw tags, link to OSM.
- **Nearest-to-you list**, location puck with compass, follow mode.
- **Works offline** for areas you've already viewed (on-device cache, refreshed weekly).

See [CHANGELOG.md](CHANGELOG.md) for details.

## Install

1. Get `app-release.apk`: download the `signal-vision-apk` artifact from the latest
   [GitHub Actions](../../actions) run, or build it (below).
2. On the phone, allow "Install unknown apps" for your browser or file manager, then open the APK.
3. Requires Android 8.0+ on an ARM phone (virtually all phones).

Every build is signed with the same development key (`keystore/signalvision-dev.jks`), so new builds
install over old ones without uninstalling.

## Build

Requirements: JDK 21, Android SDK with `platforms;android-37.2` (Gradle downloads everything else).

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleRelease        # -> app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest      # unit tests
./gradlew :app:lintRelease            # Android Lint
./gradlew spotlessApply               # format (ktlint); spotlessCheck verifies
```

To run on an x86 emulator, add `"x86_64"` to `abiFilters` in `app/build.gradle.kts`.

## How it works

| Piece | Where |
| --- | --- |
| OSM tag interpretation (kind, directions, compass points, ranges) | `app/src/main/java/app/signalvision/data/TagParser.kt` |
| Trying data sources in turn, pausing failing ones, error messages | `data/CameraFetcher.kt` |
| QLever SPARQL query and parsing (first source) | `data/QLeverEndpoint.kt` |
| Overpass query and parsing (backup sources) | `data/OverpassEndpoint.kt` |
| Grid-cell cache (0.02° cells, 7-day refresh, JSON file on device) | `data/CameraRepository.kt` |
| Location (plain `LocationManager`, no Play Services) | `data/LocationTracker.kt` |
| Map layers: clusters, glow points, cones, selection, location puck | `ui/map/CameraMapController.kt` |
| Screen state, scan debouncing, settings | `ui/MapViewModel.kt` |
| Compose UI (HUD, buttons, detail card, sheets) | `ui/MapScreen.kt`, `ui/Panels.kt` |

Stack: Kotlin 2.5, Jetpack Compose (Material 3), MapLibre Android 13.8, OkHttp 5, kotlinx.serialization,
Gradle 9.9 / AGP 9.5. Native Kotlin was chosen because later steps need low-level camera, Wi-Fi, BLE and sensor access.

## Privacy and legal

- **Show where cameras are, never access them.** No feeds, no logins, no exploiting anything.
- Your location never leaves the phone. Network traffic is only map tiles and the camera lookup
  (QLever or Overpass), which contains the bounding box of the map area you're viewing.
- Cached data stays on the device and is excluded from cloud backup and device transfer.
- Camera data © OpenStreetMap contributors, [ODbL](https://opendatacommons.org/licenses/odbl/).
  Tiles © OpenFreeMap / OpenMapTiles. Please respect the
  [Overpass usage policy](https://dev.overpass-api.de/overpass-doc/en/preface/commons.html).
- OSM coverage depends on volunteers: an empty area doesn't mean there are no cameras.

## Roadmap

From [docs/HANDOFF.md](docs/HANDOFF.md):

1. ~~MVP: map with OSM cameras around the user~~ (v0.1.0)
2. IR LED / lens-glint detector using the live camera
3. Wi-Fi + BLE scanner with camera-vendor flagging and a hot/cold finder
4. GPS-tagged logging, heatmap and source-location estimates
5. User-added cameras
6. AR overlay with switchable layers
7. Extras (ultrasound, UWB, SDR)
