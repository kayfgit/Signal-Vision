# Testing the scanners on a real phone

**TL;DR**
- The scanners' maths is tested automatically, but the real camera, flashlight, Wi-Fi and Bluetooth can only be checked on a phone.
- This is a checklist for the next time the phone is connected to the PC: install, run the tests below, and note what happens.
- Camera scanner: does the TV-remote test light up, do the marks sit on the lights, does blink mode ignore lamps. Known issue: too many reflections get marked.
- Signal scan: do your own router and devices show up, does anything get flagged by mistake, and does the hot/cold finder lead you to a device.
- AR and recording: do the AR dots stick to the walls and lead to your router; does recording keep going with the screen off, and does your router's pin on the map land near the real thing.

---

## Install over wireless debugging

```bash
# Phone: Settings › Developer options › Wireless debugging › Pair device with pairing code
adb pair <phone-ip>:<pairing-port>        # enter the 6-digit code
adb connect <phone-ip>:<debug-port>
adb install -r dist/SignalVision-0.6.0.apk   # or app/build/outputs/apk/release/app-release.apk
adb logcat -c && adb logcat '*:W' AndroidRuntime:E CameraX:D > scanner-log.txt   # keep running while testing
```

## Camera scanner checklist

**Known issue (first phone test, 0.2.0):** almost every reflective surface was marked, with a very high count of
"possible cameras". When testing, note which mode was on (IR / blink / steady), the sensitivity, and what kind of
surfaces got marked. A screenshot with the raw-spot view on helps most.

Open the app, tap the **IR / LENS** tab, allow camera access.

| # | Test | Expected |
| --- | --- | --- |
| 1 | First open: permission prompt | Prompt appears; after "Allow" the preview starts and the top bar shows an FPS of about 15–30 |
| 2 | Deny camera, reopen | Explanation panel with "Allow camera"; after a second deny, "Open app settings" also appears |
| 3 | **IR mode, TV remote**: dim room, point the remote at the back camera, hold a button for ~2 s | A dot appears, gets a reticle after about half a second, labelled `IR` or `IR?`, with a short vibration |
| 4 | Same with the **selfie camera** (switch button) | Often brighter than the back camera; reticle stays on the dot (checks the mirroring) |
| 5 | **Alignment**: tap the bug button (raw spots) and look at small lights; rotate the phone to landscape | Cyan circles sit right on every light, in portrait and landscape |
| 6 | IR mode with a **red/green standby LED** in view | Raw spot shown, but no reticle (coloured lights are ignored) |
| 7 | IR mode with a ceiling lamp or a window in view | No reticle (too big) |
| 8 | **Lens · blink**: flashlight should blink ~0.7 s on/off; aim at a laptop webcam or another phone's camera from 0.5–2 m | Reticle labelled `LENS?` on the lens after 1–2 blinks |
| 9 | Lens · blink with a lamp, a lit screen or a standby LED in view | No reticle on them (they stay lit when the flashlight is off) |
| 10 | Lens · blink sweeping over glasses, a glossy mug, eyes, a mirror | Note what gets marked: these are the expected false alarms |
| 11 | **Lens · steady** on the same webcam | Flashlight stays on, reticle on the lens; more false alarms than blink mode is expected |
| 12 | Sensitivity Low / Normal / High | High finds fainter/farther spots, with more false alarms |
| 13 | Back button / system back / leave the app while scanning | Returns to the map at the same position; **the flashlight turns off** |
| 14 | A real security camera at night (IR ring visible to the eye as faint red, or not at all) | Purple/white dots marked `IR` |

## Signal scan checklist

The app opens on the **SIGNALS** tab. Allow location and "Nearby devices".

| # | Test | Expected |
| --- | --- | --- |
| S1 | First open | Permission prompts; then the header counts Wi-Fi networks and Bluetooth devices within a few seconds |
| S2 | ALL filter (default) | Your own router (marked CONNECTED) and nearby Bluetooth devices (watch, earbuds, TV) listed, strongest first. Text is light and readable everywhere |
| S3 | Turn Bluetooth off, then location off | A yellow banner for each with a TURN ON button that opens the right settings page |
| S4 | CAMERA-LIKE filter at home | Ideally empty, unless you own a camera or smart device. Anything flagged by mistake: note the name and vendor shown |
| S5 | If you have a camera (or a Tapo/EZVIZ/Xiaomi one in setup mode, or a phone hotspot named "IPCAM-1234" as a fake) | Shows as LIKELY with a reason |
| S6 | **Bluetooth finder**: tap your watch/earbuds, have someone hide them, walk around | Ticks speed up and the gauge rises as you get closer; WARMER/COLDER follow within a few seconds |
| S7 | **Wi-Fi finder**: tap your own (connected) router, walk away and back | Updates about every second. For a network you're *not* connected to: every 5–30 s, and the throttling banner appears unless "Wi-Fi scan throttling" is off |
| S8 | Turn the tracked device off | After ~8 s (Bluetooth) the finder says SIGNAL LOST |
| S9 | Leave the screen, and lock the phone while on it | Scanning stops (battery); it resumes when you come back |
| S10 | Sound toggle in the finder | Beeps follow the ticks |
| S11 | **Name a signal**: open an "Unnamed device" in the finder, tap the pencil, type "My watch", Save | Header shows "My watch"; the list row too |
| S12 | Long-press another row, rename it; then reopen it and tap "Remove name" | Name shows, then the original name comes back |
| S13 | Close the app fully and reopen | Names are still there (for devices that kept their address) |
| S14 | Rename a device the sheet says changes its address, keep it nearby for 20–30 minutes | It keeps your name (the app followed it across the change). If it reappears as a new row, note what it was and whether a look-alike was nearby |
| S15 | Locate tab › target bar › pencil next to the current signal | Same rename sheet; the target bar shows the new name |
| S16 | Map tab, zoom in on an area with mapped cameras | Dots are coloured by type (blue fixed, purple dome, red PTZ, yellow ALPR, orange speed, green guard, grey unknown), not black |
| S17 | Signals list with AirPods, an Apple Watch, an AirTag or a Samsung/Tile tracker nearby | Rows say "AirPods Pro", "Apple Watch", "AirTag"… instead of "Unnamed device"; other phones say "Apple device" or their maker. Note any that are wrong |
| S18 | Open your AirPods case near the phone | "AirPods …" with the right model appears within a few seconds |
| S19 | Signals list near routers (Android 11+) | Wi-Fi rows show the router maker; a hidden network says "Same router as …" when one of yours is next to it |
| S20 | Open a network's finder › info button | Security, channel, standard, devices connected and channel busy look plausible for your own router (compare with its admin page) |
| S21 | Info sheet of a hidden network | "Hidden name" says "N characters long" or "Not broadcast"; no made-up name |
| S22 | Record, carry a Tile/SmartTag (or a friend's AirTag set to lost/away from its owner) and walk 1 km for 15 min | A "A tracker may be following you" notification; tapping it opens the tag's finder. Note how long it took |
| S23 | Same walk with tags you only pass (parked cars, shops) | No alert |
| S24 | Tap "It's mine" on the card | Card and notification go away and stay away, also after restarting the app |

## Locate checklist

Tap the second tab (the cube icon). It opens in **Locate**; *AR view* is the other half of the switch at the bottom.
Use a Bluetooth device you can hide (earbuds, a tag, a watch) and, separately, your own Wi-Fi router.

| # | Test | Expected |
| --- | --- | --- |
| LC1 | Open the tab | Dimmed camera picture, signal picker at the top, *Locate / AR view* switch at the bottom. Android 13+ asks for *Nearby devices* (for Wi-Fi distance pings) |
| LC2 | Pick the Bluetooth device, hold the phone in front of you | *Turn slowly* with a ring of 8 segments; a dot marks where you face |
| LC3 | Turn slowly on the spot | Segments fill as you face each way; a faint arrow and wedge appear; after a full turn it says *Step aside* or shows a distance |
| LC4 | Follow the instructions until it says *It's here* | Note the time and how far the device really is (goal: within ~1 m most of the time, in about a minute) |
| LC5 | Turn around while it shows an arrow | The arrow keeps pointing at the same place in the room (it turns with you, smoothly) |
| LC6 | Have someone move the device while you're at *It's here* | It goes back to an arrow and a distance within a few seconds of walking |
| LC7 | Pick your own Wi-Fi network | If the router supports round-trip-time ranging, a green *Distance ping* pill shows and it homes in fast. If not, an amber *Updates slowly* pill: it zig-zags (*Walk this way*) instead of asking you to turn |
| LC8 | Start-over button (top right) | Back to *Turn slowly* with an empty ring |
| LC9 | Switch to *AR view* and back | The AR overlay (glow, rings, layers) works as before; Locate keeps its readings |

Report: device and router models, LC4 times and final distances, and whether the *Distance ping* pill appeared.

## AR view checklist

Tap the second tab, then **AR view** at the bottom. The first time, Android may ask to install or update "Google Play Services for AR".

| # | Test | Expected |
| --- | --- | --- |
| A1 | Open the tab | Camera image fills the screen; the top bar shows your connected Wi-Fi network as the signal (or "TAP TO PICK A SIGNAL") |
| A2 | Hold still, then move slowly | "Move the phone slowly…" hint disappears once tracking starts |
| A3 | Sweep the camera over walls, floor, furniture | Pale dots flash briefly **on** the surfaces as they're mapped (dense if the phone has depth, sparse otherwise), then fade out |
| A4 | Walk around the room for ~20 s | Surfaces near where the signal was strongest start to glow; the legend says what's still needed (walk further / step sideways) |
| A5 | Keep walking around, some of it towards your router | Only a patch glows, brightest (yellow-white) on the surfaces nearest the router and fading to cyan around it; the rest stays invisible. Magenta rings appear at the likely source |
| A6 | Compare the glow and the rings with where the router really is | Note how far off it is (expect ~1 m with a good walk; worse through thick walls). A router behind a wall gives a wider, softer glow on that wall. Turn away: an edge arrow points back to it |
| A7 | Layers › Readings | Shows/hides the floating reading orbs where each reading was taken |
| A8 | Pick a Bluetooth device (switch icon) | The glow goes out and rebuilds for that device; the mapped surfaces are kept |
| A9 | Broom icon | Readings, glow and rings reset; the mapped surfaces are kept |
| A10 | Dark room, blank wall, fast shaking | Plain-language hint: too dark / more detail / slow down |
| A11 | Switch to another tab and back | No crash; camera restarts; dots and readings start fresh (AR coordinates reset) |
| A12 | Walk around a lot, watch smoothness | No stutter as dots pile up (up to 40,000); note the phone model if it lags |
| A13 | Phone without ARCore (if you have one) | A message explains AR isn't supported; other tabs work |

## Recording and signal map checklist

Best done outside, walking around a block, or around your home with your own router as the target.

| # | Test | Expected |
| --- | --- | --- |
| R1 | Map tab, tap the red-dot record button | Asks for location / nearby devices / notifications if needed, then a "● 00:00" pill appears and a "Recording signals" notification |
| R2 | Stand still for 30 s | Banner says WAITING FOR GPS until there's an accurate fix, then counts readings slowly |
| R3 | Walk for 5 minutes, screen on | Readings and signals go up steadily |
| R4 | Lock the phone and keep walking 5 minutes | Notification keeps counting (mostly Wi-Fi with the screen off: Android pauses Bluetooth scans) |
| R5 | Stop from the notification | Notification goes away; the map's record button is no longer red |
| R6 | Signal log button (timeline icon) | List of recorded signals, camera-like ones first, with reading counts |
| R7 | Pick your router (or a signal you walked around) | Map flies there; coloured spots along your path, greener/yellower near it; a pin with a circle, or a dashed area with a tip |
| R8 | Compare the pin with where it really is | Note the distance. Expect within ~10–20 m with a walk around it; worse along a single street |
| R9 | "Show all on map" switch (on by default) | Pins with names for every signal with enough readings; signals only heard from one spot get a dashed circle; tap one to open its card |
| R10 | Delete one signal (bin icon), then "Delete all" | It disappears; then the list is empty |
| R11 | Signals tab header | Red record button there starts/stops the same recording |
| R12 | Record with the Signals tab open, finder on a Wi-Fi network | Finder still works (scanners are shared) |

## Your cameras checklist

| # | Test | Expected |
| --- | --- | --- |
| U1 | Map tab, tap the + (pin) button | Map zooms to you; a magenta crosshair and an "ADD A CAMERA" panel appear; other buttons hide |
| U2 | Move the map, tap Next | The NEW CAMERA form opens |
| U3 | Pick a type, turn on Facing, stand under a real camera and tap "Use phone compass" | Degrees and compass name match where the back of the phone points (check against a compass app; within ~10°) |
| U4 | Save | "Saved on this phone" message; a pin with a white ring (and a cone if a direction was set); its card opens with "Added by you" |
| U5 | Edit in the card, change the type, save | Colour and card update |
| U6 | Move in the card, drag the map, "Put it here" | Pin moves; details kept |
| U7 | "Add to OpenStreetMap" | Browser opens the OSM editor zoomed in on that spot (needs an OSM account to save there) |
| U8 | Delete → Delete it | Pin disappears |
| U9 | Layers › Your cameras › Export as GeoJSON | Share sheet with `my-cameras.geojson`; save it and open it in e.g. geojson.io: points in the right places |
| U10 | Signal log card › "It's a camera" | Crosshair at the signal's pin; Next opens the form with a note naming the signal |
| U11 | Update from 0.6.0 without uninstalling | Old signal log is still there (database upgrade) |

## AR layers checklist

Outside near a mapped camera (or one you added in 0.7.0) works best.

| # | Test | Expected |
| --- | --- | --- |
| L1 | AR tab, layers button (top bar) | "SHOW IN AR" sheet with six switches; surfaces, cameras, logged signals and cell on by default |
| L2 | Turn "Signal glow" off | Dots and legend disappear; turning it back on starts collecting dots again |
| L3 | Readings on | Orbs where readings were taken (same as the old bubble button) |
| L4 | Cameras on, stand still a few seconds, then pan around | Status chip goes from "waiting for GPS" to "line up the compass" to "N cameras within 150 m"; diamonds with the camera type and distance appear |
| L5 | Face a camera you can see | Its diamond is roughly over it. Note how far off (degrees left/right, metres) |
| L6 | Walk 20 m | Diamonds stay over their cameras (should get steadier, not drift) |
| L7 | Logged signals on (after recording in 0.6.0 with "show estimated locations" pins) | Magenta dots with the signal's name where the map pin is |
| L8 | IR lights on, point at a TV remote while pressing a button, hold still | Purple ring "IR LIGHT?" on the remote's LED after a second |
| L9 | Cell signal on | Chip "CELL · LTE · operator · -95 dBm · good · N nearby"; changes indoors vs by a window |
| L10 | Airplane mode | Cell chip says no readings; nothing crashes |

## Extras checklist

| # | Test | Expected |
| --- | --- | --- |
| E1 | Extras tab, Ultrasound | Asks for the microphone; then a moving waterfall and a white spectrum line |
| E2 | Play a 19 kHz test tone from another phone or a laptop (search "19 kHz tone") | Within ~1 s a magenta line at ~19.0 kHz and "1 STEADY TONE NOW"; listed under "heard since opening" |
| E3 | Talk, clap, jingle keys | Nothing reported (not steady, mostly below the band) |
| E4 | Switch to another tab and back | The mic stops while away (Android's mic indicator goes off) |
| E5 | Magnet: hold the phone still, then bring a fridge magnet or speaker close | Number jumps, "BIG CHANGE HERE"; Reset background brings it back near 0 |
| E6 | UWB | Says whether the phone has UWB (Pixel Pro / Galaxy Ultra models do) |
| E7 | SDR without the driver app | "Start (USB dongle)" offers to get "SDR driver" |
| E8 | SDR with a dongle + OTG + SDR driver, preset 433.92 | Driver asks for USB permission; "Receiving · R820T"; spectrum moves; a car key fob or doorbell shows a burst |
| E9 | Aircraft · 1090 near a window | Within a few minutes aircraft with callsigns/altitudes; positions after a few messages (check one on a flight-tracking site) |
| E10 | rtl_tcp on network (if you have a Pi/PC running rtl_tcp -a 0.0.0.0) | Connects with host and port, same as E8 |

## Tabs and look

- Back from AR, Map or IR/Lens returns to Signals; back on Signals leaves the app (or closes the finder first).
- No black text anywhere on the dark background (was a bug before 0.4.0).
- Blackout look (0.11.0): pure black backgrounds, tab bar with icons only, nothing cut off or overlapping on your
  screen size, text readable in sunlight, map buttons and AR/IR controls readable over bright scenes.
- The launcher icon is white on black.

## What to send back

- Phone model and Android version.
- Pass/fail per row, plus anything odd (marks offset, flicker, laggy FPS, crashes).
- `scanner-log.txt` if anything crashed, and screenshots with the raw-spot view on for alignment problems.

## Knobs, if tuning is needed

| What | Where |
| --- | --- |
| Brightness threshold per sensitivity (`sigma`, `minContrast`) | `detect/SpotDetector.kt` (`Sensitivity`) |
| Max spot size, isolation ring, purple/white colour thresholds | `detect/SpotDetector.kt` (companion constants) |
| Frames needed to confirm (`MIN_AGE`, `WINDOW`), confirm/keep confidence | `detect/SpotTracker.kt` |
| Blink length and settle time after each flashlight switch | `detect/TorchClock.kt` (`BLINK_MS`, `SETTLE_MS`) |
| Exposure in lens modes (currently the lowest the camera allows) | `ui/detect/DetectViewModel.kt` (`applyMode`) |
| Camera name rules, vendor categories | `signals/CameraHeuristics.kt`, `tools/gen_vendors.py` (then regenerate `vendors.tsv`) |
| Finder smoothing, trend windows, distance model | `signals/SignalStore.kt`, `signals/Finder.kt` |
| Wi-Fi scan interval (normal / while tracking) | `ui/signals/SignalsViewModel.kt` |
| AR reading spacing, orb size and placement | `ar/SignalTrail.kt`, `ui/ar/ArState.kt` |
| Locate: radio priors (strength at 1 m, exponent, body loss, shadowing, fading), grouping, search grid, round-trip-time noise | `locate/Locator.kt` (`LocatorSpec.BLUETOOTH`, `LocatorSpec.WIFI`) |
| Locate: when to turn, step aside, keep walking or call it found | `locate/Guide.kt` (`GuideTuning`); check changes with the benchmark (see docs/LOCATING.md) |
| What gets logged (GPS accuracy/age, interval, standing still, max reading age) | `log/SampleGate.kt`, `log/SampleRecorder.kt` |
| Outdoor fit (exponent, margin, grid, uncertainty discount), heat cell size, hearing range | `ar/SourceModel.kt` (`FitSpec.OUTDOOR`), `log/SourceLocator.kt` |
| Recording Wi-Fi interval, GPS interval, write interval | `log/RecorderService.kt` |
| Source fit: path-loss exponent, min readings/spread/sideways/dB range, search margin | `ar/SourceModel.kt` |
| Dot colour curve (which dBm counts as pale/strong), pre-fit colour radius | `ar/SourceModel.kt` (`displayStrength`), `ar/SignalField.kt` |
| Dot grid size and max dots; depth samples per frame and depth range; dot size | `ar/SurfaceCloud.kt`, `ui/ar/SurfaceScanner.kt`, `ui/ar/PointCloudRenderer.kt` |

## Known risks to watch for

- AR glow (0.10.0): if the glowing patch is too big or too small, the knob is `Glow.FALLOFF_DB` (3 dB: how far below
  the strongest spot a surface still glows). Smaller = tighter spot, larger = wider glow.

- AR camera markers rely on the compass: near cars, steel beams or laptops they can swing tens of degrees. The status
  chip warns when compass readings disagree by more than 25°. Knob: `GeoAnchor.HEADING_ALPHA` (smoothing).
- The IR layer runs on ARCore's small camera image (often 640×480), so it sees fewer and only brighter LEDs than the
  IR/Lens tab.

- **Flashlight lag**: some phones take longer than 0.3 s to switch the torch. Blink mode then sees a glint in "off" frames and rejects it. Fix: raise `SETTLE_MS`.
- **Auto-exposure pumping** in blink mode: the picture may brighten and darken with the flashlight. Spots that are lit in both phases are filtered out, but heavy pumping can hide faint glints. Fix: try Lens · steady, or lock exposure.
- **Mark offset**: the preview and the analysed frames are both 4:3, but a phone could pick different crops. Test 5 shows it.
- **IR filters**: many recent back cameras block most 850 nm light. That's why the selfie camera is suggested. 940 nm "invisible" illuminators are hard to see on any phone.
- **Bluetooth names**: many devices only send their name in a "scan response"; with some phones names appear late or never.
- **Random Bluetooth addresses**: most phones, watches and earbuds change their address every ~15 minutes, so the same device can show up twice for a while.
- **Wi-Fi throttling**: with throttling on, the Wi-Fi finder only gets ~4 readings per 2 minutes, too few to be useful. That's an Android limit. The connected network isn't affected.
- **AR drift**: ARCore tracking can drift on long walks or in featureless spaces; dots may double up or shift slightly.
- **Dots in the wrong place**: if dots float in mid-air or come out mirrored/rotated, the depth-to-world conversion doesn't match this phone (`ui/ar/SurfaceScanner.kt`). Send a screenshot.
- **Predicted colours**: the colours come from a simple radio model. Thick walls, metal and bodies can push the source estimate off, sometimes by a lot.
- **GPS indoors / in narrow streets**: fixes worse than 25 m are skipped, so recording may log nothing indoors. That's on purpose (bad positions make bad maps).
- **Recording killed by the phone**: some brands (Xiaomi, Samsung, Huawei) stop foreground services to save battery. If the notification disappears by itself, allow Signal Vision to run in the background in the battery settings.
- **Connected-network reading**: Android refreshes the connected network's strength every few seconds on some phones, even though the app asks every second.
