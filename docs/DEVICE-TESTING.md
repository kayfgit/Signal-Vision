# Testing the scanner on a real phone

**TL;DR**
- The scanner's maths is tested automatically, but the real camera, flashlight and screen can only be checked on a phone.
- This is a checklist for the next time the phone is connected to the PC: install, run the tests below, and note what happens.
- The most useful things to report: does the TV-remote test light up, do the marks sit exactly on the lights, and does blink mode ignore lamps.

---

## Install over wireless debugging

```bash
# Phone: Settings › Developer options › Wireless debugging › Pair device with pairing code
adb pair <phone-ip>:<pairing-port>        # enter the 6-digit code
adb connect <phone-ip>:<debug-port>
adb install -r dist/SignalVision-0.2.0.apk   # or app/build/outputs/apk/release/app-release.apk
adb logcat -c && adb logcat '*:W' AndroidRuntime:E CameraX:D > scanner-log.txt   # keep running while testing
```

## Checklist

Open the app, tap the target button (top of the map's button column), allow camera access.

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

## Known risks to watch for

- **Flashlight lag**: some phones take longer than 0.3 s to switch the torch. Blink mode then sees a glint in "off" frames and rejects it. Fix: raise `SETTLE_MS`.
- **Auto-exposure pumping** in blink mode: the picture may brighten and darken with the flashlight. Spots that are lit in both phases are filtered out, but heavy pumping can hide faint glints. Fix: try Lens · steady, or lock exposure.
- **Mark offset**: the preview and the analysed frames are both 4:3, but a phone could pick different crops. Test 5 shows it.
- **IR filters**: many recent back cameras block most 850 nm light. That's why the selfie camera is suggested. 940 nm "invisible" illuminators are hard to see on any phone.
