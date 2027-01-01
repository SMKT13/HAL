# Vimana

Personal analysis and portfolio app for **Hindustan Aeronautics Ltd (HAL)** on NSE, for Android.
Analytical and decision-support only: **Vimana never places, modifies or cancels orders.**

Package `in.smkt.vimana` · minimum Android 7.0 (API 24) · signed release APKs.

## What it does

| Tab | Contents |
|---|---|
| **Today** (home) | One screen: HAL and Nifty prices, the loss still to recover (booked, and with open trades counted) with goal and pace, your open position on a price bar with where the loss stops, and what to do next; the trend rule shows when it asks for something. Tapping "Still to recover" opens Recovery: the full figures, target month, monthly loss cap and lifetime loss |
| **Position** | Open P&L, "Where you stand" (P&L at expiry at each HAL price that matters), expandable holdings (level bar, add, close, edit, remove, alert, roll over), your exit (on a closing price, any-time price alerts, and the trend rule), and pages one tap away: what if HAL moves (what would be left at any price, how far HAL moved before, the dates ahead, then the payoff chart, table and stress test), hedge and hedge finder, rollover, "Size a trade" (the trend rule's size for your capital and risk, and the loss at your stop), position details (totals, returns by leg, open profit over 30 days, Greeks), trade plans and performance. Transaction entry, CSV import (checked against your own trades before anything is saved, and can be undone) |
| **Market** | Three pages. Price: HAL spot with day and 52-week ranges, and a chart (1D to 5Y, line or candles, averages) with your entry, the warning line, your puts and the floor drawn on it; one tap away: support and resistance (pivots and your price zones), indicators, futures with Nifty 50 and India VIX, and price history. Options: futures summary and the option chain. Company: fundamentals and news, plus financials, defence peers and shareholding when "Show extra tools" is on |
| **Ideas** | Three pages. Today: briefing windows, live or post-market briefing, the pre-market briefing and its ideas, AI briefing, briefing inputs and what followed similar days. Track record: dashboard, pre vs live vs post, your scorecard and the ledger. Tools: your own ideas, backtest lab and charges. Paper only. Hidden unless Settings, "Show extra tools" is on |
| **Journal** | Your booked result as one line with what was won back and what helped or hurt, then month by month with the pace line, and the latest closed trades with their tags; one tap away: year by year, day calendar, what cost you most, and every trade (edit, void, export) |
| **Ask** (button on every screen) | Questions answered from data stored in the app, starting with ones about the screen you came from; follow-ups, past chats; Standard and Deep Research modes; optional Gemini |

Header: Alerts (inbox, and the price alerts you set) and Settings, a short list in three groups: Your rules (monthly loss cap, target month, capital, risk per trade and cost method), Data (Upstox, Gemini and privacy, backup) and Phone (alerts and widget, app lock, appearance, extra tools). A home screen widget shows the HAL price, the day's change, its range and a line of the day's prices; your P&L appears on it only if you turn that on in Settings.

Look (since 1.7.0): the HAL Equity Desk style, in Dark (default), Light or AMOLED. Fonts are bundled: DM Sans, Plus Jakarta Sans and IBM Plex Mono, all under the SIL Open Font License 1.1 (texts in `app/src/main/assets/licenses/fonts-OFL.txt`). On tablets the tabs move to a sidebar.

## Getting started

1. Install the APK: save it to **Downloads** first, then open it from the file manager (on Xiaomi/HyperOS phones installing straight from a chat app fails).
2. **Settings → Upstox market data**: paste your Upstox **Analytics token** (read-only, valid one year) and tap **Save and test**.
3. **Position**: add trades by hand or import a CSV (format below). Add earlier realised P&L as a historical entry if you want lifetime figures.
4. Optional: **Settings → Gemini**: paste an API key from Google AI Studio and turn on *Use Gemini for answers*.
5. **Settings → Backup and restore**: create a backup after entering your history, and keep the password.
6. Optional: **Settings → App lock**: ask for your fingerprint or phone PIN to open Vimana.

## Data sources

| Source | Used for | Notes |
|---|---|---|
| Upstox (Analytics token) | Quotes, live feed, candles, option chain, fundamentals, news | Primary. Read-only. Cannot read Upstox holdings or trades (Upstox requires a static IP for that). |
| NSE official MCP (`mcp.nseindia.in`) | Delayed quotes and daily history | Backup only, when Upstox fails or no token is saved. Labelled "NSE (delayed)". Personal, informational use. |
| Google Gemini | Ask Vimana answers; sorting HAL headlines (separate switch) | Optional. Off until you add a key and turn it on. |

Every value shows its source and time. Missing data is shown as **Unavailable**, never estimated, and data older than 20 minutes is marked **stale**.

Live prices stream only while the app is on screen, 09:00–15:45 IST on NSE trading days. In the background the app refreshes every 15 minutes from 08:15 to 16:30 IST on NSE trading days (so the pre-market idea and the post-market briefing have data).

## CSV import format

```
date,type,underlying,expiry,strike,side,quantity,price,charges,lot_size,notes,ref
2026-12-01,FUT,HAL,2026-12-29,,BUY,300,4927.35,0,150,,
2026-12-01,PE,HAL,2026-12-29,4400,BUY,300,29.45,0,150,,
```

Required columns: `date`, `type`, `side`, `quantity`, `price`; column order does not matter. `type` is FUT, CE, PE or EQ; `side` BUY or SELL; quantity in units (not lots). `underlying` defaults to HAL; `charges`, `notes` and `ref` are optional. Files over 10 MB are refused. Rows already imported are skipped, so re-importing the same file is safe.

A check page opens before anything is saved. For each contract you already have trades on, choose to keep yours, use the file's or add both. If you entered a lifetime loss, say whether it already includes these trades. To take an import out again: **Journal → Every trade → Undo this import**.

## Accounting rules

- One accounting engine computes every P&L figure; screens and Ask Vimana only read its results.
- Money is held in exact paise; no floating-point rounding in P&L.
- Transactions are never edited or deleted silently: a wrong entry is *voided* with a reason and kept in the audit log.
- **Edit** a trade (tap a position, or Edit in Trade history): the original is voided with your reason and the corrected trade takes its place, keeping its position among that day's trades. Expiry settlements can't be edited; void and settle again.
- **Remove position** voids only the trades of the current open position (since the contract was last flat). Earlier completed positions on the same contract, and their realised P&L, are never touched. If the open position already includes a partial close, those trades are listed and you must confirm them.
- **Lifetime loss** (Today > Still to recover): enter your net loss so far that is *not* already recorded here as trades. Editing keeps the original date unless you change it; the app warns if realised entries dated earlier might be counted twice.
- Changing between FIFO and weighted average recalculates reports; stored transactions are unchanged.
- Trades are never classified as intraday automatically.

## Strategy (Original v1)

Exit at stop-loss, T1 or T2. If T1 is reached and price falls back below T1 before T2, the exit is at T1. Each plan is evaluated as Compliant, Violation or Incomplete against the strategy version it was created under; a new version never applies retroactively.

## Exit and re-entry (Position)

One rule, on HAL's daily closes: long while the 20-day EMA is above the 50-day EMA. The card under Position > Your exit reads your open HAL book's direction from net delta and says Hold, Exit, Re-entry allowed or Wait. While the trend is up it also shows a warning line 3 × ATR(22) under the highest close since the trend turned up; a close below it is a cue to cut leveraged size, not a change of signal. The card replays the rule on the stored prices against holding. Its timing is not proven: on HAL since 2019 it did little better than always holding a smaller position, and about 1 in 5 random timings did as well. Analysis only.

Since 1.9.1 a "Trend signal" alert fires once when the book is against the trend, when a flat book can re-enter after a fresh up-cross (within 5 days), and when a long closes under the warning line; it reaches the phone when Phone alerts is on.

Since 1.10.0 the card sizes a trade: set your capital and risk % (default 1%), and it shows the shares that keep a fall of 3 × ATR within that risk (since 1.14.1; before that it used the gap to the warning line) and what one futures lot would risk. The rule exits at the average cross, so a loss can be larger; hedges and HAL already held are not counted.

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
