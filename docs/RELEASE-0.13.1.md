# Release evidence: Vimana 0.13.1 (versionCode 18), 2026-12-11

| Gate | Result | Evidence |
|---|---|---|
| Core unit tests | 133 passed, 0 failed | `./gradlew :core:test` (local) and CI |
| App tests (Robolectric) | 49 passed, 0 failed, 6 screenshot tests skipped by design | `./gradlew :app:testDebugUnitTest` (local) and CI |
| Database migration | v1→v4 validated | `MigrationTest` |
| Owner's accounting fixture | All 9 figures match, plus loss-recovery figures | `SpecFixtureTest` |
| Android lint | 0 errors; 2 accepted warnings (targetSdk 36, one false positive) | `:app:lintRelease` |
| Static analysis | detekt passes against baseline (329 existing findings recorded, no new ones) | `detekt` |
| CI | Success | https://github.com/SMKT13/HAL/actions/runs/48817184697 (c9097a6) |
| Signing | Existing key; apksigner verifies v2 + v3; cert SHA-256 70:5c:b0:1a:e9:2c:be:2f:73:7c:11:3d:85:c6:41:82:2d:a4:d3:f0:85:f7:bd:a1:2e:31:04:7a:81:ca:a3:55 (unchanged) | `apksigner verify --print-certs` |
| Alignment | zipalign -P 16 OK | `zipalign -c` |
| Manifest | package in.smkt.vimana, versionCode 18, versionName 0.13.1 | `aapt2 dump badging` |
| APK SHA-256 | fe8d20a5fe95172e5997ebd781fba8b4427540d4513a21fddaa8cf3d7381a351 | `sha256sum` |

Open gates (need the owner's phone): install over 0.12.0 keeping data; remove/edit/lifetime-loss flows on device; TalkBack pass; live feed in market hours; backup/restore on device.
