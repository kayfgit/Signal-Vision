# Testing the scanners on a real phone

**TL;DR**
- The scanners' maths is tested automatically, but the real camera, flashlight, Wi-Fi and Bluetooth can only be checked on a phone.
- This is a checklist for the next time the phone is connected to the PC: install, run the tests below, and note what happens.
- Camera scanner: does the TV-remote test light up, do the marks sit on the lights, does blink mode ignore lamps. Known issue: too many reflections get marked.
- Signal scan: do your own router and devices show up, does anything get flagged by mistake, and does the hot/cold finder lead you to a device.
- AR view: do the coloured orbs stay where they were dropped as you walk, and does the peak ring end up near your router.

---

## Install over wireless debugging

```bash
# Phone: Settings › Developer options › Wireless debugging › Pair device with pairing code
adb pair <phone-ip>:<pairing-port>        # enter the 6-digit code
adb connect <phone-ip>:<debug-port>
adb install -r dist/SignalVision-0.4.0.apk   # or app/build/outputs/apk/release/app-release.apk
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

## AR view checklist

Tap the **AR VIEW** tab. The first time, Android may ask to install or update "Google Play Services for AR".

| # | Test | Expected |
| --- | --- | --- |
| A1 | Open the tab | Camera image fills the screen; the top bar shows your connected Wi-Fi network as the signal (or "TAP TO PICK A SIGNAL") |
| A2 | Hold still, then move slowly | "Move the phone slowly…" hint disappears once tracking starts |
| A3 | Walk around a room | A coloured orb appears ahead about every second you move ~35 cm; orbs **stay fixed in the room** when you turn and walk back |
| A4 | Walk from far from your router to next to it | Orbs go from red/yellow to green; the centre reticle shows the live dBm |
| A5 | After ~10 readings spread over a couple of metres | A pulsing green ring "SIGNAL PEAK" appears near where it was strongest; turn away and an arrow at the edge points back to it |
| A6 | Pick a Bluetooth device (switch icon, top right) | Orbs clear and restart for that device |
| A7 | Clear button (broom icon) | Orbs and the peak disappear |
| A8 | Dark room, blank wall, fast shaking | Plain-language hint: too dark / more detail / slow down |
| A9 | Switch to another tab and back | No crash; camera restarts; orbs start fresh (AR coordinates reset) |
| A10 | Phone without ARCore (if you have one) | A message explains AR isn't supported; other tabs work |

## Tabs and look

- Back from AR, Map or IR/Lens returns to Signals; back on Signals leaves the app (or closes the finder first).
- No black text anywhere on the dark background (was a bug before 0.4.0).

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
| AR orb spacing, size and placement; peak rules (min readings, min spread) | `ar/SignalTrail.kt`, `ui/ar/ArState.kt` |

## Known risks to watch for

- **Flashlight lag**: some phones take longer than 0.3 s to switch the torch. Blink mode then sees a glint in "off" frames and rejects it. Fix: raise `SETTLE_MS`.
- **Auto-exposure pumping** in blink mode: the picture may brighten and darken with the flashlight. Spots that are lit in both phases are filtered out, but heavy pumping can hide faint glints. Fix: try Lens · steady, or lock exposure.
- **Mark offset**: the preview and the analysed frames are both 4:3, but a phone could pick different crops. Test 5 shows it.
- **IR filters**: many recent back cameras block most 850 nm light. That's why the selfie camera is suggested. 940 nm "invisible" illuminators are hard to see on any phone.
- **Bluetooth names**: many devices only send their name in a "scan response"; with some phones names appear late or never.
- **Random Bluetooth addresses**: most phones, watches and earbuds change their address every ~15 minutes, so the same device can show up twice for a while.
- **Wi-Fi throttling**: with throttling on, the Wi-Fi finder only gets ~4 readings per 2 minutes, too few to be useful. That's an Android limit. The connected network isn't affected.
- **AR drift**: ARCore tracking can drift on long walks or in featureless spaces; orbs may slowly shift. The peak can only point inside the area you walked.
- **Connected-network reading**: Android refreshes the connected network's strength every few seconds on some phones, even though the app asks every second.
