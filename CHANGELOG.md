# Changelog

All notable changes to this project are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/).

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
