# HAL Atlas: project status

Single authoritative status. Updated after each increment.

| Item | Value |
|---|---|
| Package | `in.smkt.halatlas` (standalone; unrelated to legacy `in.smkt.haldesk`) |
| Version | 0.1.0 (versionCode 1) |
| Toolchain | AGP 9.5.3, Kotlin 2.5.0, Gradle 9.6.0, compileSdk 37.2, targetSdk 36, minSdk 26 |
| Database | Room v1, SQLCipher-encrypted, key wrapped by Android Keystore; schema in `app/schemas` |

## Stage progress
| Stage | State |
|---|---|
| 1 Foundation | Done: project, build, encrypted DB, navigation (3 tabs), dark/AMOLED theme, settings |
| 2 Analysis | Core calculations done (indicators, assessment, derivatives summary). UI and data feeds not started |
| 3 Portfolio | Core done (accounting, hedge, payoff, stress, hedge finder, strategy compliance). Summary card wired. Entry/import UI not started |
| 4 Ask Atlas | Not started |
| 5 Upstox | Not started |
| 6 QA | Not started |
| 7 Release | Not started |

## Verified (commands actually run)
- `./gradlew :core:test`: 72 tests, 0 failures (includes spec accounting fixture).
- `./gradlew :app:testDebugUnitTest`: 3 Robolectric DB tests, 0 failures.
- `./gradlew :app:assembleDebug`: succeeds; `aapt2` shows package `in.smkt.halatlas`, label "HAL Atlas".

## Not yet verified
- App has not been launched on a device or emulator (build machine has no KVM).
- SQLCipher encryption is not exercised by JVM tests (native library); needs on-device test.

## Open defects
- None known.

## Outstanding requirements
- Analysis UI: charts (candlestick/line, 1D–1Y, overlays), technicals, F&O, fundamentals, news.
- Portfolio UI: transaction entry, CSV import, positions, hedge, hedge finder, stress, rollover, journal, performance.
- Ask Atlas: context engine, Standard/Deep Research, Gemini (opt-in), consent, history.
- Upstox read-only OAuth, quotes, candles, instruments, option chain, WebSocket, WorkManager refresh.
- Backup/restore, Room migration tests, TalkBack and device testing, release signing and verification.
