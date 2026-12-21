# Vimana

Personal analysis and portfolio app for **Hindustan Aeronautics Ltd (HAL)** on NSE, for Android.
Analytical and decision-support only: **Vimana never places, modifies or cancels orders.**

Package `in.smkt.vimana` · minimum Android 7.0 (API 24) · signed release APKs.

## What it does

| Tab | Contents |
|---|---|
| **Today** (home) | HAL and NIFTY 50 tiles, the loss still to recover with a recovered bar, what would be left if you closed everything now, the pace for an optional target month, an optional monthly loss cap (off by default) as a bar, what needs attention now from your positions, plans and rules (each with a short tag), and today's idea from Ideas. Set or update your lifetime loss here. Analysis only: nothing is traded |
| **Portfolio** | Positions, Risk, Plans and Journal sections. Summary tiles, how each leg is doing ranked by return, a 30-day mark-to-market line, expandable position cards (stop and target level bar, add, close, edit, remove), transaction entry, CSV import (duplicate-safe), FIFO or weighted-average accounting, hedge and stress, rollover, trade plans with compliance, Payoff screen with what-if sliders, and Journal (P&L calendar, mistake tags, trade history, ledger) |
| **Market** | HAL spot with day and 52-week range bars, near futures, Nifty 50 and India VIX with live prices while open, price chart 1D to 5Y, daily assessment with floor pivots, technicals, F&O summary and the option chain (calls, strike, puts), fundamentals, defence peers and financials as tables, shareholding and news, in cards that fold |
| **Ideas** | Paper signals (pre-market, live and post-market), AI briefings, your scorecard, dashboard and backtest lab. Paper only |
| **Ask** | Questions answered from data stored in the app, with suggested questions and follow-ups; Standard and Deep Research modes; optional Gemini |

Header: Notifications and Settings. A home screen widget shows the HAL price and the day's change; your P&L appears on it only if you turn that on in Settings.

Look (since 1.7.0): the HAL Equity Desk style, in Dark (default), Light or AMOLED. Fonts are bundled: DM Sans, Plus Jakarta Sans and IBM Plex Mono, all under the SIL Open Font License 1.1 (texts in `app/src/main/assets/licenses/fonts-OFL.txt`). On tablets the tabs move to a sidebar.

## Getting started

1. Install the APK: save it to **Downloads** first, then open it from the file manager (on Xiaomi/HyperOS phones installing straight from a chat app fails).
2. **Settings → Upstox market data**: paste your Upstox **Analytics token** (read-only, valid one year) and tap **Save and test**.
3. **Portfolio**: add trades by hand or import a CSV (format below). Add earlier realised P&L as a historical entry if you want lifetime figures.
4. Optional: **Settings → Gemini**: paste an API key from Google AI Studio and turn on *Use Gemini for answers*.
5. **Settings → Backup and restore**: create a backup after entering your history, and keep the password.

## Data sources

| Source | Used for | Notes |
|---|---|---|
| Upstox (Analytics token) | Quotes, live feed, candles, option chain, fundamentals, news | Primary. Read-only. Cannot read Upstox holdings or trades (Upstox requires a static IP for that). |
| NSE official MCP (`mcp.nseindia.in`) | Delayed quotes and daily history | Backup only, when Upstox fails or no token is saved. Labelled "NSE (delayed)". Personal, informational use. |
| Google Gemini | Ask Vimana answers | Optional. Off until you add a key and turn it on. |

Every value shows its source and time. Missing data is shown as **Unavailable**, never estimated, and data older than 20 minutes is marked **stale**.

Live prices stream only while the app is on screen, 09:00–15:45 IST on NSE trading days. In the background the app refreshes every 15 minutes from 08:15 to 16:30 IST on NSE trading days (so the pre-market idea and the post-market briefing have data).

## CSV import format

```
date,type,underlying,expiry,strike,side,quantity,price,charges,lot_size,notes,ref
2026-12-01,FUT,HAL,2026-12-29,,BUY,300,4927.35,0,150,,
2026-12-01,PE,HAL,2026-12-29,4400,BUY,300,29.45,0,150,,
```

Required columns: `date`, `type`, `side`, `quantity`, `price`; column order does not matter. `type` is FUT, CE, PE or EQ; `side` BUY or SELL; quantity in units (not lots). `underlying` defaults to HAL; `charges`, `notes` and `ref` are optional. Files over 10 MB are refused. Rows already imported are skipped, so re-importing the same file is safe.

## Accounting rules

- One accounting engine computes every P&L figure; screens and Ask Vimana only read its results.
- Money is held in exact paise; no floating-point rounding in P&L.
- Transactions are never edited or deleted silently: a wrong entry is *voided* with a reason and kept in the audit log.
- **Edit** a trade (tap a position, or Edit in Trade history): the original is voided with your reason and the corrected trade takes its place, keeping its position among that day's trades. Expiry settlements can't be edited; void and settle again.
- **Remove position** voids only the trades of the current open position (since the contract was last flat). Earlier completed positions on the same contract, and their realised P&L, are never touched. If the open position already includes a partial close, those trades are listed and you must confirm them.
- **Lifetime loss** (Today > Loss recovery): enter your net loss so far that is *not* already recorded here as trades. Editing keeps the original date unless you change it; the app warns if realised entries dated earlier might be counted twice.
- Changing between FIFO and weighted average recalculates reports; stored transactions are unchanged.
- Trades are never classified as intraday automatically.

## Strategy (Original v1)

Exit at stop-loss, T1 or T2. If T1 is reached and price falls back below T1 before T2, the exit is at T1. Each plan is evaluated as Compliant, Violation or Incomplete against the strategy version it was created under; a new version never applies retroactively.

## Exit and re-entry (Portfolio)

One rule, on HAL's daily closes: long while the 20-day EMA is above the 50-day EMA. The card on Portfolio > Positions reads your open HAL book's direction from net delta and says Hold, Exit, Re-entry allowed or Wait. While the trend is up it also shows a warning line 3 × ATR(22) under the highest close since the trend turned up; a close below it is a cue to cut leveraged size, not a change of signal. The card replays the rule on the stored prices against holding. It was the steadiest of 7 rules tested on HAL 2019-2026; past results are not a forecast. Analysis only.

Since 1.9.1 a "Trend signal" alert fires once when the book is against the trend, when a flat book can re-enter after a fresh up-cross (within 5 days), and when a long closes under the warning line; it reaches the phone when Phone alerts is on.

Since 1.10.0 the card sizes a trade: set your capital and risk % (default 1%), and it shows the shares that keep a fall to the warning line within that risk and what one futures lot would risk.

## Building

Requirements: JDK 17+ and the Android SDK (compileSdk 37.2).

```
./gradlew :core:test :app:testDebugUnitTest   # all tests
./gradlew :app:assembleDebug                   # debug APK
./gradlew :app:assembleRelease                 # needs keystore.properties (not in git)
```

`keystore.properties` (or the `VIMANA_*` environment variables) points to the release keystore. Keep the keystore and its password safe: without them you cannot ship an update that installs over the existing app.

Layout: `core/` is pure Kotlin (money, accounting, indicators, risk, strategy, Ask engine, parsers) with JVM tests; `app/` is the Android app (Compose, Room + SQLCipher, WorkManager, OkHttp).

See [STATUS.md](STATUS.md) for verified checks, limitations and open work, [PRIVACY.md](PRIVACY.md) for data handling and [CHANGELOG.md](CHANGELOG.md) for versions.

*Not investment advice.*
