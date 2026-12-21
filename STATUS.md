# Vimana: project status

Renamed from HAL Atlas on 2026-12-11 at the owner's request (app name, package and logo).

Single authoritative status. Updated after each increment.

| Item | Value |
|---|---|
| Package | `in.smkt.vimana` (standalone; unrelated to legacy `in.smkt.haldesk`; formerly `in.smkt.halatlas`, never released) |
| Version | 1.12.1 (versionCode 66) |
| Release signing | RSA-4096 key `CN=Vimana`, cert SHA-256 `70:5c:b0:1a:e9:2c:be:2f:73:7c:11:3d:85:c6:41:82:2d:a4:d3:f0:85:f7:bd:a1:2e:31:04:7a:81:ca:a3:55`; keystore kept outside the repo |
| Toolchain | AGP 9.5.3, Kotlin 2.5.0, Gradle 9.9.4, compileSdk 37.2, targetSdk 36, minSdk 24 |
| Database | Room v12 (migrations tested from v1 to v12), SQLCipher-encrypted, key wrapped by Android Keystore; schema in `app/schemas` |

## Stage progress
| Stage | State |
|---|---|
| 1 Foundation | Done: project, build, encrypted DB, navigation (5 tabs since 1.1.0: Today, Portfolio, Market, Ideas, Ask; sidebar on tablets since 1.7.0), Dark/Light/AMOLED themes in the HAL Equity Desk look (1.7.0, bundled DM Sans, Plus Jakarta Sans, IBM Plex Mono), settings |
| 2 Analysis | UI done (chart 1D–1Y candle/line + overlays, assessment, technicals, F&O + chain, fundamentals, news) reading stored data; fed by Upstox since 0.4.0 |
| 3 Portfolio | Done: transaction entry, CSV import (duplicate-safe), void with audit, historical P&L, positions, expiry settlement, hedge + payoff chart, hedge finder, stress table. Trade plans (immutable SL/T1/T2, linked entry/exit), compliance per plan, journal, performance report (overall/by setup/by strategy), rollover planner. Stage complete |
| 4 Ask Vimana | Done: on-device engine answering from stored data via the shared engines (prices, technicals, assessment, F&O, fundamentals, news, portfolio, hedge, stress, recovery, plans); Standard and Deep Research modes; optional Gemini (key encrypted on device, model configurable, default gemini-3.8-flash) with per-question consent before any portfolio data is sent, Deep Research uses Google Search grounding with cited sources; falls back to the local answer if Gemini fails; history in the encrypted DB (or cleared when history is off) |
| 5 Upstox | REST done with a read-only Analytics token entered in Settings (Keystore-encrypted): instrument lookup, quotes (spot, futures, Nifty, VIX), 5m/30m/daily candles, option chain (nearest + held expiries), fundamentals, news. Manual refresh plus WorkManager every 15 min, 08:15–16:30 IST on NSE trading days. Backup source (0.7.0, owner's choice): NSE's official MCP servers (mcp.nseindia.in, no login) supply delayed HAL/Nifty/VIX quotes and daily history only when Upstox has no token or its quotes/daily part fails; labelled "NSE (delayed)", never overwrite newer data. Live streaming (0.8.0): Upstox Market Data Feed V3 over WebSocket in ltpc mode for HAL spot, two nearest futures, Nifty and VIX while the app is on screen during 09:00–15:45 IST; hand-written protobuf decoder for MarketDataFeed.proto; ticks batched into quotes once a second as "Upstox live"; reconnects with backoff, stops on 401/403 |
| 6 QA | Backup/restore done (0.6.0): password-protected file (PBKDF2-SHA256 310k → AES-256-GCM, header authenticated) of transactions, historical P&L, plans, journal, audit log, news, Ask history and theme/cost method; never tokens or keys; restore previews counts, needs confirmation, is all-or-nothing and audited. 0.9.0: lint clean, accessibility pass (labelled controls, chart descriptions, merged label/value rows, headings), Robolectric Compose screen tests. Real TalkBack and other devices untested (no emulator) |
| Today tab (was Plan, 0.14.0; renamed and made the home screen in 1.1.0) | Done: fourth tab approved by the owner on 2026-12-12; 1.1.0 redesign approved 2026-12-15 (tabs Today, Portfolio, Market, Ideas, Ask). `core/planning/PlanningEngine` (recovery gap and pace, monthly loss cap guard, rule-based action items, price zones, loss at stop); settings for cap and target month (DataStore, in backups); Explain hands a question to Ask without sending |
| 7 Release | Docs done (0.9.0): README user guide, PRIVACY.md, CHANGELOG.md. Signed APK per version in project files |

## Verified (commands actually run)
- 2026-12-21, 1.12.1 (review fixes, dependency updates): `:core:test` 343 passed on Gradle 9.9.4 and JUnit 6.1.3 (new: split-adjusted bars with no one-year minimum give a trend signal); `:app:testDebugUnitTest` 248 run, 52 skipped, 0 failures, run twice with --rerun-tasks (new: Ask trend wording with the portfolio not loaded, Indian share grouping); before the test teardown fix one run failed in ScreensTest with "Illegal connection pointer" from "mark all read" after the activity closed, and earlier PortfolioRepositoryTest failed on a closed database; `detekt` passes after splitting one function out of PriceHistory and wrapping a long line; `:app:lintRelease` 0 errors, 2 warnings (targetSdk 36, SQLCipher 4.22.0 available; both left for a device test); release APK versionCode 66 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-21, 1.12.0 (app reorganised: Today 5 cards with folded Recovery details, Portfolio Risk "Size a trade", Market and Ideas pages, Alerts price alerts page, Settings "Your rules"; display only): `:core:test` 342 passed; `:app:testDebugUnitTest` 247 run, 52 skipped, 0 failures after fixes (new ScreensTest cases: Market pages, Ideas pages, Today cards moved, Alerts pages, Your rules; TrendCardTest: sizing note on Positions; the new Your rules test failed in full runs and on CI because it expected risk 1.00% while BackupRepositoryTest leaves 5% in the shared settings store; it now checks the rows, not that value); `detekt` failed on 4 findings (complexity in AnalysisScreen, file names, a long line, too many functions in SignalsScreen.kt), fixed by splitting the page builders into their own functions and files, passes; `:app:lintRelease` 0 errors, 6 old warnings; 14 screenshots checked by eye; release APK versionCode 65 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-21, 1.11.0 (signal on Today and in Ask; display only): `:core:test` 342 passed (AskEngineTest: exit, re-enter and position-size questions reach the private TREND topic; AskSuggestionsTest updated for the new starter); `:app:testDebugUnitTest` 239 run, 50 skipped, 0 failures (new AskTrendTest 2: Ask lines and flat book, Today card opens Portfolio); `detekt` failed on 2 findings (return count, too many functions in TodayParts.kt), fixed by moving the card to its own file, passes; `:app:lintRelease` 0 errors, 6 old warnings; Today screenshot at 320dp checked by eye; release APK versionCode 64 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-21, 1.10.0 (position size for a set risk on the Exit and re-entry card; capital and risk % in settings and backups): `:core:test` 341 passed (new RiskSize cases: shares and lots rounded down, one lot over budget, no size in a downtrend or under the warning line); `:app:testDebugUnitTest` 237 run, 50 skipped, 0 failures (new TrendCardTest cases for the sizing line and the set-capital button, BackupRepositoryTest round trip and 5% cap); `detekt` failed on 5 findings in the new code (function count, long line, return count, complex condition, magic number), fixed and passes; `:app:lintRelease` 0 errors, 6 old warnings; release APK versionCode 63 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-21, 1.9.1 (Trend signal alerts): `:core:test` 339 passed (new TrendSignalTest cases: exit long/short once per cross, no alert when waiting or holding a short in a downtrend, re-entry only within 5 days of the cross, warning line); `:app:testDebugUnitTest` 234 run, 50 skipped, 1 failure in PortfolioRepositoryTest ("uncaught exceptions before the test started": a PlanViewModel candle flow on Dispatchers.Default from an earlier test read the closed in-memory database; not in this change's code); that class re-run alone, 15 passed. New AlertRepositoryTest case (trend alert stored once, "Trend signal" and "Price alert" tags) passes; `detekt` passes; `:app:lintRelease` 0 errors, 6 old warnings; release APK versionCode 62 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-21, 1.9.0 (Exit and re-entry card on Portfolio; display only): `:core:test` 337 passed (new TrendSignalTest 8: too few bars, exposure from delta, hold/exit/re-entry/wait for long, short and flat, warning line = highest close since the trend began − 3 × ATR(22), a close under it flagged without changing the signal, replay trades and holding); `:app:testDebugUnitTest` 233 run, 50 skipped (screenshots), 0 failures (new TrendCardTest 4); `detekt` failed on 7 findings in the new code (file name, return count, long lines), fixed by splitting TrendView.kt and re-ran, passes; `:app:lintRelease` 0 errors, 6 old warnings; 2 new screenshot cases (320dp dark, 393dp light) rendered and checked by eye; release APK versionCode 61 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK. Rule cross-checked in Python on Yahoo HAL.NS closes to 21 Dec 2026: 20-day EMA 5,379.8 above 50-day 5,146.6 since 13 Oct 2026, warning line about 5,326. Not yet seen on the phone with Upstox data.
- 2026-12-19, 1.8.0 review fixes (full review of PR 23; no wrong figures found): Market worked out typical moves and the past-days study in the screen's combine, which the live feed fires every second, now once per change of daily bars (new FnoViewTest case fails on the old code, passes now); HistoryCard reuses those moves (new HistoryPaceScreenTest case); first stored month left out of the monthly grid as a part month (PriceHistoryTest updated); "1 day" plural. `:core:test` 329 passed; FnoViewTest 7, HistoryPaceScreenTest 7, AskHistoryTest 1, 0 failures; `detekt` failed on 1 finding (6-entry destructuring), fixed and passes; `:app:lintRelease` 0 errors; release APK versionCode 60 signed, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-19, 1.8.0 fourth commit (Ask "Price history" topic): `:core:test` 329 passed (AskEngineTest routes history questions and keeps them public); `:app:testDebugUnitTest` 225 run, 0 failures (new AskHistoryTest); `detekt` failed on 2 findings (complex function, long line), fixed, then re-ran detekt and the Ask tests, passes; `:app:lintRelease` 0 errors; release APK versionCode 60 signed, v2+v3 verified, cert unchanged.
- 2026-12-19, 1.8.0 third commit ("What followed similar days" on Ideas): `:core:test` 328 passed (new EventStudyTest 3: spike needs 10 sessions after it, 50-day average includes the day, breakout against the prior 252 highs); `:app:testDebugUnitTest` 224 run, 0 failures (new PastDaysCard case); `detekt` failed on 1 long line, fixed and passes; `:app:lintRelease` 0 errors; screenshot checked by eye; release APK versionCode 60 signed, v2+v3 verified, cert unchanged.
- 2026-12-19, 1.8.0 second commit (HAL against Nifty 50 in Price history; full refresh stores ~5 years of Nifty daily): `:core:test` 325 passed (new VersusIndexTest 3: beta 2 and correlation 1 for a stock moving twice the index, shared dates only, flat index); `:app:testDebugUnitTest` 222 run, 1 failure (my new test looked for "Last year" but table headers are upper case), fixed and re-ran HistoryPaceScreenTest, MarketDataRepositoryTest and ScreensTest, 0 failures; `detekt` failed on 2 findings (long function, too many functions), fixed and passes; `:app:lintRelease` 0 errors; screenshot checked by eye; release APK versionCode 60 signed, v2+v3 verified, cert unchanged.
- 2026-12-19, 1.8.0 (price history on Market, pace reality check in Loss recovery): `:core:test` 322 passed (new PriceHistoryTest 9, MoveRangesTest 6: falls and recovery sessions, year and month returns, volatility, split detection both ways, percentile as numpy, ATR, pace bands); `:app:testDebugUnitTest` 218 run, 1 failure (my new HistoryPaceScreenTest used scroll-to on a non-scrolling host), fixed and re-ran that class, 4 passed; `:app:lintRelease` 0 errors, the same old warnings; `detekt` failed on 7 findings in the new code, fixed and re-ran, passes; 3 new screenshot cases rendered and checked by eye (history 320dp dark and 393dp light, pace 320dp dark); release APK versionCode 60 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK. Not compared with real Upstox history: the Market card on the phone should match the bhavcopy study (deepest fall about −45% from the 8 Jul 2024 close).
- 2026-12-18, 1.7.5 (review fixes): `:core:test` 307 passed (new ImportTest case; PlanningEngineTest and AiBriefingParserTest check the Market wording); `:app:testDebugUnitTest` 214 run, 0 failures (44 screenshot tests skipped; new FnoViewTest midnight cases, IdeasClockTest, NotionalTextTest, RefreshWindowTest schedule text). The new tests for findings 1 to 3 fail on 1.7.4 code. `:app:lintRelease` 0 errors, 3 old warnings; `detekt` passes after moving the notional helper out of PortfolioScreen.kt (re-ran detekt, lint and that test); release APK versionCode 59 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-18, 1.7.4 (rest of the desk plan, display only): `:core:test` 306 passed; `:app:testDebugUnitTest` 209 run with screenshots on, 1 failure (PeersFinancialsScreenTest: the margin figure now also appears in the new financials table, so the old check matched two nodes); fixed by checking the labelled row itself and the selected table row, then re-ran that test class and the market tables screenshot, 0 failures (2 new screenshot cases: peers and financials tables at 320dp, a position level bar at 320dp); `:app:lintRelease` 0 errors, 3 old warnings; `detekt` passes after moving the financials table into its own file; release APK versionCode 58 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-18, 1.7.3 (Today and Ideas in the desk layout, display only): `:core:test` 306 passed; `:app:testDebugUnitTest` 207 run with screenshots on, 0 failures, and again after a final wording fix (3 new screenshot cases: Today with a cap, target and today's idea at 320dp dark and 393dp light, an Ideas idea card and tracker at 320dp; ScreensTest scrolls to the Loss recovery button, DashboardScreenTest taps the Win rate row rather than its new tile); `:app:lintRelease` 0 errors, 3 old warnings; `detekt` passes; release APK versionCode 57 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-18, 1.7.2 (Portfolio in the desk layout, display only): `:core:test` 306 passed (new LegReturnsTest, 4); `:app:testDebugUnitTest` 204 run with screenshots on, 0 failures (3 new screenshot cases: legs ranked at 320dp, 30-day card at 320dp dark and 393dp light; the expanded-position case now scrolls to the Positions card); `:app:lintRelease` 0 errors, 3 old warnings; `detekt` passes; release APK versionCode 56 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-18, 1.7.1 (Market in the desk layout, display only): `:core:test` 302 passed (new PriceRangesTest, 8); `:app:testDebugUnitTest` 201 run with screenshots on, 0 failures (new FnoViewTest case for ±6 strikes, all strikes and all columns; 3 new screenshot cases at 320 and 393dp); `:app:lintRelease` 0 errors, 3 old warnings; `detekt` passes after splitting four long functions; release APK versionCode 55 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-18, 1.7.0 (HAL Equity Desk look, display only): `:core:test` 294 passed; `:app:testDebugUnitTest` 197 run, 0 failures (33 screenshot tests skipped); new DeskLookTest (card title beside a long caption, big figure on one line, segmented control) covers the two problems seen in the first 1.7.0 screenshots and passes; 33 screenshots rendered at 320, 393 and 840dp in Dark, Light and AMOLED and checked by eye; `:app:lintRelease` 0 errors, 3 old warnings; `detekt` passes; release APK versionCode 54 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK, 10 bundled font files (775 KB) and the OFL texts present.
- 2026-12-17, 1.6.3 (fixes from the full code review): `:core:test` 294 passed; `:app:testDebugUnitTest` 182 run, 0 failures (21 screenshot tests skipped); new regression tests for loss recovery fail on 1.6.2 code and pass now; `:app:lintRelease` 0 errors, 5 warnings (3 old, 2 newer library versions available); `detekt` passes, baseline 298 → 284; release APK versionCode 53 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-15, 1.6.2: `:core:test` 284 passed; `:app:testDebugUnitTest` 175 run, 1 failure (a test fixture whose stored expiry didn't match its key), fixed and re-run with the affected tests, 0 failures (21 screenshot tests skipped); `:app:lintRelease` 0 errors, 3 old warnings; `detekt` passes; new LabelRowsTest fails on the 1.6.1 layout and passes on 1.6.2; release APK versionCode 52 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-15, 1.6.1: `:core:test` 281 passed; `:app:testDebugUnitTest` 169 run, 0 failures (18 screenshot tests skipped); `:app:lintRelease` 0 errors, 3 old warnings; `detekt` passes after three suppressions with reasons and one split function, with the affected tests re-run; release APK versionCode 51 signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-12, 0.17.0: `:core:test` 148 passed; `:app:testDebugUnitTest` 58 passed (12 screenshot tests skipped); `:app:lintRelease` 0 errors; `detekt` passes; release APK signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-12, 0.16.0: `:core:test` 148 passed; `:app:testDebugUnitTest` 58 passed (12 screenshot tests skipped); `:app:lintRelease` 0 errors; `detekt` passes; release APK signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-12, 0.15.0: `:core:test` 148 passed; `:app:testDebugUnitTest` 58 passed (12 screenshot tests skipped unless `-Pscreenshots=true`), incl. Portfolio sub-tabs and loss recovery on Plan; `:app:lintRelease` 0 errors; `detekt` passes; release APK signed with the existing key, v2+v3 verified, cert unchanged, zipalign OK.
- 2026-12-12, 0.14.0: `:core:test` 147 passed (14 new planning tests); `:app:testDebugUnitTest` 54 passed (10 screenshot tests skipped unless `-Pscreenshots=true`), including a Plan screen test (rule check shown, cap off by default, Explain only prefills Ask); `:app:lintRelease` 0 errors; `detekt` passes; release APK signed with the existing key, `apksigner` v2+v3 verified, cert SHA-256 unchanged, zipalign OK.
- 2026-12-11, 0.13.1: `:core:test` 133 passed; `:app:testDebugUnitTest` 49 passed (6 screenshot tests skipped unless `-Pscreenshots=true`); `:app:lintRelease` 0 errors; `detekt` passes against `config/detekt/baseline.xml`; release APK signed with the existing key, `apksigner` v2+v3 verified, cert SHA-256 unchanged, zipalign OK.
- CI 0.14.0 green: https://github.com/SMKT13/HAL/actions/runs/48952846301 (commit cc68ec2).
- CI: `.github/workflows/ci.yml` runs the same tests, lint, detekt and builds (unsigned release) on every push and PR. First green run: https://github.com/SMKT13/HAL/actions/runs/48812191868 (commit fc82d85, 0.13.0).
- Earlier: `./gradlew :core:test`: 116 tests, 0 failures (includes spec accounting fixture).
- `./gradlew :app:testDebugUnitTest`: 29 Robolectric tests (Compose screen tests: Analysis default with Unavailable values, Portfolio fixture P&L, Ask local answer, Settings sections, every clickable has a TalkBack label; live feed against a mock WebSocket: ticks stored, only subscribed keys, rejected token stops retrying; NSE backup: labelled quotes never replace newer data, history fills only missing days; backup round trip restores records and P&L with audit entry, wrong password changes nothing; Ask Vimana: local answer, retry on 503 overload, key/model check without generating, consent gate sends nothing, without-portfolio omits private data, share-once, deep research sources, Gemini failure fallback; DB, migration 1→2, portfolio repository incl. fixture via CSV, trade plan T1 fall-back compliance, Upstox refresh against a local fake server: storage, per-part failure isolation, GET-only with bearer token, bad-token message), 0 failures.
- `./gradlew :app:assembleRelease`: signed release APK; `apksigner verify` passes (v2 + v3), certificate matches the keystore.
- `./gradlew :app:assembleDebug`: succeeds; `aapt2` shows package `in.smkt.vimana`, label "Vimana".

- `./gradlew :app:lintRelease`: 0 errors (fixed 118 NewApi errors: java.time on API 24–25, now desugared); 2 warnings left by choice: targetSdk 36 (37 not yet adopted) and a false positive on an immutable-copy form state.

## Verified on device
- 2026-12-11: 0.2.1 release APK installed on Poco X4 Pro (HyperOS) via File Manager. Launches without crashing, all tabs and Settings open, AMOLED theme switches. Opening Portfolio opens the SQLCipher database, so encryption + Keystore key work on device (owner-reported).
- 2026-12-11: 0.5.1 Gemini key saved and Ask Vimana answers with Gemini (owner-reported).
- 2026-12-11: 0.4.0 connected to the real Upstox API with the owner's Analytics token; refresh works (owner-reported).
- Install note: Xiaomi installer fails when the APK is opened straight from a chat app; save to Downloads first.

## Not yet verified
- 1.7.5 on the phone: Market and Ask after the app stays open past midnight (tested with a controlled date in unit tests only).
- 1.7.4 on the phone: peers and financials tables with real Upstox data, the level bar on a real plan, the tablet sidebar (no tablet tested; screenshots use sample data).
- 1.7.3 on the phone: Today tiles and recovery bars with your real loss, cap and target; the briefing windows card at each time of day (screenshots use sample data and one clock time).
- 1.7.2 on the phone: Portfolio tiles, legs ranking and the 30-day card with your real positions and recorded days (screenshots use sample data).
- 1.7.1 on the phone: Market day and 52-week range bars with live Upstox data, option chain layout with a real chain (screenshots use sample data).
- 1.7.0 on the phone: the desk look and bundled fonts on HyperOS (screenshots only so far, rendered by Robolectric at 320dp, 393dp and 840dp).
- 1.6.3 on the phone: loss recovery card with trades before the start date, "(earlier day)" option marks, settlement charges, database recovery screen (can't be triggered on purpose without breaking the key).
- 1.1.0 calm look, Today home and expandable position cards on the phone.
- 1.2.0 Journal (P&L calendar, trade tags) and the v11→v12 upgrade on the phone (covered by an automated migration test).
- 1.3.0 Payoff screen and what-if sliders.
- 1.4.0 Ask suggestions and follow-ups; folding Market cards.
- 1.5.0 Home screen widget (placing it, resizing, updates on HyperOS).
- 1.6.0 Motion (rolling figures, ring fill, detail screen slides).
- 1.6.2 label rows on the phone (checked by layout tests at 320, 393 and 600dp and by screenshots).
- 1.6.1 review fixes on the phone: backup restore with settings, CSV import of a large file, the widget after a failed start, and TalkBack on rolling figures.
- Plan tab on the phone (0.14.0), including with real positions and plans.
- 0.13.0 install over 0.12.0 on the phone (database v3→v4 migration is covered by the automated migration test).
- Position removal, trade edit and lifetime loss flows on the phone.
- Live streaming against the real Upstox feed with the Analytics token (protocol from Upstox docs and proto file; tested against a mock server).
- NSE backup on the phone (parser tested on payloads captured live from mcp.nseindia.in on 2026-12-11).
- Backup and restore on the phone (file picker on HyperOS).

- No emulator on the build machine (no KVM); TalkBack, upgrade and other Android versions untested.

## Code review (2026-12-21, 1.12.0), fixed in 1.12.1
No high or medium defects; nothing in accounting, stored data or privacy. Low: (1) trend signal waited for 250 stored days though the rule needs 51 and Ask said 51; (2) Ask said "No HAL position" when the portfolio had not loaded; (3) share counts in western grouping; (4) capital dialog gave no reason for a greyed-out Save; (5) risk % shown with the phone's decimal format; (6) lint: mutable list in Compose state, unused icon; (7) six Dependabot updates open since 18 Dec; (8) an order-dependent test failure from screen work outliving the test database. All fixed. Left open on purpose: SQLCipher 4.22.0 and targetSdk 37 (need a test on the phone; unit tests do not run SQLCipher), branch protection and Dependabot alerts (GitHub settings, owner only).

## Code review (2026-12-18, 1.7.4), fixed in 1.7.5
The owner asked for a full review of the code and repo and for every bug found to be fixed. No high-severity findings; no accounting or stored-data defects. Each fix has a regression test; the tests for 1, 2 and 3 were also run against the 1.7.4 code and failed there, as expected:
1. Medium: Market and Ask read today's date once, when the screen was created. Left open overnight, an expired option expiry stayed listed (and was picked by default), and the day range, pivots and peers' 1Y change kept the old day. Both flows now follow `istDates()` (FnoViewTest).
2. Medium: DD-MM-YYYY and DD/MM/YYYY dates used Java's lenient resolver, so 31-04-2026 was saved as 30-04-2026. Now strict (ImportTest).
3. Low: the Ideas header clock froze at the first minute drawn (IdeasClockTest).
4. Low: Settings described the refresh as weekdays 9:00 to 15:45; the worker runs 08:15 to 16:30 on NSE trading days (RefreshWindowTest).
5. Low: the net delta notional put the minus sign after ₹ (NotionalTextTest).
6. Low: three messages named the old Analysis tab; README described the Today ring and a Portfolio path that no longer exist (PlanningEngineTest, AiBriefingParserTest).

## Code review (2026-12-15, 1.6.0), fixed in 1.6.1
Review: https://claude.ai/artifact/QTXz6DSUP1oVf3hGWsPRnJ. No high-severity findings. The owner asked for all of them to be fixed:
1. The widget could crash the app if the database failed to open. It now shows "Open Vimana to update".
2. Restore said "nothing changed" if settings failed after the records were saved; it now says the records were restored. Restore also clears a monthly loss cap or target month the backup did not have.
3. Backup files are capped at 50 MB, read without loading anything larger.
4. Portfolio chains and daily marks now move to the new day at IST midnight without reopening the app.
5. CSV import and export no longer run on the main thread; imports over 10 MB are refused.
6. Payoff "loss left" now takes off the charges already paid to open; closing charges are still not included.
7. After the nearest expiry, later options keep their time value instead of being settled at intrinsic.
8. Shares and later futures keep today's price gap to the near future in payoff and in the stress table.
9. A refresh no longer hides cancellation behind the widget update.
10. Notifications are marked read when you leave the screen, not when the phone rotates.
11. Gemini model names are checked (letters, digits, dots, dashes) before any call.
12. Rolling figures expose only the new value to TalkBack.
13. The restore spinner no longer stays on if a restore is cancelled.
14. The recovery target month is checked against the IST month.

## Code review (2026-12-11, 0.9.1)
Fixed:
- After a futures expiry the old contract's cached quote was still picked as "near futures" (alphabetical choice), so hedge, stress, Analysis and Ask would have used a dead contract's price. Now only unexpired contracts are used.
- Option quotes had no previous close, so "Today's P&L" was always unavailable while holding options. Previous close is now read from the option chain.

## Audit (2026-12-11, 0.13.0)
See docs/AUDIT.md. Fixed: D1 position removal voided completed cycles; D2 lifetime-loss edit reset its date; D3 corrected trades lost same-day order; D4 settlements editable; D5 no double-count warning.

## Open defects
- None known.

## Risks
- Keystore key loss makes the database unreadable and the app fails at start; no in-app recovery yet (would need a data reset; owner decision). Keep encrypted backups.
- Option quotes carry fetch time (the chain API gives no trade time), so they don't turn "stale" after the close.

## Known limitations
- Trade-plan evaluation uses daily candles and treats entry as 09:15 IST, so the entry-day candle (dated 00:00) is excluded: a stop-loss hit on the entry day itself is not seen.
- A plan's realised P&L comes from FIFO matching across all trades in that instrument; if non-plan trades in the same contract are open at the time, the matched lots may include them.
- Gemini answers each question on its own (no memory of earlier turns in the conversation).
- The Analytics token cannot read Upstox holdings, positions or trades from a phone (Upstox requires a static IP for those), so broker sync is not available; trades are recorded by manual entry or CSV import.
- Live streaming runs only while the app is open; in the background data is as fresh as the last 15-minute refresh. Live mode has no volume, so volume comes from the REST refresh.
- Plans store dates only (no time): entry treated as 09:15 IST, exit as 15:30 IST; same-day plans with only daily candles evaluate as Incomplete.

## Outstanding requirements
- TalkBack and wider device testing.

## Spec gaps (2026-12-11, 0.10.0)
- Debt/equity: Upstox balance sheet exposes total assets/liabilities only, no borrowings line; not shown rather than approximated.
- Order book and order announcements: no permitted read-only source found (Upstox and NSE MCP have none; NSE/BSE websites would be scraping).
- Peer market cap (Analysis peers table): Upstox gives only sector market cap and NSE MCP quotes have no market cap or share count, so the column shows Unavailable (0.30.0).
- EBITDA: Upstox income statement gives revenue, operating profit and net profit only; EBITDA is shown as Unavailable rather than approximated (0.30.0).
- Shareholding is now shown from Upstox share holdings (0.30.0); quarterly EPS is not provided (annual EPS only).
- Official HAL/NSE/BSE announcements: same; news comes from Upstox news API only.
- Broker portfolio sync: Analytics token cannot read holdings without static IP; manual/CSV entry.
- Not yet verified on device: notifications, market status, live feed, backup/restore, NSE fallback, TalkBack, upgrade install.
