# Locate benchmark: 200 simulated searches per row

Errors are medians (90th percentile in brackets). Bearing = how far the arrow is off, seen from where the search started (3 m or more from the source).
"Found" = you are within 1.5 m of the source. CRB = the lowest position error any unbiased estimator could reach with the same readings.

## Bluetooth tag

| Method | Time | Position error | Bearing error | Distance to source | Found | Has answer | CRB (median) |
|---|---|---|---|---|---|---|---|
| Before: AR dots + old fit | 15s | 3.3 m (7.2) | 73° (90°) | 3.4 m | 19% | 59% | 2.5 m |
| Before: AR dots + old fit | 30s | 1.6 m (5.8) | 9° (90°) | 1.8 m | 40% | 94% | 1.3 m |
| Before: AR dots + old fit | 60s | 1.2 m (5.5) | 7° (58°) | 1.4 m | 54% | 99% | 0.9 m |
| Before: AR dots + old fit | 90s | 1.0 m (5.9) | 7° (55°) | 1.2 m | 56% | 100% | 0.7 m |
| After: guided search + new locator | 15s | 2.9 m (7.0) | 17° (75°) | 4.0 m | 10% | 98% | 4.5 m |
| After: guided search + new locator | 30s | 1.7 m (5.9) | 6° (45°) | 2.1 m | 40% | 98% | 1.5 m |
| After: guided search + new locator | 60s | 0.4 m (5.0) | 3° (28°) | 0.9 m | 67% | 98% | 0.5 m |
| After: guided search + new locator | 90s | 0.3 m (4.6) | 3° (22°) | 0.8 m | 75% | 99% | 0.4 m |
| Old fit, guided walk | 15s | 4.0 m (7.5) | 90° (90°) | 4.0 m | 10% | 1% |  |
| Old fit, guided walk | 30s | 2.0 m (7.6) | 90° (90°) | 2.1 m | 40% | 45% |  |
| Old fit, guided walk | 60s | 1.0 m (5.3) | 12° (90°) | 0.9 m | 67% | 68% |  |
| Old fit, guided walk | 90s | 0.9 m (4.3) | 11° (90°) | 0.8 m | 75% | 72% |  |
| New locator, old walk | 15s | 2.1 m (5.4) | 11° (50°) | 3.4 m | 19% | 98% |  |
| New locator, old walk | 30s | 1.4 m (4.8) | 7° (37°) | 1.8 m | 40% | 100% |  |
| New locator, old walk | 60s | 1.1 m (4.4) | 5° (24°) | 1.4 m | 54% | 100% |  |
| New locator, old walk | 90s | 1.0 m (4.4) | 4° (22°) | 1.2 m | 56% | 100% |  |

Honesty of the new display (should be near 68%): truth inside the arrow's arc 63%, inside the distance range 67%.

## Wi-Fi (connected)

| Method | Time | Position error | Bearing error | Distance to source | Found | Has answer | CRB (median) |
|---|---|---|---|---|---|---|---|
| Before: AR dots + old fit | 15s | 3.9 m (7.9) | 70° (116°) | 4.0 m | 11% | 65% | 4.1 m |
| Before: AR dots + old fit | 30s | 2.7 m (6.6) | 20° (93°) | 2.9 m | 25% | 98% | 2.8 m |
| Before: AR dots + old fit | 60s | 2.7 m (6.5) | 18° (84°) | 2.6 m | 27% | 100% | 2.0 m |
| Before: AR dots + old fit | 90s | 2.5 m (6.1) | 16° (79°) | 2.4 m | 33% | 100% | 1.7 m |
| After: guided search + new locator | 15s | 4.7 m (9.3) | 39° (133°) | 5.2 m | 3% | 100% | 6.9 m |
| After: guided search + new locator | 30s | 2.9 m (9.2) | 15° (98°) | 4.0 m | 18% | 100% | 3.9 m |
| After: guided search + new locator | 60s | 3.9 m (10.6) | 16° (83°) | 2.9 m | 24% | 100% | 1.4 m |
| After: guided search + new locator | 90s | 2.9 m (11.1) | 10° (69°) | 2.3 m | 38% | 100% | 0.8 m |
| Old fit, guided walk | 15s | 5.0 m (9.2) | 90° (90°) | 5.2 m | 3% | 48% |  |
| Old fit, guided walk | 30s | 2.8 m (8.0) | 20° (97°) | 4.0 m | 18% | 93% |  |
| Old fit, guided walk | 60s | 2.0 m (7.3) | 11° (71°) | 2.9 m | 24% | 99% |  |
| Old fit, guided walk | 90s | 1.3 m (5.9) | 8° (54°) | 2.3 m | 38% | 99% |  |
| New locator, old walk | 15s | 3.3 m (7.7) | 20° (102°) | 4.0 m | 11% | 100% |  |
| New locator, old walk | 30s | 2.6 m (6.8) | 16° (77°) | 2.9 m | 25% | 100% |  |
| New locator, old walk | 60s | 2.4 m (6.5) | 12° (62°) | 2.6 m | 27% | 100% |  |
| New locator, old walk | 90s | 2.5 m (6.2) | 11° (49°) | 2.4 m | 33% | 100% |  |

Honesty of the new display (should be near 68%): truth inside the arrow's arc 51%, inside the distance range 70%.

## Wi-Fi with RTT

| Method | Time | Position error | Bearing error | Distance to source | Found | Has answer | CRB (median) |
|---|---|---|---|---|---|---|---|
| Before: AR dots + old fit | 15s | 3.3 m (7.4) | 45° (90°) | 3.6 m | 12% | 67% | 1.0 m |
| Before: AR dots + old fit | 30s | 2.1 m (5.9) | 15° (67°) | 2.2 m | 30% | 98% | 0.7 m |
| Before: AR dots + old fit | 60s | 1.7 m (5.5) | 10° (54°) | 1.8 m | 39% | 100% | 0.6 m |
| Before: AR dots + old fit | 90s | 1.5 m (5.5) | 9° (52°) | 1.8 m | 46% | 100% | 0.6 m |
| After: guided search + new locator | 15s | 1.7 m (5.7) | 13° (45°) | 3.2 m | 13% | 100% | 1.7 m |
| After: guided search + new locator | 30s | 0.7 m (2.3) | 3° (15°) | 1.0 m | 69% | 100% | 0.6 m |
| After: guided search + new locator | 60s | 0.4 m (1.8) | 2° (10°) | 0.9 m | 81% | 100% | 0.5 m |
| After: guided search + new locator | 90s | 0.4 m (1.7) | 2° (9°) | 0.8 m | 82% | 100% | 0.4 m |
| Old fit, guided walk | 15s | 3.2 m (6.7) | 90° (90°) | 3.2 m | 13% | 9% |  |
| Old fit, guided walk | 30s | 1.1 m (3.9) | 19° (90°) | 1.0 m | 69% | 59% |  |
| Old fit, guided walk | 60s | 0.9 m (3.1) | 13° (90°) | 0.9 m | 81% | 64% |  |
| Old fit, guided walk | 90s | 0.9 m (3.2) | 11° (90°) | 0.8 m | 82% | 64% |  |
| New locator, old walk | 15s | 1.3 m (3.5) | 7° (32°) | 3.6 m | 12% | 100% |  |
| New locator, old walk | 30s | 1.0 m (2.3) | 5° (17°) | 2.2 m | 30% | 100% |  |
| New locator, old walk | 60s | 0.9 m (2.0) | 4° (15°) | 1.8 m | 39% | 100% |  |
| New locator, old walk | 90s | 0.8 m (1.7) | 3° (14°) | 1.8 m | 46% | 100% |  |

Honesty of the new display (should be near 68%): truth inside the arrow's arc 46%, inside the distance range 44%.

