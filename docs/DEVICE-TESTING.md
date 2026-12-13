# Testing the scanners on a real phone

**TL;DR**
- The scanners' maths is tested automatically, but the real camera, flashlight, Wi-Fi and Bluetooth can only be checked on a phone.
- This is a checklist for the next time the phone is connected to the PC: install, run the tests below, and note what happens.
- Camera scanner: does the TV-remote test light up, do the marks sit on the lights, does blink mode ignore lamps. Known issue: too many reflections get marked.
- Signal scan: do your own router and devices show up, does anything get flagged by mistake, and does the hot/cold finder lead you to a device.
- AR and recording: does the AR view's colour land on your router, and do walls and people in front of it hide it; does recording keep going with the screen off, and does your router's pin on the map land near the real thing.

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

## Tracker Guard checklist

You need a tracker that isn't yours in the app (a friend's AirTag, or your own Tile/AirTag away from its owner phone
so it sends its "lost" signal) and a trip of 15+ minutes across at least 750 m (bus, car, a walk).

| # | Test | Expected |
| --- | --- | --- |
| TG1 | Signals: the row under the header | *Room check* and *Tracker Guard · Off* |
| TG2 | Tap Tracker Guard, switch it on | Asks for location / nearby devices if needed, then "Allow all the time" (Android 11+ opens a settings page), then notifications. Each refusal shows an amber line with *Allow* |
| TG3 | With everything allowed | Green dot, *Checked just now · N trackers nearby* within a minute; the tile says *On* |
| TG4 | *Check now* with a tracker next to the phone | The count goes up within ~30 s |
| TG5 | Turn Bluetooth off, reopen the sheet | *Bluetooth is off · Turn on*, the tile says *Needs attention* |
| TG6 | Close the app (swipe it away) and carry the tracker on the trip | A *A tracker may be following you* notification after the 3rd place, typically 30–60 min in. Note the time |
| TG7 | Tap the notification | Signals opens on the tracker's finder |
| TG8 | Restart the phone, wait 30 min | *Checked N min ago* keeps updating (the check survives a restart) |
| TG9 | Leave the phone idle overnight | Next morning the sheet doesn't warn *No check for over 3 hours* (if it does, note the phone's battery settings) |
| TG10 | Switch it off | The tile says *Off*, no more checks (*Checked …* stops changing) |
| TG11 | Battery | Settings › Battery: the app's use over a day with Tracker Guard on (goal: under 2%) |

Report: phone model, Android version, TG6 timing, TG11 percentage.

## Room check checklist

Tap *Room check* at the top of Signals. Try it once in a room with nothing special, and once with a camera or
camera-like network nearby if you have one (a phone hotspot renamed `IPC365-TEST` works as a stand-in) and a tracker
that isn't named in the app.

| # | Test | Expected |
| --- | --- | --- |
| RC1 | Open it | Full screen, no tab bar: *Room check*, three steps, *Start*. Close (X) and Back return to Signals |
| RC2 | *Start* | *Listening* with a ring filling over 40 s, a count of signals heard, *Camera-like* and *Trackers* tiles. Asks for location / nearby devices if not allowed yet |
| RC3 | Wait 15 s | The button changes from *Ns left* to *Done · Ns left*. At 40 s it moves on by itself |
| RC4 | Leave the app during *Listening* and come back | The ring paused and continues |
| RC5 | Lens step | Camera with the flash blinking, the guide card at the bottom, *2 of 3*. *Nothing* moves on |
| RC6 | IR step | Flash off, *3 of 3*, the camera switch works. *Nothing* shows the result |
| RC7 | Clean room, answer *Nothing* twice | Green *Nothing found*, three steps listed, the *What a phone can't see* section |
| RC8 | With `IPC365-TEST` close by | Red *Something to check*, *Camera-like network: IPC365-TEST* with "Strong signal" |
| RC9 | Same, hotspot two rooms away | Amber *Worth a look* with "Weak signal" (note the dBm in Signals if it comes out red) |
| RC10 | With an unnamed tracker nearby | *Tracker nearby: AirTag* (or Tile…), amber. Name it in the finder, run again: it's gone from the result |
| RC11 | Tap a finding | Back on Signals with that signal's finder open |
| RC12 | *Share* | The share sheet with a text report: result, findings, steps, limits. No addresses |
| RC13 | Answer *I saw one* on the lens step | Red, *You saw a possible lens* at the top |
| RC14 | Skip everything | *Check not finished* |
| RC15 | Open the IR / Lens tab afterwards | Same mode as before the room check |

Report: phone model, RC8/RC9 strongest levels, and anything that read wrong or felt slow.

## Locate checklist

Tap the second tab (the cube icon). It opens in **Locate**; *AR view* is the other half of the switch at the bottom.
Use a Bluetooth device you can hide (earbuds, a tag, a watch) and, separately, your own Wi-Fi router.

| # | Test | Expected |
| --- | --- | --- |
| LC1 | Open the tab | Black screen (no camera, no camera permission asked), signal picker at the top, *Locate / AR view* switch at the bottom. Android 13+ asks for *Nearby devices* (for Wi-Fi distance pings) |
| LC2 | Pick the Bluetooth device, hold the phone in front of you | *Turn slowly* with a ring of 8 segments; a dot marks where you face |
| LC3 | Turn slowly on the spot | Segments fill as you face each way; a faint arrow and wedge appear; after a full turn it says *Step aside* or shows a distance |
| LC4 | Follow the instructions until it says *It's here* | Note the time and how far the device really is (goal: within ~1 m most of the time, in about a minute) |
| LC5 | Turn around while it shows an arrow | The arrow keeps pointing at the same place in the room (it turns with you, smoothly) |
| LC6 | Have someone move the device while you're at *It's here* | It goes back to an arrow and a distance within a few seconds of walking |
| LC7 | Pick your own Wi-Fi network | If the router supports round-trip-time ranging, a green *Distance ping* pill shows and it homes in fast. If not, an amber *Updates slowly* pill: it zig-zags (*Walk this way*) instead of asking you to turn |
| LC8 | Start-over button (top right) | Back to *Turn slowly* with an empty ring |
| LC9 | Switch to *AR view* and back | The camera is asked for the first time; each switch starts the search over (the two measure positions differently) |
| LC10 | Do a whole search with the phone in your hand, never looking at the camera | Turning and *Step aside* still work: the ring fills as you turn, and a few steps count as stepping aside. Note if steps are missed (slow shuffling) or counted while standing |
| LC11 | Walk 10 steps in a straight line during *Walk*, then check the distance shown | It drops by about 6 m (steps are assumed to be 65 cm). Note how far off it is |

Report: device and router models, LC4 times and final distances, and whether the *Distance ping* pill appeared.

## AR view checklist

Tap the second tab, then **AR view** at the bottom. The first time, Android may ask to install or update "Google Play Services for AR".

| # | Test | Expected |
| --- | --- | --- |
| A1 | Open the tab | Camera image fills the screen; the top bar shows your connected Wi-Fi network as the signal (or "TAP TO PICK A SIGNAL") |
| A2 | Hold still, then move slowly | "Move the phone slowly…" hint disappears once tracking starts |
| A3 | Pick your router, look around before doing anything | The picture is black and white, nothing coloured yet; the card says *Turn slowly on the spot* |
| A4 | Turn slowly on the spot once | Still mostly black and white, the card says *The colour appears once it's narrowed down*; at most a faint tint on the router's side |
| A5 | Follow the card (step aside, turn again, walk toward the marker/colour) | Colour appears once it's narrowed down: a small area on the router, yellow at the most likely spot; the marker sits on it. Note roughly how big the coloured area is and how long it took to show |
| A6 | Point the camera at the router, then have someone stand in front of it (or look from behind a wall/door frame) | Phones with depth: the person or wall stays grey, the router's colour shows around them. Phones without depth: the card says walls won't hide the colour |
| A7 | Compare the yellow spot with where the router really is | Note how far off it is (expect about a metre after a minute of following the card) |
| A8 | Layers › Readings | Shows/hides the floating reading orbs where each reading was taken |
| A9 | Pick a Bluetooth device | The colour goes away and builds up again for that device |
| A10 | Start-over button | Readings and colour reset |
| A11 | Dark room, blank wall, fast shaking | Plain-language hint: too dark / more detail / slow down |
| A12 | Switch to another tab and back | No crash; camera restarts; the search starts fresh (AR coordinates reset) |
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
| L1 | AR tab, layers button (top bar) | "SHOW IN AR" sheet with six switches; signal glow, cameras, logged signals and cell on by default |
| L2 | Turn "Signal glow" off | The picture is in colour again and the card disappears; turning it back on shows the colour where it was |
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
| Glow: how much of the probability lights up (50% bright, 90% edge), map resolution, height spread | `locate/Heat.kt` |
| Glow colours, black-and-white level, pulse | the shader in `ui/ar/BackgroundRenderer.kt` |
| Step detection (bounce threshold, minimum time between steps) and step length | `locate/StepCounter.kt` |

## Map zoomed out checklist

| # | Test | Expected |
| --- | --- | --- |
| M1 | Zoom all the way out | Numbered bubbles over the countries with mapped cameras; the pill at the top says *About N cameras · zoom in* |
| M2 | Zoom to a whole country with up to ~40 000 cameras (Brazil: ~16 000) | *Loading cameras* for a few seconds, then the bubbles turn into the usual clusters and the pill shows the count |
| M3 | Tap a bubble | The map zooms in on it |
| M4 | Zoom into a city | Single cameras with their colours; view cones close in; tapping one shows full details (operator etc.) |
| M5 | Airplane mode, reopen the map, zoom out | Counts and cameras seen before still show |
| M6 | Pan around a whole country quickly | The map stays smooth; note any stutter with the phone model |

## Known risks to watch for

- **Map, zoomed out**: tens of thousands of points are fine on recent phones; an older phone may stutter for a moment
  while a whole country loads. The overview only comes from QLever; if it's down, zoomed-out views say *Zoom in*.

- **AR glow**: if the colour looks shifted from the real objects (above or beside them), the depth-to-room conversion
  doesn't match this phone's camera. Send a screenshot with the phone model.
- **Steps without the camera**: very slow shuffling may not count as steps, and swinging the phone may count as one.
  Locate then thinks you stood still or moved; it mostly matters for *Step aside*.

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
- **AR drift**: ARCore tracking can drift on long walks or in featureless spaces; the colour may shift slightly.
- **Predicted colours**: the colour shows where the app *thinks* the source is. Thick walls, metal and bodies can push the estimate off, sometimes by a lot.
- **GPS indoors / in narrow streets**: fixes worse than 25 m are skipped, so recording may log nothing indoors. That's on purpose (bad positions make bad maps).
- **Recording killed by the phone**: some brands (Xiaomi, Samsung, Huawei) stop foreground services to save battery. If the notification disappears by itself, allow Signal Vision to run in the background in the battery settings.
- **Connected-network reading**: Android refreshes the connected network's strength every few seconds on some phones, even though the app asks every second.
