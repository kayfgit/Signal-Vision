# How Locate finds a signal, and how accurate it can get

**TL;DR**
- A phone can't see which way a radio signal comes from. Locate works it out by combining three things: how the signal fades with distance as you move, how your own body blocks it when it's behind you, and (for Wi-Fi routers that support it) a direct distance measurement by timing radio pings.
- The app tells you one thing to do at a time (turn slowly, step aside, walk this way) so the readings it collects are the ones that help most.
- In 200 simulated searches per radio type, against the old AR method: with Bluetooth, after a minute and a half you are within 1.5 m of the source 75% of the time (was 56%), and the estimate is 0.3 m off (was 1.0 m). With Wi-Fi routers that answer distance pings it's 82% (was 46%) and 0.4 m (was 1.5 m).
- Ordinary Wi-Fi without distance pings improved less: the arrow is better, but the position guess is about the same or slightly worse, because Android only updates it every 3 seconds.
- Locate no longer needs the camera: it follows you with the rotation sensor and by counting steps. In the simulation
  that costs about half a metre of precision on the final estimate, but you get to the source just as often.
- For Bluetooth and ping-capable Wi-Fi it reaches the theoretical limit for the readings it gets (the Cramér–Rao bound). What's left is set by physics and by Android, not by the maths: walls scatter the signal, and phones have no direction-finding antennas.

---

## What the research says works on a stock phone

| Method | Accuracy | On a normal Android phone? |
| --- | --- | --- |
| Wi-Fi round-trip time (802.11mc, Android 9+; 802.11az, Android 15+) | 1–2 m (90% within 2 m at 80 MHz) | Yes, but only with access points that answer the pings ([AOSP](https://source.android.com/docs/core/connect/wifi-rtt), [developer guide](https://developer.android.com/develop/connectivity/wifi/wifi-rtt)) |
| Body shadowing: turn on the spot, the body blocks 5–17 dB at 2.4 GHz when it's between phone and source | Direction to tens of degrees | Yes, any signal ([Borealis, MobiCom 2011](https://cs.dartmouth.edu/~xia/papers/mobicom11_borealis.pdf), [SpinLoc, HotMobile 2012](https://cse.sc.edu/~srihari/pubs/SpinLoc_HotMobile12.pdf), [IEEE 802.15 body loss](https://mentor.ieee.org/802.15/dcn/08/15-08-0434-00-0006-path-loss-due-to-human-body.pdf)) |
| Signal strength while walking (path-loss fit) | Metres; limited by shadowing of 4–8 dB that stays similar over ~2 m | Yes, any signal ([shadowing study](https://sites.lafayette.edu/wallacjw/files/2019/11/papers_2009_aps09_shadowing.pdf), [PMC6211019](https://pmc.ncbi.nlm.nih.gov/articles/PMC6211019/)) |
| Bluetooth direction finding (AoA), channel sounding, UWB | Decimetres | No: needs antenna arrays, pairing, or both ends to support it ([RangingManager](https://developer.android.com/reference/android/ranging/RangingManager)) |
| Wi-Fi channel state (CSI) | Decimetres | No: needs a rooted phone with special firmware |

So Locate uses the first three, together.

## The estimator (`locate/Locator.kt`)

Each reading is stored with where the phone was and which way it faced (from the motion sensors in Locate, from
ARCore in the AR view, see below). Readings are grouped by
spot (50 cm squares) and by facing (8 directions).

For a candidate source position, each group should read about

    strength = P0 − k·ln(distance) − B·body(angle) + shadowing + noise

- `P0` (strength at 1 m), `k` (how fast it fades, from the path-loss exponent) and `B` (body loss) are unknown.
  They have Gaussian priors and are integrated out exactly, so every candidate is judged with its own best-fitting
  values without overfitting.
- `body(angle)` is 0 when the phone faced the candidate and 1 when your body was between them.
- Shadowing is shared by nearby spots, with exponential correlation over 2 m (Gudmundson's model). A thousand
  readings in one place count as one place, which keeps the confidence honest. The maths for correlated shadowing
  follows [Vaghefi & Buehrer (ICASSP 2013)](https://buehrer.ece.vt.edu/content/dam/buehrer_ece_vt_edu/papers/ICASSP.2013.6638425.pdf) and
  [Arvanitakis & Kaltenberger](https://www.eurecom.fr/publication/4558).
- Round-trip-time ranges add a heavy-tailed (Student-t) distance term, so the odd reflection that comes back
  metres too long doesn't drag the estimate.
- A mild prior says the source is more likely near where you've been (weight falls by e every 6 m).

The posterior is computed on a grid (1 m coarse, then 25 cm around the likely area, three source heights). From it
come the arrow (most likely direction from where you stand), the wedge (the arc holding 68% of the probability), and
the distance (median, with a 68% range). The reported position is the posterior median along each axis, which
ignores the long tail of far-off candidates that sparse readings leave. On a desktop this takes about 10 ms; the
phone runs it once a second in the background.

Repeats of the connected Wi-Fi's strength within 3 s are dropped: Android only refreshes it every 3 s, and an old
value would be filed under wherever the phone has moved since.

## The guide (`locate/Guide.kt`)

- **Turn slowly**: a full turn measures the body shadow in every direction, which gives the direction. The
  turn speed follows how fast readings arrive, and the ring shows which directions still need one.
- **Step aside** 2.5 m when the direction is still vague, then turn again. Two turns from different spots
  triangulate.
- **Walk** along the arrow. The closer you get, the faster the strength changes, so every reading tells more.
  It keeps walking without stopping while the sideways uncertainty stays under 2 m.
- **It's here** when the source is most likely within a metre.
- For slow signals (under one reading a second: ordinary Wi-Fi), a turn would take half a minute, so it zig-zags
  instead.

## Before and after

200 simulated searches per radio; medians, with the 90th percentile in brackets. The full report, with the mixed
rows, is in [locate-benchmark.md](locate-benchmark.md).

| Radio | After | Position error, before → after | Arrow error, before → after | Found within 1.5 m, before → after |
| --- | --- | --- | --- | --- |
| Bluetooth tag | 15 s | 3.3 m → 2.9 m | 73° → 17° | 19% → 10% |
| | 30 s | 1.6 m → 1.7 m | 9° → 6° | 40% → 40% |
| | 60 s | 1.2 m (5.5) → **0.4 m** (5.0) | 7° (58°) → **3°** (28°) | 54% → **67%** |
| | 90 s | 1.0 m (5.9) → **0.3 m** (4.6) | 7° (55°) → **3°** (22°) | 56% → **75%** |
| Wi-Fi with round-trip time | 15 s | 3.3 m → **1.7 m** | 45° → **13°** | 12% → 13% |
| | 30 s | 2.1 m (5.9) → **0.7 m** (2.3) | 15° (67°) → **3°** (15°) | 30% → **69%** |
| | 90 s | 1.5 m (5.5) → **0.4 m** (1.7) | 9° (52°) → **2°** (9°) | 46% → **82%** |
| Wi-Fi, connected (no round-trip time) | 15 s | 3.9 m → 4.7 m | 70° → **39°** | 11% → 3% |
| | 30 s | 2.7 m → 2.9 m | 20° → **15°** | 25% → 18% |
| | 90 s | 2.5 m (6.1) → 2.9 m (11.1) | 16° (79°) → **10°** (69°) | 33% → **38%** |

- The "before" arrow only exists once the old fit has an answer: 59–67% of searches at 15 s. The new one has an arrow
  from the first turn.
- On the *same* walk, the new locator alone cuts the arrow error at 15 s from 73° to 11° (Bluetooth), from 70° to
  20° (Wi-Fi) and from 45° to 7° (round-trip time). See the "New locator, old walk" rows.
- Bluetooth at 15 s finds fewer, because the first 8–12 s go to the turn. That turn pays off by 60 s.
- Plain Wi-Fi is the weak spot. The arrow is better and you end up closer, but the position estimate is slightly worse
  than the old fit's, with a longer tail. On the guided walk the old fit even does better (1.3 m at 90 s). Ordinary
  Wi-Fi gives a reading every 3 s, about 30 in a search, and the new model's extra unknowns (body loss, correlated
  shadowing) cost more than they earn there.
- Honesty check: the 68% wedge and distance range hold the truth 63–67% of the time for Bluetooth, which is well
  calibrated. For round-trip time it's 44–46%, so the wedge is drawn too narrow. That doesn't hurt the arrow itself.

How it was measured (`app/src/test/java/app/signalvision/locate/`):

- `LocateSim.kt` simulates a 12 × 9 m flat with real walls (3–6 dB each), a random path-loss exponent, shadowing as
  a smooth random field (4–8 dB), multipath fading from a sum of plane waves per channel, and a body shadow of 3–12 dB
  of random width. The body shadow is centred on the strongest arrival, which behind walls is bent tens of degrees
  away from the true direction.
- It also includes a lumpy antenna pattern, slow drift from people moving, integer dBm with a −100 dBm floor, AR drift,
  and realistic update rates.
- The simulation is deliberately *not* the locator's own model: a different shadowing kernel, a different body-shadow
  shape, walls, and fading.
- "Before" is the old AR method. The person wanders around looking at the AR dots, follows the old fit's arrow once
  there is one, and explores again when they reach it.
- Two mixed rows separate the two halves: the old fit on the guided walk, and the new locator on the old walk.
- Each row is 200 searches. Every method gets the same flats, sources and starting points.
- To run it: `LOCATE_TRIALS=200 ./gradlew :app:testDebugUnitTest --tests '*LocatorBenchmarkTest*' --rerun`.
  The report is written to `app/build/reports/locate-benchmark.md`. A quick 10-trial version runs with every test run
  and fails if the new search stops beating the old one.

## Without the camera (0.16.0)

Locate follows the phone with its motion sensors instead of ARCore (`data/MotionPose.kt`, `locate/StepCounter.kt`):

- **Which way it points**: Android's game rotation vector (gyroscope and accelerometer, no compass, so steel and
  magnets indoors don't swing it). The body-shadow turns only need this, and it's as good as ARCore's for that.
- **Where you are**: each step (the bounce in the accelerometer) moves you 65 cm the way the phone points; the phone
  is held 30 cm in front of you, so it circles you as you turn, like with the camera.
- Turning on the spot doesn't count as steps; very slow shuffling may be missed.

Measured with the same simulator, adding the errors of step counting: each person's steps are ±12% off the assumed
length, each step's direction wobbles ±5°, and the heading drifts about 3° a minute. 100 searches per row; medians,
90th percentile in brackets. Full report: [locate-motion-benchmark.md](locate-motion-benchmark.md).

| Radio | After | Position error, camera → motion | Arrow error, camera → motion | Found within 1.5 m, camera → motion |
| --- | --- | --- | --- | --- |
| Bluetooth tag | 30 s | 1.9 m → 2.4 m | 8° → 8° | 32% → 38% |
| | 90 s | 0.4 m (4.4) → 1.0 m (4.7) | 3° (19°) → 5° (19°) | 71% → 76% |
| Wi-Fi with round-trip time | 30 s | 0.7 m → 0.8 m | 4° → 4° | 73% → 72% |
| | 90 s | 0.4 m (1.4) → 0.7 m (2.0) | 2° (9°) → 5° (16°) | 85% → 86% |
| Wi-Fi, connected | 90 s | 2.6 m (11.1) → 3.1 m (9.7) | 10° (62°) → 11° (81°) | 38% → 37% |

The estimate is a bit less precise (step lengths and heading drift blur where the readings were taken), but the
arrow is nearly as good and you end up at the source as often: the last metres are found by walking toward it, which
step counting handles fine. (The step model is itself a model: real phones may count steps worse; see
DEVICE-TESTING.md LC10–LC11.)

To run it: `LOCATE_TRIALS=100 ./gradlew :app:testDebugUnitTest --tests '*MotionLocateBenchmarkTest*' --rerun`.

## The AR view's glow (0.16.0)

The AR view shows the same estimate as a picture. The locator's belief (every candidate position with its
probability) becomes a map of the floor plan (`locate/Heat.kt`): the squares that together hold the most likely 50%
glow at least half-bright, fading to nothing at the 90% line, and the very peak glows brightest. So a confident
estimate lights a small spot and an unsure one a wide, dim area.

The camera picture is drawn black and white by a shader (`ui/ar/BackgroundRenderer.kt`). For each pixel it takes
ARCore's depth (how far that pixel's surface is), turns it back into a point in the room with the camera's pose and
lens, and looks that point up in the map; the likely height (the locator's, give or take at least half a metre)
fades it above and below. Lit pixels keep their colour, tinted green to yellow. A wall or a person in front of the
source has its own depth, which lands far from the source in the map, so it stays grey and hides it, like a real
object would. Phones without depth assume every pixel is as far away as the source: the colour then shows the
direction, but nothing hides it.

![The glow on a made-up room: plain picture; glow; a pillar in front hides it; an unsure estimate; a phone without depth](glow-preview.png)

The picture above is the app's own shader run on a made-up room (`node tools/glow_preview/render.js` redraws it):
plain picture, the glow, a pillar in front (it stays grey and hides the router), an unsure estimate (wide and dim),
and a phone without depth (the pillar can't hide it).

It replaces the surface dots of 0.5–0.15, which coloured mapped points by a separate, simpler fit; the glow now
always agrees with Locate's arrow.

## Tuning the glow (0.17.0)

The first phone test of 0.16.0 found the glow close to the source (an iPad on a sofa) but often far too big, at
times over most of the room, and the marker sometimes pointing the wrong way. `GlowBenchmarkTest` measures what the
glow shows in the simulated searches (100 per radio; full tables in [glow-benchmark.md](glow-benchmark.md)):

| Bluetooth, after 30 s | 0.16.0 | 0.17.0 |
| --- | --- | --- |
| Floor clearly in colour (median) | 33 m² | 0.6 m² |
| Colour in the wrong place, source not coloured | 16% | 11% |
| Marker distance to the source (median) | 1.9 m | 1.5 m |

| Wi-Fi (connected), after 60 s | 0.16.0 | 0.17.0 |
| --- | --- | --- |
| Floor clearly in colour (median) | 72 m² | 0 m² (not sure yet) |
| Colour in the wrong place, source not coloured | 41% | 12% |
| Marker distance to the source (median) | 3.6 m | 2.3 m |
| Marker direction error (median) | 103° | 56° |

What changed:

- **The glow fades until it narrows down.** If the most likely half of the probability covers more than 8 m², the
  whole glow is faded in proportion (`HeatStyle.sureAreaM2`, `Heat.sure`): a 30 m² half shows at about a quarter
  strength (a light tint), a 100 m² cloud at under a tenth (barely visible). Early on the picture stays black and white and the card says
  *The colour appears once it's narrowed down*. Tried and rejected: a tighter 30%/70% region without fading halved
  the coloured area but made colour in the wrong place more common (16% → 26% for Bluetooth at 30 s), because the
  truth is outside a smaller region more often.
- **The marker sits on the most likely spot** (`LocateEstimate.marker`, the peak of the map) instead of the
  per-axis median, which can land between two likely spots on empty floor. The guide's arrow is unchanged (it has its
  own bearing estimate).

What it costs: the colour shows up later. For Bluetooth, colour is on screen in 21% of searches after 15 s (was
100%, mostly as a big cloud), 53% after 30 s and 87% after 90 s. Wi-Fi with RTT is unchanged: its early mistakes
are small, confident arcs (a distance ring), which fading by size can't catch.

## Where the floor is

**The estimator is at the floor for its readings.**
- The Cramér–Rao bound is the smallest error any unbiased method could reach with exactly the same readings
  (`Crb` in `LocateSim.kt`). It is computed with the locator's own model: correlated shadowing, unknown strength,
  exponent and body loss.
- At 90 s, the median bound is 0.4 m for Bluetooth and 0.4 m for round-trip time. The locator gets 0.3 m and 0.4 m.
- It can dip below the bound because the prior and the median make it slightly biased, which the bound doesn't cover.
  It can't do meaningfully better with the same readings: a cleverer formula has nothing left to squeeze out.
- Remaining gains have to come from better readings, which is what the guide is for.

**Why the readings can't be much better on a stock phone:**
1. **Shadowing.** Walls and furniture shift the signal by about 6 dB, and that offset stays similar over about 2 m.
   The strength drops about 11 dB for every factor e (2.7×) in distance (n ≈ 2.6). So one spot can only tell the
   distance to within about ±50% (6/11.3 ≈ 0.53 in ln-distance).
   - Readings only add up when they are ~2 m apart. A 90-second search covers 15–25 such spots, which gives
     ±10–14% of the distance: about 0.3–0.5 m at 3 m, which is what's achieved.
   - Taking more readings in one place doesn't help.
2. **Where the energy comes from.** Behind a wall, most of the signal arrives through the doorway or bounces off
   things, not in a straight line. The body-shadow direction then points along that path, typically tens of degrees
   off. Following it still leads to the source, which is why the arrow is reliable from a distance but the last
   metre needs a walk.
3. **Android's update rates.**
   - The connected Wi-Fi's strength is refreshed every ~3 s.
   - Scans are throttled to 4 per 2 minutes unless you turn that off in Developer options.
   - Bluetooth adverts arrive 3–7 times a second, and round-trip-time pings ~3 times a second.
   - That is why plain Wi-Fi is far behind the other two. With round-trip time the distance error is set by the
     ranging itself (about 1 m per ping, plus about 1 m of multipath bias behind walls), and the locator reaches it.
4. **No direction-finding antennas.**
   - Phones have one antenna per band, so they can't measure angle of arrival.
   - Bluetooth channel sounding and UWB measure distance to decimetres, but only to paired devices that support them.
   - Wi-Fi channel state (CSI) needs a rooted phone.
   - Any of these would beat this floor. None works on an unknown device with a stock phone.

**Limits of this evidence:**
- It's a simulation. The model is deliberately harder than the locator's assumptions, but real flats, phones and
  bodies will differ.
- The real test is the Locate checklist in [DEVICE-TESTING.md](DEVICE-TESTING.md).
