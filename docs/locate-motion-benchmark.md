# Locate with the camera vs motion sensors only: 100 simulated searches per row

Errors are medians (90th percentile in brackets), as in locate-benchmark.md.

## Bluetooth tag

| Tracking | Time | Position error | Bearing error | Distance to source | Found |
|---|---|---|---|---|---|
| Camera (AR) | 15s | 2.8 m (6.9) | 19° (71°) | 4.5 m | 8% |
| Camera (AR) | 30s | 1.9 m (6.4) | 8° (53°) | 2.6 m | 32% |
| Camera (AR) | 60s | 0.4 m (5.0) | 3° (28°) | 1.1 m | 62% |
| Camera (AR) | 90s | 0.4 m (4.4) | 3° (19°) | 0.9 m | 71% |
| Motion sensors only | 15s | 3.2 m (6.7) | 21° (70°) | 3.9 m | 11% |
| Motion sensors only | 30s | 2.4 m (6.9) | 8° (47°) | 1.8 m | 38% |
| Motion sensors only | 60s | 1.0 m (5.1) | 5° (22°) | 0.8 m | 70% |
| Motion sensors only | 90s | 1.0 m (4.7) | 5° (19°) | 0.8 m | 76% |

## Wi-Fi (connected)

| Tracking | Time | Position error | Bearing error | Distance to source | Found |
|---|---|---|---|---|---|
| Camera (AR) | 15s | 4.4 m (9.0) | 42° (125°) | 5.3 m | 3% |
| Camera (AR) | 30s | 2.9 m (9.1) | 15° (93°) | 4.0 m | 18% |
| Camera (AR) | 60s | 3.6 m (10.3) | 17° (82°) | 2.7 m | 23% |
| Camera (AR) | 90s | 2.6 m (11.1) | 10° (62°) | 2.5 m | 38% |
| Motion sensors only | 15s | 4.5 m (8.5) | 36° (127°) | 5.2 m | 6% |
| Motion sensors only | 30s | 3.0 m (7.8) | 18° (80°) | 3.7 m | 17% |
| Motion sensors only | 60s | 3.4 m (9.2) | 12° (93°) | 2.0 m | 35% |
| Motion sensors only | 90s | 3.1 m (9.7) | 11° (81°) | 2.1 m | 37% |

## Wi-Fi with RTT

| Tracking | Time | Position error | Bearing error | Distance to source | Found |
|---|---|---|---|---|---|
| Camera (AR) | 15s | 1.7 m (5.3) | 13° (43°) | 3.1 m | 12% |
| Camera (AR) | 30s | 0.7 m (2.1) | 4° (13°) | 1.0 m | 73% |
| Camera (AR) | 60s | 0.4 m (1.5) | 2° (9°) | 0.9 m | 83% |
| Camera (AR) | 90s | 0.4 m (1.4) | 2° (9°) | 0.8 m | 85% |
| Motion sensors only | 15s | 1.8 m (5.9) | 15° (53°) | 3.2 m | 15% |
| Motion sensors only | 30s | 0.8 m (2.0) | 4° (18°) | 1.0 m | 72% |
| Motion sensors only | 60s | 0.7 m (1.8) | 4° (16°) | 0.9 m | 85% |
| Motion sensors only | 90s | 0.7 m (2.0) | 5° (16°) | 0.9 m | 86% |

