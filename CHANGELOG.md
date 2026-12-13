# Changelog

All notable changes to this project are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

**TL;DR**
- The app is now signed with a private key instead of one stored in the code, so the code can be made public safely.
- Because the key changed, phones with an older build need to uninstall it once before installing a new one.

### Changed
- Signing key moved out of the repository. Builds read `keystore/signalvision.jks` and `SIGNING_PASSWORD` (from `.env`
  locally, from repository secrets in CI). Without them, builds fall back to the Android debug key.
- The old development key (`keystore/signalvision-dev.jks`) was removed from the repository and its history, and is
  no longer used.

## [0.19.0] - 2026-12-13

**TL;DR**
- New **Tracker Guard**: switch it on once and the app checks for item trackers in the background, every 15
  minutes or so, even when it's closed. If an AirTag, SmartTag, Tile or similar tag keeps turning up in different
  places you go, you get the same warning as before. Until now that only worked while you were recording.
- Each check is short (10 seconds of listening for trackers only, plus one location fix), so it's light on battery.
  What it heard stays on the phone and is forgotten after 4 hours.
- It needs location set to "Allow all the time"; the Tracker Guard sheet walks you through that, and says plainly
  when something (Bluetooth off, battery saving) stops it.
- Not tested on a phone yet.

### Added
- Tracker Guard (`log/TrackerGuard.kt`): a persisted periodic job (`JobScheduler`, 15 min) that runs a 10 s
  low-latency Bluetooth scan with hardware filters for trackers only (`signals/TrackerFilters.kt`: Find My 0x12
  messages, SmartTag, Tile, Chipolo, Pebblebee, Find Hub), takes one location fix (fused or network provider first,
  then GPS, 20 s each; a fix under 2 minutes old as a fallback) and feeds `TrackerAlerts` with a gate for coarser
  fixes (up to 100 m, 3 minutes old). Records when it last ran, trackers heard and what stopped it.
- A row under the Signals header with *Room check* and *Tracker Guard* (Off / On / Needs attention). The Room check
  button moved here from the header.
- Tracker Guard sheet: switch, a walk-through for location, "Allow all the time" location and notifications, fixes
  for Bluetooth or location being off, "Check now", a warning when no check ran for 3 hours (battery saving), and
  what it does and can miss.
- Permissions: `ACCESS_BACKGROUND_LOCATION` (Tracker Guard only) and `RECEIVE_BOOT_COMPLETED` (so the check survives
  a restart).
- Tests: the filters let every tracker kind through and not earbuds or beacons; checks minutes apart add up across
  restarts; restoring forgets what's too old; the status line. 3 screenshot tests of the sheet.

### Changed
- `TrackerAlerts` keeps what it has heard in a file (`tracker-watch.json`, app storage, not backed up) and uses
  clock time instead of time since boot, so a restart doesn't lose it. Alerts raised in the background show in the
  app as soon as it opens.
- `BleScanner.toObservation` is shared with Tracker Guard. The About text mentions Tracker Guard's checks.
- Version 0.19.0 (versionCode 23).

### Known issues
- Not tested on a phone yet. Android may run checks less often when the phone is idle (Doze) or on phones with
  strict battery saving. Trackers that change their address every few minutes (Samsung SmartTag) look like a new
  tag at each check, so they may never reach 3 places.

## [0.18.0] - 2026-12-13

**TL;DR**
- New **Room check**: a guided two-minute check for a hotel room or rental, opened from the top of the Signals
  screen. It listens for camera-like signals and trackers while you walk around, then walks you through looking
  for camera lenses with the flash and for night-vision lights in the dark.
- It ends with one plain answer (*Nothing found*, *Worth a look* or *Something to check*), what it found, and what
  a phone can't see, so "nothing found" is never read as "no cameras here". The report can be shared as text.
- Tap anything it found to jump straight to the finder for that signal.
- Not tested on a phone yet.

### Added
- Room check (`roomcheck/RoomCheck.kt`, `ui/roomcheck/`): full screen over the tabs, three steps.
  - *Listen* (40 s, can finish after 15 s): keeps each signal's strongest level while you walk. Camera-like signals
    are rated by how sure the app is and how close: likely and stronger than -67 dBm is *Something to check* (red),
    likely but weaker, or only possible but close, is *Worth a look* (amber), the rest is shown in grey.
    Trackers (AirTag, SmartTag, Tile…) stronger than -75 dBm are *Worth a look* unless you named them or said
    "It's mine" in a tracker alert.
  - *Look for lenses*: the scanner in *Lens · blink* mode with a guide card (where to point it, what a lens looks
    like) and three answers: *Skip*, *I saw one*, *Nothing*. Rings the scanner draws are called hints, since it
    still marks harmless reflections.
  - *Look in the dark*: the scanner in *IR* mode, with a camera switch (the selfie camera often sees IR better).
  - Result: verdict, findings (tap to open the finder), how each step went, and three limits of any phone check.
    *Share* sends a text report with network and device names but no addresses or location. *Again* starts over.
  - The IR / Lens tab is put back in the mode you left it in.
- A *Room check* button in the Signals header.
- Tests: 11 for the rating, ordering, verdict and report text, and 5 screenshot tests of the room check's screens.

### Fixed
- Camera-like reasons said "Name looks like a IP camera"; they now use "an" before a vowel. Test added first.

### Changed
- The scanner screen can show a different panel at the bottom instead of its controls (used by the room check).
- Screenshots of the Signals list updated for the new button. Version 0.18.0 (versionCode 22).

### Known issues
- Not tested on a phone yet. A Wi-Fi scan only sees cameras that broadcast their own network (setup mode, cheap
  cameras); the result says so. The lens step inherits the scanner's false marks (open since 0.2.0), which is why
  you give the answer, not the scanner.

## [0.17.1] - 2026-12-12

**TL;DR**
- Zoomed all the way out, the map said "Loading cameras" and then showed nothing. The server was fine; the app was
  reading its answer in a way Android doesn't allow, so every zoomed-out load failed.
- Fixed: zoomed out, the bubbles with camera counts now appear (the whole world in about 3 seconds in a test from
  here), and a whole country still loads at once.
- If loading ever fails again, the top of the map now says "Couldn't load · Retry" instead of going quiet.

### Fixed
- `CameraRepository.ensureOverview` called QLever from the map's main thread. Android forbids reading a network
  answer there (`NetworkOnMainThreadException`), so the request failed after downloading. Requests now run on a
  background thread with a 45 s limit; parsing and saving the overview cache moved off the main thread too.
  The close-in loader was never affected (it already moved to a background thread).
- A failed zoomed-out load shows *Couldn't load · Retry* (tap retries at once) instead of *Zoom in to see cameras*.
- 2 tests: the server is asked off the caller's thread (failed before the fix), and a failure keeps its reason.

## [0.17.0] - 2026-12-11

**TL;DR**
- The AR glow no longer floods the room. It stays black and white until the app has narrowed the source down to a
  small area, then colours just that area, and the card says when the colour is still coming. In tests the
  coloured area at 30 seconds went from about 33 m² to under 1 m², and colour in the wrong place got rarer.
- The marker now sits on the single most likely spot. Before, it could sit between two likely spots and point the
  wrong way. For Wi-Fi after a minute, its direction was off by about 103° before and about 56° now.
- The map now works zoomed out. Numbered bubbles show how many cameras every area of the world has, and a whole
  country loads at once (all of Brazil's ~16 000 cameras in about 2 seconds), so you no longer have to scan it a few
  streets at a time.
- The trade-off: the glow appears later in a search (for Bluetooth, in about half the searches after 30 s), because it
  waits until it's reasonably sure.

### Added
- `GlowBenchmarkTest`: what the glow shows across the simulated searches: coloured area, how often the source is
  coloured, colour in the wrong place, marker error. Results in `docs/glow-benchmark.md` and `docs/LOCATING.md`.
- `HeatStyle` (how probability turns into glow), `Heat.sure`, `Heat.peakX/peakZ` and `LocateEstimate.marker`.
- `data/CameraOverview.kt`: world camera counts in 0.5° squares (`CountGrid`) and the `OverviewSource` interface;
  `QLeverEndpoint` serves both, as tab-separated values (one ~40 KB request for the world's counts; one row per camera
  for an area, with only the tags the map draws).
- `CameraRepository.ensureOverview`: below the detail zoom, loads every camera of the view in 1° squares when the
  counts say there are at most 40 000 of them, skips empty squares (sea) without a request, keeps it all on the
  device (`camera_overview.json`), and leaves QLever alone for a minute after a failure.
- The map draws count squares as numbered bubbles that merge with the camera clusters (clusters add up "n").
  The pill says *About N cameras · zoom in* where there are too many to load.
- 22 tests (glow fading and marker, card text, overview loading, QLever's TSV, cluster maths, the glow benchmark) and 1 screenshot.

### Changed
- The glow fades in proportion once the most likely half of the probability covers more than 8 m², and the AR
  card says *The colour appears once it's narrowed down* / *Walk toward the marker* while it's faint.
- The AR marker and the no-depth glow distance use `LocateEstimate.marker` instead of the median position.
- View cones are built only for the cameras around what's on screen, close in.
- `HeatTest`: `anUnsureEstimateLightsAWideDimArea` became `anUnsureEstimateColoursNothingYet` (it described the
  behaviour this release removes), and `theLocatorsMapPointsAtTheSource` now compares against the brightest square
  instead of a fixed level (that estimate is now faded a little).

### Known limits
- Wi-Fi RTT's early mistakes are small arcs of a distance ring, which fading by size can't catch.
- The zoomed-out overview comes only from QLever. Count bubbles don't follow the kind filters (they don't know the
  kinds).

## [0.16.0] - 2026-12-11

**TL;DR**
- Locate no longer uses the camera. It follows you with the phone's motion sensors and by counting your steps, so it
  works with the phone in your hand, in the dark, and without the camera permission. In tests it finds things just
  as often as before; its final guess is about half a metre less precise.
- The AR view's "signal glow" is new: the camera picture turns black and white and only the place the signal
  probably comes from stays in colour, green fading to yellow at the most likely spot.
- On phones that can measure depth, anything in front of the source (a wall, a door, a person) stays grey and hides
  it, as you'd expect. The coloured area is small when the app is sure and wide when it isn't; the card at the
  bottom says what to do to sharpen it.
- The colour needs a few readings first: turn slowly on the spot once, then follow the card. It can't show a
  direction the instant you open the camera, because a phone can't sense where a radio signal comes from on its own.

### Added
- `data/MotionPose.kt`: the phone's pose from the game rotation vector (no compass) and counted steps, about 30 times a
  second. `locate/StepCounter.kt`: step detection from the accelerometer's bounce, and dead reckoning (65 cm steps
  in the direction the phone points, phone held 30 cm in front of you).
- `locate/Heat.kt`: the locator's belief as a floor-plan map for the glow (the most likely 50% at least half-bright,
  fading out at 90%, brightest at the peak), with the likely height and its spread. `LocateEstimate.heat` carries it.
- The glow shader in `ui/ar/BackgroundRenderer.kt`: black-and-white camera picture; each pixel is placed in the room
  with ARCore's depth (16-bit, blended in the shader) and the camera's pose and lens, then lit by the map.
  `DepthMath.fromScreen` is the same maths in Kotlin, tested.
- `MotionLocateBenchmarkTest` and a step-counting model in the simulator (`MotionModel`: ±12% step length, ±5° per
  step, ~3°/min heading drift). Results in `docs/locate-motion-benchmark.md` and `docs/LOCATING.md`.
- `tools/glow_preview/`: renders the app's glow shader on a made-up room in a headless browser
  (`docs/glow-preview.png`), to check the look without a phone.
- 13 unit tests (glow map, step counting, screen-to-room maths, camera-free benchmark) and 2 screenshots.

### Changed
- Locate starts without ARCore and asks for the camera only when you open the AR view. Switching between the two
  starts the search over (they measure positions differently).
- The AR view now uses the same locator as Locate (its estimate drives the glow and the rings) instead of its own,
  simpler fit, so the two always agree. Its card shows Locate's next step ("Turn slowly…", "Take a few steps to the
  side…", "Walk toward the colour · 2.4 m").
- `ArLayer.SURFACES` is now `ArLayer.GLOW`.

### Removed
- The surface dots (0.5–0.15) and their code: `SurfaceCloud`, `SignalField`, `Glow`, `PointCloudRenderer`,
  `SurfaceScanner`, with their 12 tests (`GlowTest`, `SurfaceCloudTest`, `SignalFieldTest`). The AR screenshot
  golden was re-recorded for the new card.

### Known limits
- Phones without ARCore depth can't hide the colour behind walls; the card says so.
- Step counting is rougher than the camera's tracking: very slow shuffling may be missed, and the simulator's step
  model is itself an assumption until tested on phones (DEVICE-TESTING LC10–LC11).
- The glow's height is a soft guess (signal strength says little about height), so it lights a band around the
  likely height rather than one object.

## [0.15.0] - 2026-12-11

**TL;DR**
- Networks now get the same treatment as Bluetooth devices: hidden networks show who made the router and say they
  hide their name, and tapping the new info button shows everything a signal broadcasts (security, Wi-Fi standard,
  how busy it is, how many devices are connected, its setup info, the router's maker and more).
- Networks from the same router are grouped ("Same router as Home-5G"), so a hidden network usually tells you whose
  it is. A router that says it's a camera in its setup info is flagged as one.
- New tracker alerts: while recording, the app warns you when an AirTag, SmartTag, Tile or similar tag keeps turning
  up in different places you go. Tap the alert or "Find it" to track it down with the finder, or "It's mine" to stop
  alerts about it.
- Tracker alerts only work while recording, because they need your location. A hidden network's real name can't be
  recovered: it isn't broadcast.

### Added
- Wi-Fi network details (`signals/NetworkDetails.kt`), read from what the network broadcasts (Android 11+ gives the
  raw beacon fields):
  - Security in plain words (WPA2, WPA3, Enterprise, Enhanced Open, WEP, open), WPS push-button, channel and width,
    Wi-Fi generation (4–7), antenna streams (HT/VHT capabilities), devices connected and channel busy (BSS Load),
    country, distance-ping support (802.11mc) and Passpoint.
  - WPS setup info: device name, maker, model and device type (field layout from hostap's WPS code). Device type
    "camera" flags the network as a likely camera.
  - Chip and software makers from vendor fields, and a hidden network's name length when the router gives it away.
- `assets/mac_makers.tsv`: the full IEEE MAC address registry (54,467 prefixes, including the 28- and 36-bit blocks),
  generated by the new `tools/gen_mac_makers.py` from npm oui-data 2.1.74. Every network and every Bluetooth device
  with a public address now shows its maker, not only camera makers. Loaded in the background at start.
- "Same router as …": networks whose addresses differ only in the last digits (or in the "locally administered" bit
  that routers use for extra networks) are shown as one router's.
- Info button in the finder header: a sheet with every detail the app knows about the signal (`DetailsSheet`).
- Hidden networks whose name is broadcast as blank characters now count as hidden.
- Tracker alerts:
  - `signals/TrackerWatch.kt` notes where each tracker was heard while you record. A tag that stays put is only
    heard around its spot, so hearing the same one in 3 places at least 250 m apart, over at least 10 minutes,
    means it's moving with you. Sightings more than 4 hours apart start again.
  - Watches what the app identifies as a tracker: AirTags and other Find My tags away from their owner, Samsung
    SmartTag, Tile, Chipolo, Pebblebee and Find Hub tags. Your own AirTag near you isn't one: it sends a different
    signal while you're near it.
  - A high-priority notification ("A tracker may be following you") that opens the tracker's finder, a red card at
    the top of the Signals list, and a note in its finder. "It's mine" is remembered on the phone.
  - Uses the address-change following from 0.14.0, so a tag that switches address keeps its history.
- 25 unit tests (network details, same-router matching, row text, tracker alerts) and a screenshot of the alert card.

### Known limits
- Network loads, streams and setup info need Android 11 or newer; older phones show the basics.
- "Same router" is a strong hint, not proof: some routers number their networks differently, and some neighbours'
  routers could look alike.
- Tracker alerts can't see trackers that don't broadcast the usual way, and a friend's tag travelling with you
  (in their bag) will alert too: check before worrying. The app can't tell whether a Samsung, Tile or Chipolo tag is
  near its owner, so your own ones alert until you tap "It's mine".

## [0.14.0] - 2026-12-11

**TL;DR**
- Many "Unnamed device" rows now say what the device is, from the clues it broadcasts: "AirPods Pro", "AirTag",
  "Apple Watch", "Samsung SmartTag", "Tile tracker", "Garmin watch", or at least who made it ("Apple device").
- When a Bluetooth device switches to a new private address, the app can usually tell it's the same one and keeps
  following it. Your name for it, the finder and Locate stay on it instead of losing it every 15 minutes or so.
- It only joins the two when nothing else fits. If two identical devices are nearby and both switch at once, it
  doesn't guess. After a device has been away for a while, the app still can't recognise it.

### Added
- `signals/Advert.kt`: parses the raw Bluetooth advertisement (flags, name, transmit power, appearance, service
  UUIDs, service data, manufacturer data).
- `signals/DeviceIdentifier.kt` reads only what's broadcast:
  - Apple Continuity messages: AirPods and Beats models from proximity pairing (model table from OpenPods), AirTags,
    AirPods and other Find My devices away from their owner (status byte, as AirGuard reads it), Apple Watch
    (magic switch), AirPlay and HomeKit devices, iBeacons, otherwise "Apple device" (formats: furiousMAC/continuity).
  - Trackers by service UUID, as AirGuard detects them: Samsung SmartTag, Tile, Chipolo, Pebblebee, and Google's
    Find Hub network. Also Eddystone beacons and Fast Pair accessories.
  - The appearance field (phone, watch, earbuds, keyboard...), then the maker.
- `assets/bt_makers.tsv`: all 3,413 Bluetooth company IDs with short maker names, generated by the new
  `tools/gen_bt_makers.py` from PyPI bluetooth-numbers 1.1.2. The camera-maker list (`vendors.tsv`) stays as it was
  for flagging cameras.
- Following devices across address changes (`SignalStore`):
  - A new Bluetooth device is joined to one that went quiet when all of these hold: it appeared within 6 s, the old
    one stayed quiet, they sent a matching advertisement fingerprint (the parts that don't change with the address),
    were within 10 dB of each other and stronger than −88 dBm, and no other device fits.
  - The device keeps its first id, so names, the finder, Locate and the recorder carry on; only the shown address
    changes.
- The signal log stores what an unnamed device is ("AirPods Pro") as its name, so the log and map show it too.
- 26 unit tests: advertisement parsing, identification from real packet layouts, address-change following
  (including look-alikes, devices fading out at the edge of range, long silences and public addresses), and labels.

### Known limits
- Microsoft and Google Fast Pair devices are named only by maker or "Fast Pair accessory": their exact formats
  couldn't be checked against the published specs from here, so the app doesn't guess models for them.
- Identities and fingerprints are shared by every device of the same model, so a name can't be restored after the
  device was out of range.

## [0.13.1] - 2026-12-10

**TL;DR**
- After recording, the map now shows what was heard straight away. Before, it showed nothing unless you opened the
  signal log and turned on "Show all on map". Even then it hid every signal you hadn't walked around.
- Signals recorded from one spot show as a dashed "somewhere around here" circle. Walking around them on a long
  route outside turns that into a pin.

### Fixed
- `layerEstimates()` (was inline in `SignalLogViewModel`) dropped signals whose outdoor fit failed (too small an
  area walked), so recording in one place never put anything on the map. They now show as rough areas, like a
  selected one already did (`LayerEstimatesTest`, which failed before the fix).
- "Show all on map" in the signal log starts on.

## [0.13.0] - 2026-12-10

**TL;DR**
- Cameras on the map now show in their colours (blue, purple, red, yellow…). Since the first version every camera was drawn
  black, because the colour rule had its parts in the wrong order and the map threw it away.
- You can name signals. Find an "Unnamed device", work out it's your watch, and call it "My watch". The name is
  saved on the phone and shows in the list, the finder, Locate and the signal log.
- Some Bluetooth devices change their address every few minutes for privacy, so a name can't follow them for long.
  The rename screen warns you when that's the case.

### Fixed
- Map camera dots, glows and view cones were all black. `CameraMapController.kindColor()` spread bare expressions
  into `match()`, which picked the all-expressions overload and left the fallback colour where a camera type
  should be; MapLibre rejected the expression and used its default black. Now built from `stop()` pairs by a
  tested `kindMatch()` helper (`KindMatchTest`, which failed before the fix).

### Added
- Names for signals (`signals/SignalNames.kt`, `ui/signals/RenameSheet.kt`):
  - Rename from the pencil in the finder header, by long-pressing a row in the list, or from the pencil next to
    the current target in Locate's signal picker.
  - Your name replaces the broadcast one everywhere; the finder's subtitle and the rename sheet still say what the
    device calls itself.
  - Saving blank text, or the device's own name, removes yours. Names are tidied (one line, spaces collapsed,
    40 characters, emoji never cut in half).
  - Devices with a private address get a note that the name may not stay with them.
- Database version 3 with a `signal_names` table (automatic upgrade; your log and cameras are kept). Names are kept
  when you clear the signal log. The signal log's list and the map's signal pins use your names too.
- 13 unit tests (name tidying, applying names, labels, the rename sheet's detail line, the map colour rule).

## [0.12.0] - 2026-12-10

**TL;DR**
- The AR tab now opens in **Locate**: a big arrow that points to the signal, a wedge showing how sure it is, a distance, and one instruction at a time (turn slowly, step aside, walk this way, it's here). The old AR view is one tap away.
- It works it out from how the signal fades as you move, how your own body blocks it when it's behind you, and, for Wi-Fi routers that support it, direct distance pings.
- Measured in 200 simulated searches per radio, against the old method after 90 s:
  - Bluetooth: you end up within 1.5 m of the source 75% of the time (was 56%).
  - Wi-Fi routers that answer distance pings: 82% (was 46%).
  - Ordinary Wi-Fi improved less (38%, was 33%), because Android only updates it every 3 s.
- For Bluetooth and ping-capable Wi-Fi it reaches the theoretical limit for the readings a phone can get; [docs/LOCATING.md](docs/LOCATING.md) explains why that's the floor.

### Added
- `locate/Locator.kt`: a Bayesian locator.
  - Uses log-distance path loss with the transmit strength, exponent and body loss integrated out.
  - Adds a body-shadow term from which way the phone faced, and shadowing correlated over 2 m.
  - Adds heavy-tailed round-trip-time ranges and a mild "near where you've been" prior.
  - Searches a two-level grid over three source heights.
  - Gives the direction with a 68% arc, the distance with a 68% range, and the chance it's within a metre.
  - Repeats of the connected Wi-Fi's strength within 3 s are dropped, since Android hasn't refreshed it yet.
- `locate/Guide.kt`: the next step.
  - Turns on the spot pace themselves to the readings, and a ring shows which directions are done.
  - Steps aside when the direction is vague and walks along the arrow when it's clear.
  - Says "found" when it's most likely within a metre.
  - Zig-zags instead of turning when readings arrive less than once a second.
- `data/RttRanger.kt`: Wi-Fi round-trip-time ranging (802.11mc, and 802.11az on Android 15+) a few times a second for
  access points that support it; each answer also carries a fresh signal strength. New permission:
  `NEARBY_WIFI_DEVICES` (Android 13+), asked for on the Locate tab.
- Locate screen (`ui/locate/`): dimmed camera picture, arrow and confidence wedge (they stay fixed on the room as you
  turn), turn ring, distance with its range, live dBm, a green *Distance ping* pill when ranging works, and an amber
  *Updates slowly* pill for ordinary Wi-Fi. A *Locate / AR view* switch at the bottom.
- Simulator and benchmark (`app/src/test/java/app/signalvision/locate/`):
  - A flat with walls, correlated shadowing, multipath fading, body shadow, antenna pattern, AR drift and realistic
    update rates.
  - Compares the old and new methods, plus both mixes, with the Cramér–Rao bound for each search.
  - A 10-trial version runs with the tests; `LOCATE_TRIALS=200` gives the full report
    ([docs/locate-benchmark.md](docs/locate-benchmark.md)).
- Tests for the locator and the guide, and screenshot tests for the four Locate steps (existing tests and screenshots
  unchanged).

### Changed
- The second tab is called Locate (same icon) and opens in Locate mode. The AR view (glow, rings, layers) is unchanged
  under *AR view*.
- Version 0.12.0 (versionCode 14).

### Known issues
- Not tested on a phone yet: the numbers come from simulation. See the Locate checklist in docs/DEVICE-TESTING.md.
- Ordinary Wi-Fi (no distance pings): the position estimate is about as good as before, not better. Its wedge, and
  the one for distance pings, is drawn narrower than it should be (holds the truth 44–51% of the time instead of 68%).

## [0.11.0] - 2026-12-10

**TL;DR**
- New all-black ("blackout") look: true black screens, white as the only accent, and colour only where it means something (red = camera-like, amber = warning, green = good).
- Far less text everywhere: long explanations became one short line or were removed, and labels are short and in normal case instead of shouty capitals.
- Cleaner screens: big titles, simple tabs, quiet lists, an icons-only tab bar, and floating see-through controls on the map, AR view and scanner.
- Nothing about how the app works changed. Screenshot tests now catch accidental changes to the look.

### Changed
- Theme: new `Blackout` palette replaces the neon one (`Neon`, `HudTitle` and the monospace capitals are gone).
  Material colours are white-on-black, so default buttons, switches and fields match. Shared pieces in
  `ui/common/Components.kt`: screen header, text tabs, round glass buttons, white pill button, one-line notice,
  switch row, bottom sheet.
- Signals: big "Signals" title with "N nearby · N camera-like"; text tabs (All, Wi-Fi, Bluetooth, Cameras); flat rows
  with one detail line; camera-like signals show a red/amber camera icon. Banners are one short line. Finder: thin
  ring gauge with a big number, one-word trend (Warmer, Colder, Steady), round vibration/sound toggles, tips removed.
- Map: the status is a small pill at the top (tap it for the nearest cameras, or to retry). Fewer floating buttons:
  layers, log, add camera, record, my location. Refresh moved to Layers › Reload area. Camera and signal cards are
  shorter; operator, zone, mount, maker and tags are under "More". The map's About button was removed (it's on Signals).
- Map colours: camera kinds use calmer colours and shorter names (Fixed, Dome, Panning, Plate reader, Speed camera,
  Guard post); clusters and the location puck are white; logged signals are pink.
- AR view: signal picker pill with layers and start-over buttons; status and cell chips; the legend is one short hint
  with a thin strength bar. Labels in the camera view are plain text with a shadow. Layer sheet is just switches.
  Surface dot colours follow the new palette.
- IR / Lens: status pill at the top; mode and sensitivity as text tabs in one glass panel with a one-line tip.
- Extras: big title, text tabs, cards with a title and one line each instead of paragraphs.
- About: three short sections (listens only, stays on your phone, data and attribution).
- Launcher icon and window background are white on black.
- Version 0.11.0 (versionCode 13).

### Added
- Screenshot tests (Paparazzi) for Signals, the finder, the map with a camera and a signal card, AR, IR / Lens and
  Extras, with sample data. CI compares them on every push (`verifyPaparazziDebug`) and uploads the differences if
  they fail.

### Known issues
- Not tested on a phone yet. The map's own tiles, bottom sheets and dialogs can't be rendered in the screenshot tests.
- Running the Paparazzi tests and `assembleRelease` in one Gradle command fails to store the configuration cache
  (`produceReleaseComposeMapping`); run them as separate commands, as CI does.

## [0.10.0] - 2026-12-09

**TL;DR**
- The AR view no longer covers the room in dots. The app still maps the surfaces, but keeps the points invisible.
- Only the surfaces where the signal is strongest light up, brightest in the middle and fading around it, so the glowing patch itself shows where the signal comes from.
- A tight bright spot means the source is close; a wider, softer glow means it's further away or behind a wall.
- New points flash faintly for a moment as they're mapped, so you can still see the scan working.

### Changed
- Surface dots now store the expected signal level in dBm instead of a 0–1 colour. A dot is visible only if its
  level is within 3 dB of the strongest dot's (`Glow.FALLOFF_DB`), with a smooth fade, a slow pulse and a white-hot
  core. Lit dots are drawn with additive blending so they bloom together; invisible dots are skipped in the shader.
  When the signal is the same everywhere, everything mapped glows evenly instead of inventing a hotspot.
- Newly mapped dots flash pale for 1.2 s.
- Legend and hints describe the glow (fainter → strongest). The "Signal on surfaces" layer description is updated.
- Version 0.10.0 (versionCode 12).

### Added
- Tests: the glow rule, the peak level, and simulated walls where a source 0.4 m in front lights only a patch within
  0.5 m of it, and one 2 m behind lights a wider patch centred on it.

### Known issues
- Not tested on a phone yet. Still open from 0.5.0: dots may not sit exactly on the walls, which now shows as the
  glow being slightly off the surface.

## [0.9.0] - 2026-12-09

**TL;DR**
- New Extras tab with four experimental tools that only listen: ultrasound, magnet, UWB and radio (SDR).
- Ultrasound listens with the microphone for the high-pitched tones (too high to hear) some ads and shops use to track phones, and shows any steady ones. Nothing is recorded.
- Magnet shows the magnetic field and warns about big changes, clearly marked as unreliable. UWB tells you if your phone has it and why apps can't scan with it.
- With a cheap RTL-SDR USB radio and the free "SDR driver" app, the SDR tool shows the radio spectrum (433, 868, 915 MHz…) and lists aircraft overhead from their ADS-B broadcasts.

### Added
- Extras tab (fifth tab) with Ultrasound, Magnet, UWB and SDR sections; sensors run only while their section is on
  screen.
- Ultrasound: 48 kHz audio (raw source where the phone offers it), 4096-point FFT (~11.7 Hz bins, ~85 ms blocks),
  17.5–22 kHz band. Peaks ≥15 dB above the band's median are tracked; a tone is reported once heard in ≥8 blocks and
  at least half of the last 16. Waterfall, live spectrum and "heard since opening" list. RECORD_AUDIO permission,
  asked only when you open it.
- Magnet: field magnitude in µT, slowly adapting background (spike at ±15 µT), history chart, reset.
- UWB: hardware check (`android.hardware.uwb`) and an explanation.
- SDR: rtl_tcp client (12-byte header, 5-byte commands, unsigned 8-bit I/Q) for the "SDR driver" app
  (marto.rtl_tcp_andro, started with its `iqsrc://` intent) or rtl_tcp on the network. 1024-point averaged
  spectrum; presets 1090 (ADS-B), 433.92, 868 and 915 MHz plus any frequency from 24 to 1766 MHz.
- ADS-B at 2 MS/s: dump1090-style preamble detection and PPM bit slicing with frames spanning buffers, CRC-24,
  DF17/18 callsign, altitude (25 ft), CPR global (even/odd within 10 s) and local (phone position) decoding, and an
  aircraft list forgetting aircraft after 60 s. Tested with the known messages from "The 1090 Megahertz Riddle"
  (KLM1023; 52.2572 N, 3.91937 E at 38,000 ft) and synthetic I/Q.

### Changed
- About text covers the microphone and SDR. Version 0.9.0 (versionCode 11).

### Known issues
- LoRa is visible on the spectrum but not decoded; 433 MHz devices aren't decoded either (that's rtl_433's job).
- Altitudes in the older 100 ft (Gillham) format are skipped.
- Not tested on a phone or with a dongle yet: see the Extras checklist in docs/DEVICE-TESTING.md.
- Carried over: AR surface dots don't stick to walls yet (0.5.0); lens scanner marks too many reflective surfaces.

## [0.8.0] - 2026-12-09

**TL;DR**
- The AR view now has layers you can switch on and off: the coloured signal dots, where readings were taken, mapped cameras, your logged signals, infrared lights and mobile signal strength.
- Mapped cameras (from OpenStreetMap and the ones you added) show up in the camera view as coloured diamonds with their type and distance, up to 150 m away. Logged signals show where the map thinks they are.
- They're placed using GPS and the compass, so expect them to be a few metres or degrees off; they settle as you move around. A note at the top says how it's going.
- The IR layer looks for night-vision lights in the AR picture, and the cell layer shows your mobile network, its strength and how many cells are nearby.

### Added
- AR layers sheet (layers button in the top bar, replacing the readings button): Signal on surfaces, Readings,
  Mapped cameras, Logged signals, IR lights, Cell signal. Surfaces, cameras, logged signals and cell are on by default.
- `GeoAnchor`: ties ARCore's world to the map. The compass-minus-AR heading difference is averaged on the circle
  (running average, ~3 s), and each GPS fix (≤40 m accuracy, last 2 minutes, up to 40) is paired with the phone's AR
  position, so GPS jitter averages out while ARCore keeps the motion exact. Unit-tested for heading wrap-around,
  jitter, walking and stale fixes.
- Camera and logged-signal markers: diamonds on stalks (cameras, 3 m up, colour by type, "(yours)" for your own) and
  magenta dots (logged signals), scaled by distance, with labels. Cameras within 300 m are loaded quietly (cache
  first) as you move. Status chip: waiting for GPS, line up the compass, counts in range, unsteady compass warning.
- IR layer: the IR/Lens spot detector and tracker run on ARCore's CPU camera image every second frame on a worker
  thread; confirmed lights are drawn as purple rings. Images are analysed in memory and dropped.
- Cell layer: serving and neighbour cells (5G, LTE, 3G, 2G, CDMA) with operator, dBm and level, refreshed every 3 s
  (fresh readings on Android 10+). Only reads what the phone's modem already reports.

### Changed
- A new AR session also resets the GPS/compass tie (ARCore's world changes between sessions).
- The source rings and arrow only show while the surfaces or readings layer is on.
- About text covers the cell layer. Version 0.8.0 (versionCode 10).

### Known issues
- Not tested on a phone yet: marker alignment depends on the compass and GPS quality of each phone. See the AR layers
  checklist in docs/DEVICE-TESTING.md.
- The IR layer uses ARCore's small camera image, so it's less sensitive than the IR/Lens tab.
- Carried over: AR surface dots don't stick to walls yet (0.5.0); lens scanner marks too many reflective surfaces.

## [0.7.0] - 2026-12-09

**TL;DR**
- New: add cameras you spot yourself. Tap the + button on the map, put the crosshair on the camera, and fill in what kind it is, which way it faces (you can point the phone and use its compass) and what it watches.
- Your cameras show with a white ring. Tap one to edit, move or delete it, or to open the OpenStreetMap editor at that spot if you want to share it with everyone.
- A signal from the log can be marked as a camera in one tap, and all your cameras can be exported as a file (GeoJSON).
- They stay on the phone unless you export them or add them to OpenStreetMap yourself.

### Added
- User-added cameras, saved in the local database as OpenStreetMap-style tags (`man_made=surveillance`,
  `surveillance:type`, `camera:type`, `camera:direction`, `surveillance`, `operator`, `note`, `check_date`;
  speed cameras as `highway=speed_camera`), so they use the same map colours, cones and detail card as OSM cameras.
- Placing mode with a centre crosshair (add and move), and a form with type chips, a facing switch and slider, a
  "Use phone compass" button (rotation-vector sensor, corrected to true north with the magnetic declination at the
  camera's position), area chips, operator and note.
- Detail card for your cameras: "Added by you", note, Edit, Move, Delete (with confirmation) and "Add to
  OpenStreetMap", which opens the OSM iD editor zoomed in on the spot. The app never uploads anything itself.
- "It's a camera" on a logged signal's card: starts placing at its estimated pin (or rough area) with a note naming
  the signal.
- Layers › Your cameras: count and "Export as GeoJSON" through the share sheet (FileProvider, cache folder only).

### Changed
- Database schema version 2 with an automatic migration, so the 0.6.0 signal log is kept.
- About text covers your cameras. Version 0.7.0 (versionCode 9).

### Known issues
- No automated UI or database test (Robolectric can't be downloaded here). The tagging, export and compass maths are
  unit-tested.
- The compass is only as good as the phone's magnetometer: metal and electronics nearby throw it off by tens of
  degrees. Wave the phone in a figure 8 if it looks wrong.
- Carried over: AR surface dots don't stick to walls yet (0.5.0); lens scanner marks too many reflective surfaces.

## [0.6.0] - 2026-12-09

**TL;DR**
- New: record signals while you walk. A red record button on the map (and in the Signals header) logs the Wi-Fi networks and Bluetooth devices the phone hears, with your GPS position, even with the screen off.
- The map's new signal log lists everything recorded. Pick a signal to see where you measured it (pale weak, yellow strong) and where it probably is: a pin with a "probably within X m" circle, or a dashed rough area with a tip on how to walk to pin it down.
- GPS is only accurate to a few metres, so the pin is a place to look, not an exact spot. Walking around a signal from different sides helps most.
- Everything stays on the phone (no upload, no backup), and you can delete the log at any time.

### Added
- Recording as a foreground service (location type) with a notification showing readings and signals logged and a
  Stop button. Uses a 1 s GPS fix and scans Wi-Fi every 10 s when Android allows it (30 s when throttled).
- What gets logged: only fresh readings (cached Wi-Fi results older than 8 s are skipped), only with a GPS fix ≤25 m
  accurate and ≤10 s old, at most one reading per signal every 2 s, and one every 15 s while standing still.
- Signal log in a Room database (KSP 2.3.15, Room 2.8.5): signals and GPS-tagged readings, schema exported to
  `app/schemas`. Logging a signal again keeps its first sighting, name and strongest camera flag.
- Location estimates: readings are averaged into 4 m squares, then the path-loss fit runs outdoors (exponent 2.7,
  up to 25 m beyond the walk, using readings within 150 m of the strongest). It averages all positions that fit about
  as well and reports their spread as the uncertainty radius. In simulated walks around a block with 8 m GPS
  jitter and ±3 dB noise, estimates landed within 10 m.
- Map: record button, REC banner (time, readings, signals, "waiting for GPS"), signal log sheet with a switch for
  estimated pins of every signal with ≥8 readings, delete-all with confirmation, and a card for the selected signal
  with directions and delete.
- Map layers: coloured heat spots (3.5 m circles) for the selected signal, magenta pins with labels, and a solid
  "probably within" circle or a dashed rough-area circle.

### Changed
- One shared set of scanners (`SignalHub`) for the Signals and AR screens and the recorder, so they don't compete
  for Android's Wi-Fi scan allowance.
- The source fit now reports its uncertainty, and when readings can't separate positions it uses a
  likelihood-weighted average instead of a wandering single best point (also used by the AR view).
- About text and README privacy section cover the on-phone log.
- Version 0.6.0 (versionCode 8).

### Known issues
- With the screen off, Android pauses unfiltered Bluetooth scans, so screen-off recording logs mostly Wi-Fi.
- The database layer has no automated test: Room needs Robolectric or a device to run, and Robolectric can't be
  downloaded from this build environment (Maven Central rate limit). The logic around it is tested.
- AR view (0.5.0): the surface dots don't stick to the walls yet (from your phone test). Not changed in this version.
- The lens scanner still marks too many reflective surfaces (from 0.2.0).

## [0.5.0] - 2026-12-09

**TL;DR**
- The AR view now works like a "braindance" scan: walls, floor and furniture fill with little dots. Pale dots mean little or no signal; the stronger the signal, the more colourful they get (cyan, green, yellow).
- Walk around for a bit and the app works out where the signal most likely comes from. Rippling rings mark that spot, even through a wall or across the room, and an arrow points to it when it's off screen.
- The colours on the walls are a prediction: the phone can only measure where it is, so the app fits a simple radio model to your readings. It tells you what it still needs (walk further, step to the side...).
- The floating orbs from 0.4.0 are still there behind a button, to show where each reading was taken.

### Added
- Surface dots: ARCore's Depth API (where the phone supports it) gives up to ~1,500 surface points per depth frame,
  plus ARCore's feature points on every phone. They're de-duplicated on a 6 cm grid, up to 40,000 dots, and drawn
  as round OpenGL points that shrink with distance.
- Source estimate: fits the log-distance path-loss model (exponent 2.5) to the readings with a grid search reaching
  5 m beyond the walked area, then a 10 cm refinement. It runs on a background thread about once a second and needs
  ≥12 readings over ≥1.5 m, some sideways movement, and ≥6 dB of variation. Before that, dots within 1.2 m of a
  reading are coloured from nearby readings.
- Rippling magenta rings at the likely source with its distance, or an edge arrow when off screen.
- Legend from pale ("none") to yellow ("strong"), with step-by-step hints and a warning when the readings are noisy.
- Readings toggle (bubbles icon) to show the 0.4.0 orbs.

### Changed
- The AR view no longer shows the power-weighted "signal peak", which could only point inside the walked area.
  The model-based source estimate replaces it.
- Version 0.5.0 (versionCode 7).

### Known issues
- Wall colours are predicted, not measured. Thick walls, metal and people bend real signals, so treat the colours
  and the source position as an estimate. They improve as you walk around the source from different sides.
- Phones without depth support get sparse dots, only on textured spots.
- Once 40,000 dots are stored, new surfaces aren't added until you leave and reopen the tab.
- The lens scanner still marks too many reflective surfaces (from 0.2.0).

## [0.4.0] - 2026-12-09

**TL;DR**
- The app is now built around signals instead of cameras. A tab bar at the bottom has Signals (the new home), AR View, Map and IR / Lens. Cameras are one kind of signal source that gets flagged.
- New AR view, inspired by "Wi-Fi AR" apps: pick a signal and walk around. Coloured orbs stay in the room where you measured (red weak, green strong), and a ring marks where the signal peaked.
- Fixed text that showed up black (hard to read) on the dark background.
- Your own Wi-Fi network now updates every second, so the finder and AR view react quickly for it.

### Added
- AR view (ARCore 1.58, optional: the app still installs and works on phones without it):
  - The camera image is drawn with OpenGL, and the phone's position comes from ARCore motion tracking (no plane detection).
  - Each new reading of the chosen signal leaves an orb ~60 cm ahead of the phone; readings within 35 cm of an
    existing orb update it (averaged) instead of piling up; up to 400 orbs.
  - Signal peak: weighted average of the measuring positions (weighted by received power), shown after ≥10 readings
    spread over ≥1.5 m; a pulsing ring with dBm and distance, or an arrow at the screen edge when out of view.
  - Live reading in a centre reticle, a weak→strong legend, a signal picker (connected network first, then Bluetooth,
    then other Wi-Fi), and plain-language tracking hints (too dark, too fast, blank wall).
- Bottom tab bar: Signals, AR View, Map, IR / Lens. Back returns to Signals.
- Connected Wi-Fi network: polled every second (not limited like scans), marked CONNECTED in the list.
- Signals filters: All (default), Wi-Fi, Bluetooth, Camera-like; "CAMERA?" badge on flagged signals.

### Changed
- Signals is the home screen; the list is sorted by signal strength (camera-like ones only sorted first in the Camera-like filter).
- Map: titled "Signal Map", with mapped cameras described as a layer ("mapped cameras in view"). The map's scanner buttons moved to tabs.
- IR / Lens counts "IR lights" or "possible lenses" instead of "possible cameras".
- About text describes the app as a signal viewer.
- Version 0.4.0 (versionCode 6).

### Fixed
- Text without an explicit colour was black on the dark theme (signal names in the list, empty-state titles,
  the camera permission panel). The theme now sets a light default text colour for everything.

### Known issues
- The lens scanner still marks too many reflective surfaces (from 0.2.0).
- No automated UI test for the text-colour fix: Robolectric (needed to run UI tests without a phone) couldn't be
  downloaded from this build environment because Maven Central rate-limits its large files per IP.

## [0.3.0] - 2026-12-08

**TL;DR**
- New signal scan (radar button on the map): lists nearby Wi-Fi networks and Bluetooth devices and flags the ones that look like cameras, by who made them (Hikvision, Dahua, EZVIZ, Ring...) and by their name (camera setup networks like "Tapo_Cam_..." or "IPC365-...").
- Tap any signal for a hot/cold finder: a gauge and ticks that speed up as you get closer, plus "warmer / colder" hints and a rough distance.
- Limits: phones can only see cameras that broadcast their own Wi-Fi network or Bluetooth signal. A camera connected to a router is invisible. Android also limits Wi-Fi scans to about 4 every 2 minutes, so Wi-Fi tracking is slow (Bluetooth updates several times a second).
- It only listens: it never connects to anything, and the list stays in memory on the phone.

### Added
- Signal scan screen:
  - Passive Wi-Fi scanning (`WifiManager`, every 30 s, every 5 s while tracking a Wi-Fi source unless throttled)
    and Bluetooth LE scanning (low-latency, unfiltered).
  - Flags: LIKELY (camera-maker radio, or a camera-specific name, or a camera word plus a maker that also makes
    cameras) and POSSIBLE (name only mentions a camera, doorbell, baby monitor..., in English, Portuguese and Spanish).
  - "Likely cameras" / "Everything" filter, vendor, address (or "private address" for randomised ones), band, signal bars.
  - Banners with one-tap fixes for missing permissions, location/Bluetooth/Wi-Fi off, and Wi-Fi scan throttling.
- Hot/cold finder: strength gauge, ticks by vibration (sound optional) that speed up with signal strength,
  trend from averaged signal (3 dB change; 3 s vs 5 s windows for Bluetooth, 12 s vs 30 s for Wi-Fi),
  ballpark distance (log-distance path loss), last-minute signal chart, "signal lost" state.
- Camera vendor list `app/src/main/assets/vendors.tsv` (1,498 entries: 1,488 MAC prefixes and 10 Bluetooth company IDs),
  generated by `tools/gen_vendors.py` from the IEEE registry (npm `oui-data` 2.1.74, BSD-2-Clause) and Bluetooth SIG
  company IDs (PyPI `bluetooth-numbers` 1.1.2, MIT). Vendors are either camera makers or "mixed" makers
  (TP-Link, Xiaomi, Tuya, Espressif, Intelbras...), which count only together with a camera-like name.
- Detection logic in `signals/` (plain Kotlin, unit tested): MAC helpers, vendor lookup (longest prefix, skips made-up
  addresses), name rules, signal store (smoothing, history, expiry), finder maths.

### Changed
- New permissions: nearby devices (Bluetooth scan, Android 12+), Wi-Fi state. Location (already used by the map) is
  also needed, because Android ties Wi-Fi and Bluetooth scans to it.
- About text covers the signal scan. Version 0.3.0 (versionCode 5).

### Known issues
- The lens scanner from 0.2.0 marks too many reflective surfaces as possible cameras (reported after the first phone test).
  It will be tuned after more testing.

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
