# Changelog

All notable changes to this project are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/).

## [0.2.0] - 2026-12-08

**TL;DR**
- New scanner that uses the phone camera to look for hidden cameras nearby. Open it with the new button at the top of the map's button column.
- "IR LEDs" mode finds the infrared lights night-vision cameras use, which show up as steady purple-white dots in the dark. You can test it with a TV remote.
- "Lens" modes blink the flashlight and look for the tiny reflection a camera lens bounces straight back. Lamps and screens stay lit when the flashlight is off, so they're filtered out.
- Everything runs on the phone. Nothing from the camera is saved or sent. A mark is a hint to check, not proof.

### Added
- Camera scanner screen (CameraX preview plus analysis at ~640×480), with three modes:
  - **IR LEDs**: steady, small, isolated bright spots, preferring the purple/white tint phones give 850 nm IR.
    Coloured lights (standby LEDs etc.) are ignored.
  - **Lens · blink**: the flashlight toggles every 0.7 s; a spot must be seen in ≥60% of settled torch-on frames
    and ≤30% of torch-off frames. Exposure is turned down so only strong reflections remain.
  - **Lens · steady**: flashlight always on, for phones or places where blinking doesn't work well.
- Reticles over the preview with a confidence percentage, a "show every bright spot" debug view,
  low/normal/high sensitivity, front/back camera switch (the selfie camera often sees IR better),
  a short vibration when something new is found, and tips per mode.
- Detection core in `detect/` (pure Kotlin, unit tested with synthetic frames): max-preserving YUV
  downsampling, adaptive-threshold blob finder with size/shape/isolation filters, a frame-to-frame
  tracker that needs ~12 frames of steady sightings, and preview coordinate mapping (rotation, mirroring, crop).
- `docs/DEVICE-TESTING.md`: a checklist for testing the scanner on a real phone.

### Changed
- The app now asks for camera access (only when you open the scanner). The About text explains what the scanner does with it.
- Version 0.2.0 (versionCode 4).

## [0.1.2] - 2026-12-08

**TL;DR**
- Scans still failed in 0.1.1: both public Overpass servers were refusing or erroring, and the screen ended up saying only "paused".
- The app now gets camera data first from QLever, a fast OpenStreetMap search service run by the University of Freiburg, on infrastructure separate from Overpass. In testing it answered in about 2 seconds.
- Overpass is still used as a backup. Errors stay readable, tapping retry works again, and a server that never answers is dropped after 35 seconds.
- OpenStreetMap has few security cameras mapped in São Paulo (4 in the city centre, next to 334 speed cameras), so expect a sparse map there.

### Added
- QLever (`https://qlever.dev/api/osm-planet`) as the first camera data source: one SPARQL query per
  area, finding cameras by bounding box first and joining tags afterwards (~1 s server time for central São Paulo).
  The data is a weekly copy of OSM.

### Fixed
- Once every server was paused, the message replaced the real reasons. It now keeps each server's last failure.
- Tapping retry did nothing while servers were paused. A manual retry now asks again servers that were
  paused after ordinary errors, but still respects rate limits (429) and refusals (403/406).
- "Loads forever": each server now gets at most 35 s (real time, plus an HTTP call timeout).

### Changed
- Internals: server failover now lives in `CameraFetcher`, with Overpass and QLever as interchangeable `CameraSource`s.
- The top bar says "Scanning for cameras…" (it's no longer always OpenStreetMap's Overpass).

## [0.1.1] - 2026-12-08

**TL;DR**
- Camera scans failed in central São Paulo, and the error only showed the last of three map-data servers.
- Testing found that the third server shut down in March 2026, the backup has a broken worker that returns errors, and the main server is rejecting some apps.
- The app now retries more carefully, waits before asking a failing server again, and shows why each server failed.
- An area with no mapped cameras now says so plainly, instead of just showing "0".

### Fixed
- The error message lists every server's failure (e.g. `refused this app (HTTP 406)`,
  `server error: runtime error: …`), not only the last one.
- The HTML error pages Overpass returns with HTTP 200 now show the server's actual error text.
- Removed `maps.mail.ru` (VK Maps Overpass), which has been suspended since March 2026 and no longer resolves.
- A server-side error gets one immediate retry on the same server, since load-balanced instances like
  `overpass.private.coffee` may route the retry to a healthy worker.
- No more hammering: a failing server is paused before it's asked again (30 s after errors, 90 s or
  `Retry-After` when rate limited, 30 min when it refuses the app). When every server is paused,
  scans make no requests and say when to try again. Before, every pan after a failure re-queried all servers.
- Requests now send an `Accept: application/json` header next to the User-Agent.

### Changed
- An empty area reads "No cameras mapped here yet", with a note that OSM coverage depends on volunteers.
- Error text in the top bar can use up to 4 lines (one per server).

## [0.1.0] - 2026-12-08

**TL;DR**
- First version: an Android app that shows the security cameras around you on a map.
- Camera locations come from OpenStreetMap, where volunteers map them.
- Tap a camera to see what kind it is and which way it points. Areas you've looked at keep working offline.

### Added
- Map screen (MapLibre + free OpenFreeMap vector tiles) with Dark, Streets and Light styles.
  Falls back to Streets automatically if a style fails to load.
- Camera layer from the OpenStreetMap Overpass API (`man_made=surveillance` nodes/ways and
  `highway=speed_camera`), loaded automatically for the visible area from zoom 12.5 up.
  Tries three public Overpass servers in turn.
- Colour-coded camera kinds: fixed, dome, PTZ/panning, ALPR (license-plate reader),
  speed/traffic enforcement, guard post, unknown. Toggle each one in the Layers sheet.
- View cones drawn from `camera:direction` / `direction` (degrees, compass points, ranges
  like `45-135`, several values separated by `;`). A panning camera with no direction gets a full circle.
- Clustering when zoomed out; tap a cluster to zoom into it.
- Camera details card: kind, distance and direction from you, facing, public/outdoor/indoor,
  zone, mount, operator, maker, last survey date, raw OSM tags, links to OpenStreetMap and to a maps app.
- "Nearest to you" list sorted by distance (or from the map centre without a location fix).
- Your location with compass heading (Android location services, no Google Play Services needed)
  and a follow mode.
- On-device cache in 0.02° grid cells: refreshed after 7 days, dropped after 60 days, clearable
  from the Layers sheet. Cache and settings are excluded from cloud backup and device transfer.
- About screen with OpenStreetMap (ODbL) and tile attribution, plus the privacy note.
- Tooling: Gradle 9.9 / AGP 9.5 / Kotlin 2.5 / Jetpack Compose, Spotless + ktlint formatting,
  Android Lint, 21 unit tests (tag parsing, geo maths, Overpass client with server fallback,
  cache), GitHub Actions CI that builds the APK.
