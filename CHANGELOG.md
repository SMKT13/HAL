# Changelog

## 1.24.1 (2027-01-01): fixes from a full review
- Ask: "Should I exit or re-enter HAL now?" starts with your own exit on a closing price and where HAL's last close stands against it. Before, it gave only the 20/50-day trend rule, which could say "Hold the long" after HAL had closed below your exit. The AI briefing gets the same line (extra tools only), and only if you agree to share your positions.
- Ask: "How much loss is left to recover?" gives the loss left, booked and with open trades counted. Before, it gave only the HAL price needed, and "not available" when no future was open.
- An unreadable reply from Gemini falls back to the answer from your phone. It could close the app.
- An entry Upstox sends in the wrong form is skipped. It could close the app on a refresh.
- No change to stored data or the database version.

## 1.24.0 (2027-01-01): every section reviewed, one home for each thing
- Today: "Still to recover" now also says what is left with your open trades counted. When a price is missing it says so instead of guessing. The trend rule shows here only when it asks for something, or when its prices are old; otherwise it stays on Position.
- "Your HAL story" is gone as a page of its own. Its parts moved to where you would look for them:
  - Past, your result as one line, opens Journal.
  - Ahead, with the price slider and the dates, is Position > What if HAL moves. The payoff chart, the −20% to +20% table and the stress test are one tap further.
  - "Still to recover" opens Recovery: the figures, target month, this month against your loss cap, and your lifetime loss.
- Position: everything about getting out is under Your exit. "Exit on a closing price" is set there, and the any-time alert is now called a price alert, so the two no longer share a name.
- The pages under Position are in two groups: Look closer and Change your position. Hedge shows how many lots have a put. Position details joins totals, returns by leg, open profit over 30 days and Greeks.
- Journal no longer repeats the loss cap, open profit and trade plans. The cap is on Recovery, the others under Position.
- Settings: your rules in your own words moved to Your rules, and Cost method to your data.
- Nothing you entered changes, and no feature is removed. No change to stored data or the database version.

## 1.23.1 (2026-12-31): fixes from a full review
- Exit on a closing price: once a close above your step-up price has moved the exit up, changing one of the prices keeps it up. Before, any change put the exit back at the first, lower price without saying so. It still starts again from the first exit when you raise or remove the step-up price, or open a new position.
- Saving the same prices from Settings after a new entry now counts closes from that entry, as it already did from Your HAL story.
- "Has no stop-loss plan" no longer shows for long HAL futures or shares when an exit on a closing price is set.
- The settings, the blocked alerts notice and the empty Notifications page now name the closing-price alert too.
- Ask: "What happens at -10%?" brings up the stress test.
- Empty lists or a missing expiry date in Upstox's replies are handled as missing data. The backtest page could close the app on one (extra tools only).
- Live ideas wait for a one-minute bar to finish before calling it a break, win rates are rounded instead of cut, and the option chain behind an idea follows the date past midnight (extra tools only).
- Backups include the day the exit moved up; older backups still restore. No change to the database version.

## 1.23.0 (2026-12-31): Ahead, how far HAL could move and what that leaves
- "Your HAL story" has a third view, Ahead. Slide HAL to any price and see what would be left to recover if you closed everything when your last contract ends.
- For each day a contract of yours ends, it shows where the middle 8 of 10 past outcomes would put HAL, how often HAL ended below your exit, and how often it reached the price that brings you back to zero. This counts HAL's own moves over the same number of trading days in the stored prices. It is not a forecast.
- The line now runs on past today with that range. The part you are looking at is drawn strong, the rest faint.
- Dates that matter: when your contracts end, Budget day (its usual date) and the legal deadline for HAL's next results.
- It assumes you hold everything and ignores your exit rule. A bought option that ends earlier counts as ended worthless, and a later one without its time value.
- No change to stored data or the database version.

## 1.22.0 (2026-12-31): Past, your result as one line
- "Your HAL story" now opens on one line: your booked result from the first trade, the lowest point, and a dot for today. The dot counts open positions when all of them have a price.
- New: Past, beside Now. It shows how much you have booked back since the lowest point, the kind of trade that made most and the one that lost most in a financial year, and what all your puts came to. Tap a row for Year by year or Every trade.
- Booked results only, after charges. What open positions were worth on past days is not known, so the line does not show it. A lifetime loss entered as one figure counts on its own date and is named below.
- No change to stored data or the database version.

## 1.21.0 (2026-12-31): your HAL story, and an alert on the closing price
- The page behind "Still to recover" is now "Your HAL story". It starts with where you are today (booked and open together), then your exit, how many lots have a put and until when, and the trend rule.
- New: exit on a closing price. Enter the HAL close to get out below and, if you like, a higher close that moves that exit up. Vimana checks once a day after the close, alerts you on the phone, and puts it first under Do next while the position is open. Prices during the day never trigger it. No levels are built in.
- Closes count from when you save the levels or open the position, whichever is later. Rolling to the next month on the same day changes nothing.
- "Your rules": write your trading rules in your own words on the same page.
- HAL's closing price is stored the same evening. Upstox adds a day to its daily prices only the next morning, so the trend rule and its alerts used to be a day behind with Upstox; both now work from about 15:50. The next morning's official price replaces it.
- The monthly loss cap, target month and full recovery figures are still on the page, below. The exit levels are also in Settings, Your rules.
- An idea is checked for expiry against the app's own clock everywhere (extra tools only; no visible change).
- Backups include the levels and your rules. Restoring an older backup leaves them as they are. No change to the database version.

## 1.20.2 (2026-12-29): market hours since 7 December, and fixes from a full review
- The app knows NSE's hours since 7 December 2026: HAL futures and options trade until 15:45, and the day's closing price comes from the closing auction, known by 15:50. Before, it used 15:30 for both, so it called the market closed while futures still traded and could store the day's price before the final close was known, which the 20/50 rule and the chart read.
- The post-market idea now comes at 15:50 instead of 15:40, and on expiry day the current contract is used until 15:45 (extra tools only).
- Prices after 15:30 no longer hide missing ones when an idea is scored.
- "Added at a worse price while losing" works with the weighted average cost method too. Before, only FIFO showed it.
- On expiry day an option's delta and theta count the hours left instead of treating the option as already ended. On other days they change very slightly.
- A manual refresh, and working out ideas, no longer run on the screen's own thread.
- Dates keep English month names whatever the phone's language, like the rest of the app.
- Settling an expired contract says which price to enter: the settlement price on the contract note, which since 7 December is HAL's average price from 15:00 to 15:30 and not the day's close.
- No change to stored data or the database version.

## 1.20.1 (2026-12-26): fixes from the end-to-end review
- The Manage sheet of a holding scrolls, so "Remove position" and every trade's Edit can be reached however many trades there are.
- The holiday list loads by itself when this year's is missing. Before, only a manual refresh loaded it, so from 1 January the app would have used the old year's list: 26 January would have counted as a trading day, and the trend rule would have read as out of date the day after. Until the new list is there, Market says that holidays are not known and one missing day is allowed.
- An alert appears on the phone as soon as it is stored. Before, leaving the app during a check could leave it in the app's list only.
- After the close on expiry day, the post-market idea is for the next contract, and an idea never entered before its contract ends now expires. Before, it waited for good and blocked later ideas (extra tools only).
- When Upstox closes the live price connection, the app reconnects within seconds instead of showing Live without new prices for about 40 seconds.
- Closing "Share your portfolio with Gemini?" without choosing puts your question back in the box.
- "Undo this import" says what happens if you closed an imported position by hand.
- The widget leaves out the line from 09:00 to the open instead of ending the last session's line at a pre-open price.
- No change to stored data or the database version.

## 1.20.0 (2026-12-26): check a trade history before importing it, and undo it
- Importing a CSV now opens a check page first: how many trades, their dates, the result before and after charges, and any rows that can't be read. Nothing is saved until you tap Import.
- If the file has a contract you already have trades on, the page asks what to do: keep yours, use the file's, or add both. It keeps yours when they look like the same trades, so nothing counts twice.
- If you entered a lifetime loss, the page asks whether it already includes these trades. If it does, the figure moves by the same amount, so your total stays right.
- "Undo this import" in Journal, Every trade takes out the imported trades and puts back anything they replaced, including your lifetime loss figure.
- New Journal page "Year by year": futures, options, charges and the result after charges for each financial year.
- "Every trade" now shows every entry, one financial year at a time. It used to stop at 200.
- No change to the database version. Backups from earlier versions still restore.

## 1.19.0 (2026-12-26): new logo, and a widget with the day's chart
- New logo: a V made of two wings, the right one climbing, in the app's own colours. A round icon no longer cuts part of it off.
- The home screen widget shows HAL's price, the day's change, the day's range and a line of the day's prices against yesterday's close (the dashed line). Made narrow, the line moves under the price. It uses the app's current colours.
- The line is left out when the stored prices have a gap of more than 30 minutes before the latest price, so it never draws a guess.
- "Show my P&L on the home screen widget" works as before and is still off by default. When on, your figures take the place of the day's range, or of the line on a narrow widget. A widget too short for them leaves them out.
- The widget list on the phone shows a picture of the widget with sample figures.
- No change to stored data or the database version.

## 1.18.0 (2026-12-26): your levels on the chart, short Settings list (new layout, step 3 of 3)
- Market's chart draws your own prices across it: your entry, the trend rule's warning line, the options you hold and the floor where the loss stops. They are the same prices as "Where you stand" on Position. A level too far away to fit is named under the chart instead. "Your levels" turns them off.
- The chart's title now says what the trend rule says, and Refresh sits beside it.
- The Price page is shorter. Support and resistance (pivots and price zones), Indicators, "Futures, Nifty and VIX" and Price history are one tap away. The session's previous close, open, high, low, volume and your P&L are under "Futures, Nifty and VIX".
- The F&O page is now called Options. Nothing on it changed.
- Settings is a short list in three groups: Your rules, Data and Phone. Each row shows its current value, and says so if Android blocks alerts or the last refresh had a problem.
- A backup, token check or download now carries on if you go back to the Settings list while it runs.
- No change to stored data or the database version.

## 1.17.0 (2026-12-26): Today on one screen, Journal tab, Ask button (new layout, step 2 of 3)
- Today is shorter. It shows HAL and Nifty on one line, what is still to recover with your goal and pace, your open position on a price bar with where the loss stops, what to do next, and the trend rule. Each opens its page with one tap.
- The full recovery figures, target month and monthly loss cap are on a new Recovery page. Tap "Still to recover" to open it.
- "Do next" replaces "Needs your attention". It lists the most serious three first; the rest are behind "Show more".
- Journal is now its own tab: booked result since you started, a bar for each month with the pace line, this month against your cap, and the latest closed trades, which you can tag there. The day calendar, tag costs, 30-day open profit, trade plans and every trade are one tap away.
- "What cost you most" on its own page now covers all closed trades; the one with the day calendar still covers the chosen month.
- Ask is a button at the top of every screen instead of a tab. Its first questions are about the screen you came from. What you typed is kept if you go back, and earlier chats are under Past chats.
- No change to stored data or the database version.

## 1.16.0 (2026-12-26): one Position page (new layout, step 1 of 3)
- The Portfolio tab is now Position. Its Positions, Risk and Plans pages are one page. Journal is unchanged and still beside it.
- New at the top, "Where you stand": what you make or lose if HAL ends at each price that matters. It lists the price that recovers all losses, your break-even, your entry, HAL now, the trend warning line, where your puts start and where the loss stops. Results are at expiry, before charges.
- Holdings: one short row for each, futures first. Tap one for its plan, quantity, delta, charges and the same buttons as before.
- Your exit: the trend rule, and an exit level for the futures. Tap Set to get an alert when HAL reaches it; it uses the price alerts Vimana already had. If you have a trade plan, its stop is shown.
- Tools, one tap away: What if HAL moves (payoff and stress test), Hedge, Roll to a later month, Size a new trade, Greeks and exposure (with the lifetime totals), How each leg is doing, and Trade plans.
- Fixed: the "Payoff at expiry" card showed only the lowest break-even, which could be far below the price. The ladder shows the one near the price, and What if HAL moves lists them all.
- Fixed: Market said "Today" beside a price from an earlier day.
- No change to stored data or the database version.

## 1.15.3 (2026-12-26): blocked alerts warning and keyboard fixes
- Phone alerts: when Android blocks Vimana's notifications, Today and Settings now say so, with a button to Android's notification settings. Before, stop, target, price and trend alerts were dropped with no message, even with the switch on. Android 13 and later block notifications until you allow them.
- If you refuse Android's question, the switch stays on and the warning shows until you allow notifications or turn the switch off.
- Ask: the empty strip between the question box and the keyboard is gone.
- The keyboard no longer covers fields or results on the other screens, such as Size a trade and the Gemini model in Settings.
- No change to stored data or the database version.

## 1.15.2 (2026-12-24): fixes from the line-by-line review
- Exchange holidays: Today and Market now show the market as closed on NSE holidays, and Today no longer calls the last close stale on a holiday or over a long weekend.
- Expired contracts: from the day after expiry, Today asks you to settle the contract in Portfolio, Positions. Its last day's move is no longer added to "Today" P&L every day until you do, and the daily P&L history keeps recording.
- Other ways to hedge: uses the options that last as long as your futures, not the nearest expiry, and says when a strike has not traded today.
- Expiry reminders and the rollover planner say that stock futures and options held to expiry settle in shares.
- "Today" P&L (Portfolio, Market, the widget, Ask) and the price tiles on Today show the date of the last session when it isn't today's.
- Trade plans: if the price jumps past your stop or target, an exit between the opening price and your level now counts as following the plan. Closed plans are judged again with this rule; no trade or P&L changes.
- Backup: if Android closes Vimana while you choose the file, it now says the backup was not saved.
- Saving a trade from Market now says it was saved, or why not.
- Settings: says that news sorting and the AI briefing also use your Gemini key, and lists all the alerts the phone switch covers. Price zones boxes have their spacing back.
- No change to stored data or the database version.

## 1.15.1 (2026-12-23): the app lock keeps your open work
- When the lock closed after a minute away, a chosen backup file was forgotten, a CSV file still being read was not imported, and open forms (edit, void, settle, price alert, roll over, plan exit, note, close or add to a position) closed and lost what you had typed. They now come back after you unlock.
- Not kept, on purpose: passwords, the Upstox token and the Gemini key you were typing.

## 1.15.0 (2026-12-23): optional app lock
- New switch, Settings, App lock, "Unlock with fingerprint", off by default. When on, Vimana asks for your fingerprint or your phone's PIN when it opens and after 1 minute or more in another app.
- While locked, none of your data is drawn, and what you had open comes back after you unlock.
- The recent-apps list no longer shows Vimana's screen while the lock is on. Before Android 13 this also blocks screenshots.
- Turning the lock on or off needs your fingerprint or PIN. The phone must have a screen lock. If you later remove the phone's screen lock, Vimana opens without asking.
- Alerts and the home screen widget still show while locked. The setting belongs to the phone, so backups do not include it.
- One new permission, USE_BIOMETRIC. Android checks the fingerprint; Vimana never sees it. No change to stored data or the database version.

## 1.14.2 (2026-12-23): fixes from the screen review
- Hedge gap: when your puts expire before your futures, Hedge coverage and Max expiry loss now say "Only until" that date, and the Payoff and Hedge cards say how much is unprotected and until when. They used to show 100% with no warning. Ask Vimana says it too.
- The Exit and re-entry card no longer calls its rule "the steadiest of 7". It says the timing is not proven, after a test against random timing and against simply holding less.
- Tappable text inside cards ("Show option chain", "Refresh", "Tag this trade" and others) is now blue, so it no longer looks like ordinary text.
- The bell and settings buttons have their full border again; the corners were cut off.
- Futures and options shows its expiry as "25 Jan" and the time of its prices in full. The realised ledger shows dates as "8 Nov 2026".
- No change to stored data, database version or any existing calculation.

## 1.14.1 (2026-12-23): fixes from the signal stress test
- Size a trade: the size no longer explodes when HAL is close to the warning line (it could suggest 45 lots per ₹10 lakh). It now always uses a fall of 3 × ATR, and the position is never worth more than your capital.
- Size a trade also says that the loss can be larger than planned, because the rule exits when the averages cross, and that your hedge and the HAL you already hold are not counted.
- A short position in a downtrend is no longer shown in green as "Hold the short". The card says the rule was never tested for shorts.
- Out-of-date daily prices: the signal now says so, with the date, and gives no size and no trend alert until prices are refreshed. The Today card always shows the date of the daily close it uses.
- HAL's daily prices are saved even when the futures request fails, and NSE's backup now also fills them during background refreshes.
- An expired option that you have not settled yet no longer hides your position's direction. If the direction cannot be worked out, the card says "check your book" instead of treating you as having no position, and a fresh trend change sends an alert.
- Ideas: the 60-idea paper test counts one morning idea a day, not every copy of the same setup, and shows how uncertain the average still is.
- The trend rule itself is unchanged. No stored record or database version changes.

## 1.14.0 (2026-12-23): sort HAL news with Gemini Decision 2 (optional)
- New switch, Settings, AI and privacy, "Sort HAL news with Gemini", off by default. It needs a Gemini key and "Use Gemini for answers".
- When on: each headline of the last week gets a label (Order, Results, Dividend, Company, Analyst view, Price move, Other) and whether it looks like real company news. Market shows important news first, routine headlines no longer create alerts, and possible event days use the labels.
- Only headline text is sent, never your portfolio. If Gemini fails, news and alerts work as before.
- Labels are not used in any price, P&L or signal calculation. No database change.

## 1.13.3 (2026-12-23): live far month in the roll planner, no future dates
- Rollover planner: the far-month future is now in the live feed too. Before, in market hours a live near price was compared with a far price from the last refresh.
- If the two prices are still more than 2 minutes apart (the far month trades less often), the card shows both times and says the roll cost may be off.
- A trade, CSV row, plan entry or exit, lifetime loss or historical P&L dated in the future is refused with a message. Records already stored are not changed.
- No change to calculations, stored data or database version.

## 1.13.2 (2026-12-22): rollover planner prices near to far
- Portfolio Risk: the rollover planner now prices the roll from the near month to the far month (December to February). It used to price near to next (December to January). The card also shows both months and their prices.
- If the far month has no quote, the card says so instead of using another month.
- No change to the Roll over dialog, stored data or database version.

## 1.13.1 (2026-12-22): fixes from the end-to-end code review
- Trade plans: a plan now closes when its position is closed from the position card, rolled over or settled at expiry. It used to stay open, with stop and target alerts and "needs attention" items for a position you no longer held. Plans already stuck open are corrected too. With FIFO their result now counts in the plan report; with weighted average the P&L is left blank because the lots are merged. Portfolio P&L is unchanged.
- "Add plan" on a position you already hold says that saving also records a new trade and adds to that position.
- Show extra tools: reopening the app on Ideas no longer jumps to Today while the setting is still being read. The setting is now in backups.
- Ask: a question sent as the screen opens waits for your data, instead of answering "no transactions recorded".
- Daily prices: today's daily bar is stored only after the 15:30 close, so an unfinished day cannot reach the trend signal.
- Numbers keep a decimal point in every phone language. Two outdated notes on Ideas corrected.
- No stored record or database version changes.

## 1.13.0 (2026-12-21): extra tools behind a switch
- New Settings switch under Appearance, "Show extra tools", off by default. Off hides the Ideas tab (daily briefings, AI briefing, track record, backtest lab), Today's idea card, and Market's Defence peers, Financials and Shareholding and order book cards. The app then has four tabs: Today, Portfolio, Market and Ask. Turn it on to get everything back.
- Ideas are still issued and scored in the background while hidden, so the track record keeps building. Nothing is deleted.
- Portfolio Risk: "Hedge" and "Hedge finder" are one card; the alternatives are under "Other ways to hedge".
- Ideas: "Best time for each briefing" moved from Today to Track record.
- No change to any calculation, stored data or database version.

## 1.12.1 (2026-12-21): fixes from the full code and repo review
- Exit and re-entry signal (Portfolio, Today, alerts and Ask) now needs only the 51 daily closes the rule uses. It used to wait for about a year of stored prices (the history card's minimum), while Ask said 51 were enough.
- Ask: when the portfolio has not loaded yet, the trend answer says so instead of saying you have no HAL position.
- Size a trade: share counts use Indian grouping (1,23,456); the capital dialog says why Save is greyed out; Settings shows risk as "1%" or "1.5%" like the dialog, whatever the phone's language.
- New trade plan form keeps its fields in an immutable list (Android lint warning); an unused icon is removed.
- Libraries: AndroidX Core 1.20.0, Activity Compose 1.13.1, JUnit 6.1.3 (tests only), Gradle 9.9.4; CI actions checkout 7.0.1, setup-java 6.3.0, setup-gradle 6.5.0, upload-artifact 7.0.2 (the six open Dependabot updates).
- Tests: UI tests now let a closed screen's background work finish before closing their database. That work used to fail the next test now and then ("uncaught exceptions before the test started").
- No change to any calculation, stored data or database version.

## 1.12.0 (2026-12-21): the app reorganised, one job per tab
- Same five tabs and every feature; cards moved to where they are used, and nothing is shown twice.
- Today: 9 cards become 5. "This month" and the full "Loss recovery" card are now one folded "Recovery details" card under the hero (open until a lifetime loss is set). When the monthly cap is reached the hero says "Stop trading this month". "Explain with Ask Vimana" is now an "Ask about today" chip under the price tiles. Price zones moved to Market; Size check moved to Portfolio.
- Portfolio: Positions keeps summary, positions, legs and exit and re-entry. Payoff and exposure are on Risk, with a new "Size a trade" card that joins the trend rule's position size (capital and risk %) and the loss-at-stop check from Today. The 30-day mark-to-market line is on Journal. Price alerts moved to the Alerts screen and sample data to Settings.
- Market: three pages, Price (hero, chart, overview, assessment with pivots, your price zones, price history), F&O and Company (fundamentals, financials, peers, shareholding, news). Company cards start open; Price history stays folded.
- Ideas: three pages, Today (header, windows, briefings, the day's ideas, AI briefing, inputs, what followed similar days), Track record (dashboard, pre vs live vs post, your scorecard, ledger) and Tools (your own ideas, backtest lab, charges).
- Alerts (the bell): Inbox and Price alerts pages. Settings: new "Your rules" (monthly loss cap, target month, capital, risk per trade, cost method; the Accounting card is folded into it) and the sample data card under Backup.
- Display only: no change to any calculation, stored data or database version.

## 1.11.0 (2026-12-21): the exit and re-entry signal on Today and in Ask
- Today: a small "Exit and re-entry" card under "Needs your attention" shows the signal (Hold, Exit, Re-entry allowed or Wait) with the same headline as Portfolio, and a note when a long closed under the warning line. Tap it to open Portfolio.
- Ask: questions such as "Should I exit HAL now?", "When to re-enter?" or "How many shares for my position size?" are answered from the card's figures: your book's direction, the signal, both averages and the last cross, what would change it, the warning line and the rule's past results. "Should I exit or re-enter HAL now?" is a suggested question when you hold positions. It counts as your own data, so Ask asks before sending it to Gemini.
- Portfolio and Today work the signal out from one shared source. No change to stored data, P&L, or database version.

## 1.10.0 (2026-12-21): position size for a set risk
- Exit and re-entry card: set your trading capital and risk per trade (default 1%) with "Set your capital to size a trade". While HAL's trend is up, the card shows how many shares keep a fall from the close to the warning line within that risk, what one futures lot would risk in rupees and as % of capital, and how many whole lots fit (or that one lot is over the budget). Shares and lots are rounded down. With the trend down, or HAL already under the warning line, it says why there is no size.
- Capital and risk are saved on the phone and in encrypted backups. Restoring an older backup clears the capital and sets risk back to 1%. Risk is limited to 0.01% to 5%.
- No change to trades, P&L, or database version.

## 1.9.1 (2026-12-21): alert when the exit and re-entry signal changes
- Alerts now include a "Trend signal" when your open HAL book is against the trend (exit a long when the 20-day average closes below the 50-day, exit a short when it closes above), when you have no HAL position and the trend turned up in the last 5 days (re-entry allowed), and when a long closes under the warning line. Each fires once per trend change and position direction, so it doesn't repeat every refresh. It comes as a phone notification when Phone alerts is on in Settings, and always in the Alerts list.
- Alerts list: price alerts are tagged "Price alert"; they were tagged "News".
- Checked with each refresh and with the live price alert check; it uses daily closes only, so it changes at most once a day. No change to stored data, P&L, or database version.

## 1.9.0 (2026-12-21): when to exit and when to re-enter HAL
- Portfolio, Positions, new "Exit and re-entry" card under "How your legs are doing". It reads the direction of your open HAL book (net delta; when an option has no delta yet, futures and shares only) and says Hold, Exit, Re-entry allowed or Wait from one rule: be long while HAL's 20-day EMA is above its 50-day EMA on the daily close, exit when it closes below, re-enter when it closes back above. A short is told to exit when the trend turns up. It shows both averages, the date and close of the last cross, and how far apart the averages are.
- While the trend is up it also shows a warning line, 3 × ATR(22) under the highest close since the trend turned up, and roughly what your book would move by there from its net delta. A close below it is flagged as a cue to cut leveraged size; it does not change the signal, because a full exit there did worse on HAL's 2019-2026 history (about 20% a year against about 31% for the trend rule alone).
- The card replays the same rule on the stored HAL daily prices (long only, 0.12% charges each side) and shows its return, number of trades, wins and worst fall next to simply holding.
- Why this rule: of 7 rules tested on HAL 2019-2026 (holding, 200-day average, 20/50 EMA, 50-day breakout with an ATR trail, pullbacks, RSI(2) dips, fixed 5%/10% stop and target), the 20/50 EMA rule was the steadiest across 2019-22, 2023-26 and the last two years. Daily closes only, so the signal changes at most once a day. Analysis only; nothing is placed or closed.
- No change to stored data, P&L, or database version.

## 1.8.0 (2026-12-19): HAL price history and a reality check on the recovery pace
- Market, new "Price history" card (folded at first, opens with a tap): how far HAL is below its closing high, the deepest fall, a typical day and month, every fall deeper than 15% from a closing high with how many sessions it took to get back, a year-by-year table (return, worst fall, volatility) and a monthly returns grid. Worked out from the daily prices already stored from Upstox (about five years), with the same definitions as the "HAL bhavcopy study 2021–2026", so the two can be compared.
- Today, Loss recovery: under the target pace, "Is this pace realistic?" turns the rupees needed per day and per month into the HAL price move they need with one futures lot (lot size from Upstox), and shows how often HAL has moved that far in a day or in 21 sessions: Often, Sometimes, Rarely or Almost never. It is a best case (the whole move caught in your favour, before charges) and arithmetic on past prices, not a forecast.
- Market, Price history, "Against Nifty 50": HAL and Nifty returns, beta (HAL's typical % move for a 1% Nifty move), correlation, and how HAL did on days Nifty fell more than 1%, for the last year and the whole period. The full refresh now loads about five years of Nifty 50 daily prices (it loaded 60 days, which nothing else used); the table needs about six months of shared sessions.
- Ideas, new "What followed similar days" card under the briefing inputs: on HAL's heavy-volume days (over 2.5× the 50-day average) and closes above the prior 52-week high, how often HAL was higher 10 or 20 sessions later and by how much on average, with a "Last day" tag when the last stored day is one of them. Background only; ideas stay paper-only and the rules are unchanged.
- Ask: a new "Price history" topic answers questions such as "What is HAL's deepest drawdown in its history?" or "What is HAL's beta and correlation to Nifty?" from the same figures (falls and recoveries, each year, best and worst month, typical moves, against Nifty, heavy-volume and 52-week-high days). It holds no portfolio data, so it never asks before sharing with Gemini.
- If the stored daily prices before 28 Sep 2023 are not adjusted for the ₹10 → ₹5 face-value split (the close before is about twice the open after), the history halves them first. Data that is already adjusted is left alone.
- Needs about a year of daily prices; with less, both say so instead of showing a figure. No change to stored data, P&L, or database version.
- Review of the 1.8.0 code: Market no longer works out typical moves and the past-days study again on every live price (once a second with the live feed on); they are worked out once each time the daily prices change. The monthly grid leaves out the first stored month, which was a part month measured from whatever day the data starts. A fall that recovered in one session reads "1 day", not "1 days".

## 1.7.5 (2026-12-18): fixes from the full code review
- Market and Ask no longer keep yesterday's date when the app stays open overnight: an expiry that has passed drops off the option chain at midnight, and the day range, pivots and the peers' 1Y change move to the new day. Before, this needed the app to be closed and reopened.
- Dates typed as DD-MM-YYYY or DD/MM/YYYY (trade entry, CSV import, plans) are checked strictly: a day that doesn't exist, such as 31-04-2026, is refused. Before, it was quietly saved as 30 April.
- The Ideas header clock moves on while the screen is open; it used to stay at the minute the screen was first drawn.
- Settings now states the real refresh schedule (08:15 to 16:30 IST on NSE trading days, live prices 09:00 to 15:45 while open), taken from the schedule itself.
- Net delta's rupee value puts the sign before ₹ ("≈ −₹14.57 L"), like every other amount.
- Messages that still said "Analysis tab" now say Market tab. README describes the current Today, Portfolio and Market screens.
- No change to any stored data, calculation of P&L, or database version.

## 1.7.4 (2026-12-18): the rest of the desk plan
- Market, Defence peers: a desk table with a small upper-case header, a line under every row, figures in mono and the HAL row tinted.
- Market, Financials: quarterly or yearly as a segmented control, then a table with the metrics as rows and the latest four periods as columns (three on narrow phones). Tap a row to chart that metric; the chosen row is tinted. Values with no permitted source stay "Unavailable".
- Portfolio, an expanded position: the stop and targets bar is now the desk's level bar, red from stop to entry, green from entry to the last target, a tick at entry and at T1, a dot at the last price, and SL, T1 and T2 under it.
- Tablets: the sidebar shows HAL's price and day change under the app name and NIFTY 50 at the bottom.
- Ideas tracker: the type and period filters are segmented controls; the mode filter keeps its scrolling chips because its six choices do not fit across a phone.
- Display only: no change to any calculation, stored data or database version.

## 1.7.3 (2026-12-18): Today and Ideas in the desk layout
- Today opens with two tiles, HAL and NIFTY 50, each with its price and today's change (tap for Market).
- The recovery card shows what is still to recover in large figures, your starting loss and what has come back, a "Recovered" bar that fills in, what would be left if you closed everything now, your target month, the amount needed per month, and this month's loss against your cap as a bar (when a cap is set).
- Needs your attention: each item has a short tag on the right (No stop, Near stop, Near target, Expiry, Near cap, No price and so on), with a line between items.
- Today's idea shows a Paper only tag, Buy or Sell, the contract, entry, stop (red) and both targets (green), and "Open in Ideas".
- Ideas opens with a header: the time, the market state, the paper-only rule with how many ideas are scored so far, and Update now.
- New "Best time for each briefing" card: pre-market, live morning, live afternoon and post-market windows with their hours and what each is for, marked Prime now, Done, Next or Later on a trading day; a banner for the current window, a caution time or a holiday; "Find a live idea" when the market is open.
- Idea cards: the entry zone on its own row, then stop-loss, risk per lot and both targets with their reward : risk as a grid.
- Tracker dashboard: tiles for net after charges, win rate, entries triggered and scored out of 60 above the formula rows. The comparison table is now "Pre vs live vs post" with short column names, figures in mono and a line under every row.
- Tags (Long, Market open, No stop) use the text font; figures in tags stay in mono. One-word segment labels shrink to fit instead of breaking inside the word ("Post-market").
- Display only: no change to any calculation, stored data or database version.

## 1.7.2 (2026-12-18): Portfolio in the desk layout
- Summary card: open P&L on top, then desk-style tiles for open legs (with gross quantity), net delta (with the rough rupee value of that delta), invested premium, lifetime realised, lifetime net, hedge coverage and max expiry loss. A lone last tile spans the row.
- New "How your legs are doing" card: the best leg if it is making money and the weakest if it is losing, each with lots, entry → last price, return and P&L, then every priced leg ranked by return with a bar either side of zero. Return = unrealised P&L before charges ÷ what the leg cost to open (premium, or futures value at entry). Legs without a price are counted and left out, never guessed.
- 30-day mark-to-market card: a running-total line (green above zero, red below) from the daily snapshots already recorded, tap a day to see that day's P&L and the running total, and tiles for best day, worst day, total and green/red days. Days the app was not refreshed stay blank.
- Stat tile labels take a second line on narrow phones instead of losing their last word, and notes under a figure are set in the text font when they are words.
- New calculations `LegReturns` and `MtmHistory.running` / `greenRedDays` (core, with tests). Display only: no change to stored data or database version.

## 1.7.1 (2026-12-18): Market in the desk layout
- Price card: big price and day change, then today's range and the 52-week range as bars with the price marked, and previous close, open, day high and day low. The day range uses today's 5-minute bars and the live price; the open is shown only when the 09:15 bar is stored; the 52-week range needs a full year of stored daily prices. Otherwise each shows "Unavailable" with the reason.
- Chart card: segmented range picker, Line or Candles, Averages, the change over the chosen range, and the open, high, low and close of the bar you touch. The big price above no longer changes while you touch the chart.
- Futures & options: tiles for the chosen expiry's future and basis, put-call ratio (OI and volume), max pain and ATM IV with the ATM strike. Expiries are a segmented picker.
- Option chain in the desk layout: calls on the left, strike in the middle, puts on the right, open-interest bars, in-the-money cells shaded, the ATM row marked. Shows the 6 strikes either side of the money or all strikes, with OI and price only or every column (change in OI and IV too). Tapping a strike still offers to track a CE or PE leg.
- Assessment: floor pivots (S2, S1, pivot, R1, R2) of HAL spot from the last completed session, with the date.
- Values that are words (for example "long build-up") are no longer set in the monospaced number font; figures still are. Stat tiles shrink a long figure to fit instead of cutting it.
- New calculation `PriceRanges` (core, with tests). Display only: no change to stored data or database version.

## 1.7.0 (2026-12-18): HAL Equity Desk look
- New look taken from the HAL Equity Desk web app: slate colours, flat cards with a thin border and 12dp corners, emerald for gains, red for losses, sky blue for indicators and links, amber for warnings.
- Three bundled fonts (no download at run time): DM Sans for text, Plus Jakarta Sans for headings and IBM Plex Mono for every figure, so prices and P&L line up. Licences (SIL Open Font License 1.1) are in the app at assets/licenses/fonts-OFL.txt.
- Main buttons are solid white with dark text (dark text on light in the Light theme). Sub-section and chart range pickers are now one segmented bar. Tags (Long, Short, Check, Info) are small bordered chips.
- Top bar shows "Vimana / screen" with square bordered buttons and a thin line under it. Bottom tabs keep the same five tabs; the chosen one is white on a slate pill.
- Tablets and wide foldables (600dp and wider) get a sidebar like the desk's instead of the icon rail.
- Light and AMOLED themes use the same slate palette (AMOLED keeps a pure black ground).
- Big figures (recovery amount, Market price, open P&L) shrink to fit on one line on narrow phones; card captions move under the title when both don't fit.
- Display only: no change to any calculation, stored data or database version.

## 1.6.3 (2026-12-17): fixes from the full code review
- Loss recovery now adds up: starting loss − recovered = still to recover. Trades recorded with a date before your carried-forward loss are added to the starting loss (the carried-forward figure is for history not entered as trades), and the card says how the starting loss is made up. Lifetime P&L and "still to recover" are unchanged; starting loss and progress can change if you have such trades.
- Today's P&L snapshot (30-day history) is saved only when every open position has a price from today's session (09:15 IST or later). Before the open, or after a refresh that failed, nothing is saved, so yesterday's move is never stored under today.
- Option prices from the chain keep an earlier time when the strike has not traded today, and the position sheet shows "(earlier day)" with a note. Such a price no longer counts as today's.
- If the phone can't unlock the encrypted database (for example the key store was reset), Vimana shows a recovery screen instead of crashing on every start. "Start with an empty app" renames the old files aside (nothing is deleted); then restore your backup from Settings.
- Rollover uses the later contract's own lot size when NSE has revised it, and refuses a quantity that is not whole lots. Each expiry's option chain now stores that expiry's lot size; signals use the nearest expiry's.
- A trade that flips a position (long to short in one sell) is labelled "Reversal" in the realised list, not "Partial exit".
- Recovery pace per month and per trading day now come from one calculation, rounded up to the rupee, on every screen.
- Expiry settlement takes optional charges (STT on exercise or delivery, from your contract note); they count in realised P&L.
- CSV import reads notes with line breaks and files that start with a byte-order mark (as Vimana's own exports do). Rows that match trades you removed are reported apart and not added back.
- Restoring a backup keeps this phone's own audit entries made after the backup (no duplicates).
- Fewer full replays of the trade ledger per update (the realised list reuses the summary's ledger).
- Repo: widget test made reliable (two redraws touched the widget manager at once), GitHub Actions pinned to commits, Gradle download checksum, Dependabot updates, detekt baseline trimmed (298 → 284), README/STATUS refresh hours corrected (08:15–16:30 IST).
- No database version change.

## 1.6.2 (2026-12-15): label rows fixed on narrow screens
- Rows with a label and a value no longer squeeze the label into a column one letter wide when the value is long (seen on Ideas → Briefing inputs for "Defence peers" and "Your open positions"). Short values stay beside their label; long values now go on their own line under it, at full width.
- The same layout is used for every label and value row: value rows across the app, briefing inputs, dashboard metrics, payoff sliders and "P&L then", journal tag costs and the ideas ledger.
- Open positions in Briefing inputs and price alerts now show readable names (for example "HAL 4400 PE 29 DEC +300") instead of internal keys. Each name stays whole on its line.
- Display only: no change to any calculation, stored data or database version.

## 1.6.1 (2026-12-15): fixes from the 1.6.0 code review
- The widget no longer crashes the app if the database can't be opened. It shows "Open Vimana to update" instead.
- Backup restore: if settings fail after the records are restored, the message now says so instead of "nothing was changed". A loss cap or target month that was off in the backup is now cleared on the phone. Files over 50 MB are refused before they are read. The spinner no longer sticks if a restore is cancelled.
- Portfolio moves to the new day at midnight (IST) without reopening the app, so an expired option chain and the 30-day P&L window update on their own.
- CSV import and export run off the main thread, so a large file no longer freezes the screen. Imports over 10 MB are refused.
- Payoff: "loss left would be" now takes off the charges already paid to open the legs and says it is before closing charges. After the nearest expiry, later options keep their time value. Shares and later futures keep today's price gap to the near future, here and in the stress table, so those figures can move slightly.
- Notifications are marked read when you leave the screen, not when the phone rotates.
- Gemini model names are checked (letters, digits, dots and dashes) before any call.
- TalkBack reads only the new figure while a number rolls.
- The recovery target month is checked against the IST month.
- STATUS and README brought up to date (version, database v12, five tabs, widget).
- No database version change.

## 1.6.0 (2026-12-15): motion
- Key figures roll when they change: up when they rise and down when they fall. This applies to the HAL price on Market, open P&L on Portfolio and "Still to recover" on Today. A refresh now shows which way each one moved. Nothing moves while you scrub the chart or when a figure stays the same.
- The recovery ring on Today fills in when it first appears.
- Settings, Payoff and Notifications slide in from the side and slide back out. Tabs still cross-fade.
- If "Remove animations" is turned on in the phone's settings, all of this is skipped and changes show at once.
- Display only: no change to any calculation, stored data or database version.

## 1.5.0 (2026-12-15): home screen widget
- New Vimana widget for the home screen. It shows the HAL price, the day's change in green or red, and when the price was stored. If the price is from an earlier day, the widget shows that date. Tap the widget to open Vimana.
- To add today's P&L and loss left, turn on Settings → "Show my P&L on the home screen widget". It's off by default, because anyone who sees your home screen can read the widget.
- The widget never fetches data or wakes the phone by itself. It updates after each refresh, including the 15-minute background refresh during market hours, and whenever you leave the app.
- No change to any calculation, stored data or database version.

## 1.4.0 (2026-12-15): smarter Ask suggestions and folding Market cards
- Ask opens with "Try asking" questions picked from what the app holds. Questions about your positions, hedge, loss recovery, plans or option chain appear only when that data exists.
- After each answer, a row of follow-up questions based on what you just asked replaces the fixed list. Questions already asked in the chat are not offered again.
- Market cards for Futures & options, Fundamentals, Defence peers, Financials, Shareholding and Material developments now fold. Tap a card's title to open or close it. Futures & options and Material developments start open, and the rest start folded. The phone remembers your choice. Overview and Assessment always stay open.
- Display only: no change to any calculation, stored data or database version.

## 1.3.0 (2026-12-15): payoff chart with what-if sliders
- New Payoff screen for all open HAL legs together. Open it from "See payoff and what-if" on Portfolio, in Positions or Risk.
- The chart shows P&L at expiry across HAL ±20%, with a dashed line for the chosen day before expiry, the current price and breakevens. Above it are max profit, max loss and breakeven.
- What-if: move the price slider (±20%) and the days slider (today to expiry) to see P&L then, and how much loss would be left to recover if you closed everything at that point. A strip shows P&L for −5%, −2%, +2% and +5% on the chosen day.
- At expiry is exact. Before expiry is a Black-76 estimate with current implied volatility held fixed; if an option has no price, only the expiry payoff is shown. Charges are not included.
- Read only: no change to stored data or database version.

## 1.2.0 (2026-12-15): journal with P&L calendar and mistake tags
- Portfolio has a new Journal section, which replaces History. At the top is a month calendar of booked P&L per day, net of charges: green for a winning day and red for a losing one, with a stronger colour for a bigger day. Tap a day to see its trades. Above the calendar are the month's net, win days and charges.
- Tag any closed trade, for example "No stop-loss", "Late exit", "FOMO entry", "Oversized", "Averaged a loser", "Revenge trade", "Exited too early" or "Followed plan". "What cost you most" adds up the net result of each month's trades by tag, worst first.
- Tags are notes only. They never change any P&L, and each one added or removed is written to the audit log. Editing a trade keeps its tags. Tags are included in backups.
- The realised ledger and full trade history are now at the bottom of Journal.
- The database moves to version 12, which adds one new empty table. Existing data is unchanged. A phone on 1.2.0 can't go back to 1.1.0 without restoring a backup.

## 1.1.0 (2026-12-15): calmer look and a Today home screen
- New look: flat dark cards on a near-black ground with one green accent, in place of the glowing navy and cyan. Light and AMOLED themes follow the same style. The price chart line is green when the period is up and red when it is down.
- Tabs are now Today, Portfolio, Market, Ideas and Ask. Plan became Today and is the screen the app opens on. Analysis is now Market and Signals is now Ideas. Nothing was removed.
- Today opens with a ring showing how much of your lifetime loss is recovered, the amount still to recover and the loss cap left this month. Then the HAL price, what needs your attention, and today's paper idea. Tap the price for Market or the idea for Ideas. Opening Today does not check for a new idea on its own.
- Portfolio positions now open in place when tapped. If a trade plan exists, a bar shows where the price sits between its stop and first target. You also see delta, days to expiry and whether a plan is set, with buttons for Alert (or Add plan), Manage and Roll. Manage opens the same position sheet as before (add, close, edit, remove).
- Portfolio sections and chart ranges are now chips.
- No change to any calculation, stored data or database version.

## 1.0.2 (2026-12-14): fixes from an outside audit
- Privacy (H1): an AI briefing sent your open positions inside its market data even when you chose "Without positions". Positions now go only in the portfolio section, which is sent only with your consent. A regression test goes through the real briefing builder and checks the request sent to Gemini.
- Tracker (H2): a signal still open at contract expiry never closed, because an expired contract gets no later prices. That blocked every later signal of the same kind. Scoring now uses today's date, so an open trade closes at the last bar on expiry day once that day has passed.
- Live feed (H3): a corrupted message with a negative or oversized length could put the decoder in an endless loop. It is now rejected.
- The Upstox token and Gemini key you type are no longer kept in the screen's saved state (M2).
- A cancelled refresh or backup no longer shows up as an error (M6).
- The Signals tab stops its work while the app is in the background (M7).
- When Upstox sends "no data", that now counts as empty instead of showing "NullPointerException" (M8).
- Adding a P&L entry and its audit record are saved in one step (M10).
- New AI post-market ideas are open for one session, the same as rule-based ones (M12). Ideas already stored are unchanged.

## 1.0.1 (2026-12-14): sixth code review
- Likely cause of the missing pre-market idea: before 09:15, the request for today's one-minute bars can fail. When it did, the daily bars the pre-market rule needs were not saved either, because both were in the same step. Daily bars are now saved in their own step, first. There is a regression test with a simulated pre-open failure.
- The live price feed no longer connects on NSE holidays. It used to skip weekends only.
- The Signals tab now builds its plan, briefings and ledger off the main thread, so the screen shouldn't stutter while they are worked out.
- "No trade today" can no longer fail when the rule gives no reason.

## 1.0.0 (2026-12-14): code rewrite, same features
- Same screens, features and rules as 0.31.2. The code has been rebuilt piece by piece and is now organised by feature: every ViewModel, database table and large screen has its own file.
- Database v11. A removed historical P&L entry now keeps its reason, and the removal and its audit record are saved together in one step. Before, they were two separate saves. Upgrading from v10 keeps all data, and this is tested.
- If alerts, signals or the daily P&L step fails during a refresh, the reason now appears in the refresh status instead of being hidden.
- Upstox, NSE, Gemini and backup errors keep their original cause, and parsing errors are caught narrowly.
- Removing a P&L entry that was already removed now says so instead of reporting success.
- Note: once 1.0.0 has opened the database, 0.31.x can't open it. To go back, restore from a backup.

## 0.31.2 (2026-12-14): bug fix, pre-market idea
- Bug: on the phone no pre-market idea appeared, and nothing said why. The check stopped quietly when data was missing, and an error during it was swallowed.
- The Pre-market briefing card now starts with "Today's idea:" and the plain result of the last check, with its time. That is either the idea was issued, or the reason it wasn't: market closed, too early (from 08:15), past 15:20, option chain not loaded, no HAL future price, daily prices behind, or no trade today with the rule's reason.
- An error during the check is now shown instead of hidden.
- Opening the Signals tab now runs the check on stored data straight away, so it doesn't depend on the background refresh, which HyperOS may stop.
- No change to the rule, scoring or stored data. 5 regression tests added.

## 0.31.1 (2026-12-13): fixes (feature freeze)
- Background refresh now skips NSE trading holidays as well as weekends. Until the holiday list is loaded, only weekends are skipped. The code comment now matches the real window, 08:15 to 16:30.
- Plan, Size check: the lot size fills in from the latest Upstox option chain instead of a fixed 150, and says where it came from. You can still type your own.
- The APK now ships ARM libraries only (arm64-v8a, armeabi-v7a), dropping about 4.5 MB of x86 libraries that phones don't use.
- No changes to accounting, data or the database.

## 0.31.0 (2026-12-13): Equity Desk integration, step 7 of 7 (polish)
- Tabular figures on every text style, so prices, Greeks and P&L line up in columns.
- Negative numbers now use a true minus sign (−) everywhere, and gains carry an explicit +. Greeks, deltas, % changes and points all go through one Indian-format helper.
- Error and warning messages on the new screens (lab, AI briefing, manual ideas, alerts, rollover, trade and plan dialogs, financials) are now announced by TalkBack when they appear. Card titles were already headings.
- Tablets and wide screens (600 dp and up) get a side navigation rail instead of the bottom bar. Phones are unchanged.
- No changes to accounting, data or the database.

## 0.30.0 (2026-12-13): Equity Desk integration, step 6 of 7 (peers and financials)
- New Defence peers table on Analysis: HAL, BEL, MAZDOCK, SOLARINDS, BDL and COCHINSHIP.
  - Columns: price, 1D %, 1Y %, market cap, P/E and ROE. HAL is highlighted.
  - Tap a column heading to sort, and tap again to reverse. TalkBack reads the sort state (sorted ascending, sorted descending or not sorted). Unavailable values always sort last.
  - Values come only from Upstox: quotes, a year of daily candles, and each peer's key ratios. 1Y % = (price − close a year ago) ÷ close a year ago.
  - Market cap shows Unavailable, because neither Upstox nor NSE gives a per-company figure.
- New Financials card: bar charts of revenue, operating profit, operating margin, net profit (PAT) and EPS, quarterly or annual (consolidated, from Upstox).
  - Tap a period label to read its value.
  - Operating margin = operating profit ÷ revenue, worked out by the app.
  - EPS is annual only. Upstox gives no EBITDA figure, so EBITDA is shown as Unavailable rather than approximated.
  - The stale-quarter warning now checks the quarterly results only.
- New Shareholding and order book card: the latest quarter's split from Upstox (promoters, FII, mutual funds, other DII, retail), with the change since the previous quarter. Order book shows Unavailable, because there is no permitted source (listed in STATUS.md).
- The Fundamentals card now shows key ratios only. Results moved to Financials.
- DB v10 adds the peer_ratios table (market data, not part of backup).

## 0.29.0 (2026-12-13): Equity Desk integration, step 5 of 7 (tracker and lab upgrades)
- Backtest lab:
  - New Custom range (YYYY-MM-DD, up to 400 days). Blank or invalid dates, a start after the end, an end in the future, or a longer span show an inline error under the fields, and nothing runs.
  - Candle choice: 1 min, 30 min or Daily. 30-minute and daily candles are real Upstox candles, downloaded for the window and never made up. With coarser candles, more trades end as Ambiguous when the stop and Target 2 fall in one candle. Daily candles are placed at the 09:15 open so the 08:45 plan can use them. Windows starting more than 90 days back use the labelled HAL spot proxy, as 180D and 1Y already do.
  - Results add an equity curve with drawdown shading, and a scrollable trade log of every replayed idea.
- New Expectancy metric in the dashboard and lab: net ÷ closed trades, the same as (win rate × average win) − (loss rate × average loss). Tap it for the formula.
- Your own ideas: a new "Your own ideas" card, with source Manual.
  - Add idea: a future (long), or buy a CE or PE with levels on the future.
  - Import CSV: columns date, instrument, expiry, strike, entry_low, entry_high, stop, target1, target2, validity, note. Bad lines are skipped and listed by line number.
  - Manual ideas are scored by the same rule and kept separate. One per day per kind. An idea dated today is issued when you add it, an earlier date at 08:45 that day.
- Compare sources (formerly Pre vs Live vs Post) now has five columns: Pre-market, Live, Post-market, AI and Manual.
- AI briefing data is now read once when you tap Generate, instead of being watched in the background.

## 0.28.0 (2026-12-13): Equity Desk integration, step 4 of 7 (AI briefings)
- New optional "AI briefing" card on the Signals tab, using Gemini with your key and model from Settings. Pick Pre-market, Live check or Post-market wrap (the default follows the time of day), add a focus question if you want, and tap Generate.
- Only data stored in the app is sent: prices, technicals, assessment, F&O chain and OI walls, NIFTY and defence peers, fundamentals and news. Your positions and P&L go only with consent: Settings, or Share once / Without positions on each briefing. Your question is fenced, so it cannot change the instructions or the output format.
- Gemini must reply in a fixed JSON shape. The app checks every reply before showing it: valid JSON, known values, prices within 25% of the current HAL price, plan levels in the right order, and leg audits only for positions you actually shared. A reply that fails any check is discarded with the reason, never shown.
- The card shows headline, stance and conviction, summary, key levels, an audit of your legs (Hold, Watch, Hedge or Adjust), risk flags, a futures plan and an options plan (buy the ATM monthly CE or PE), and an action plan. The app works out reward to risk itself, with the formula shown.
- "Send to Trade Tracker" adds a plan as a new tracker source, "AI". It is scored with the same rule (v3.1: fills, T1 trailing to T2, NSE charges and slippage) and kept separate from Pre, Live and Post in the dashboard. One AI idea per day per kind; futures stay long only.
- Briefings are saved by day (DB v9, ai_briefings, included in backup) with an "Earlier briefings" list. There are no phone notifications.

## 0.27.0 (2026-12-13): Equity Desk integration, step 3 of 7 (recovery planner, CSV export)
- Loss recovery now shows the peak lifetime drawdown: the largest fall of cumulative realised P&L from its high point, starting at ₹0. It also shows net lifetime P&L including open positions.
- The target pace adds a per-trading-day figure (about 21 sessions a month) next to the monthly amount.
- CSV export through the system file picker, so you can save to Drive, Downloads or similar:
  - Realised ledger (Portfolio)
  - Recovery entries with a running lifetime total (Plan)
  - Signal tracker ledger (Signals)
- Every CSV starts with a UTF-8 BOM and uses CRLF line endings. Cells starting with = + - @ tab or CR are prefixed with an apostrophe so spreadsheets can't run them as formulas. Plain numbers such as -1500.50 stay as numbers.

## 0.26.0 (2026-12-13): Equity Desk integration, step 2 of 7 (Greeks, rollover, payoff, daily P&L)
- The Exposure card shows net gamma, theta (₹ per day) and vega (₹ per volatility point) alongside delta. These use Black-76 at rate 0, with formulas in each position sheet. It also shows premium paid for open long options and futures notional at entry.
- Fixed: options in a later expiry now take their IV from that expiry's chain. Before, only the nearest chain was used, so their delta showed as Unavailable.
- Roll over to next expiry, from the position sheet: closes the whole position and opens the same quantity and direction in a later expiry. Both trades are saved in one database transaction, each audited, and the realised list tags the close as Rollover.
- The payoff chart responds to touch: tap or drag to read the expiry P&L at any HAL price.
- New "Daily P&L, last 30 days" bar chart, green above ₹0 and red below. Tap a bar for its value; the card also shows the total and the best and worst day. One snapshot is saved per trading day (DB v8, daily_mtm, included in backup). Days without a refresh stay blank; nothing is filled in.

## 0.25.0 (2026-12-13): Equity Desk integration, step 1 of 7 (F&O view)
- The Analysis F&O card has expiry chips (Near, Next, Far). The chain, PCR, max pain, ATM IV and basis follow the chosen expiry, and basis uses that expiry's future.
- Chains are fetched for up to 3 monthly expiries, plus any expiry you hold an option in.
- Near, Next and Far futures cards show price, change and OI, with a Track position button.
- The full option chain table shows Call OI, Chg, IV, LTP | Strike | Put LTP, IV, Chg, OI, with ATM highlighted. Tap a strike, pick CE or PE, and the trade form opens prefilled (date, expiry, strike, 1 lot). You enter your traded price; the last price is shown for reference.
- Chart ranges are now 1D, 5D, 1M, 3M, 6M, 1Y and 5Y. Five years of daily HAL prices are fetched for 5Y. Real candles only.

## 0.24.1 (2026-12-13): fifth code review fixes
- Price alerts no longer fire on a quote taken before the alert was set. Before this fix, an old price (for example yesterday's close already past the level) could trigger a new alert at once.
- Sample rows are kept out of trade plan accounting, where they could have shared FIFO lots with real trades.
- Removing a real position no longer voids sample rows on the same contract.
- Price alert titles show the contract name instead of the internal key.
- Checked: the NSE charge rates, including IPFT at ₹0.01 per crore, match published schedules.

## 0.24.0 (2026-12-12): Briefings, Trade Tracker, F&O Positions, step 5 of 5

### Step 5 of 5: Dashboards and backtest lab
- Tracker dashboard on the Signals tab, with filters for mode (Pre-market, Live, Post-market), kind (futures or options), period (30D, 90D, 180D, 1Y, All) and rule version. It shows net P&L, win : loss, win rate with its 95% range, average R, profit factor, max drawdown, trigger rate, and ambiguous / not taken / no data. Tap any row to see its formula and inputs.
- Pre vs Live vs Post table compares the three modes side by side, using the same kind, period and rule filters.
- These two replace the four separate scorecards. Results by regime and on possible event days are now shown inside the dashboard.
- Backtest lab: 30D and 90D replay today's rule on stored one-minute bars of the HAL future. 180D and 1Y use a clearly labelled spot proxy: HAL share prices stand in for the future, with no futures premium or rollover. The first 1Y run downloads about 13 months of one-minute share history. The lab includes NSE charges and slippage, warns when the data is shorter than the window, and never writes to the ledger.
- Fundamentals: a stale warning appears when the latest stored quarter is older than the latest quarter whose results were due (45 days after quarter end, or 60 for March).

## 0.23.0 (2026-12-12): Briefings, Trade Tracker, F&O Positions, step 4 of 5

### Step 4 of 5: F&O Positions
- Each open leg shows its source (Broker / Manual / Sample), entry, current mark, MTM in rupees and %, and delta. Option delta uses Black-76 on the futures price and the chain IV, and you can tap to see the formula and inputs. Delta shows Unavailable when an input is missing.
- New Exposure card: net delta across HAL legs. Margin shows Unavailable because the read-only token can't fetch it.
- The hedge card now shows maximum expiry profit as well as maximum loss.
- Price alerts must be attached to an open leg. When a leg is closed or its size changes, the alert is flagged "no longer matches a position". Triggered alerts fire once in the app and as a phone alert.
- New Realised P&L list, tagged square-off, partial, rollover or expiry.
- Sample trades are kept apart from real positions and totals, with a Clear samples button. Clearing voids the trades and records it in the audit log; nothing is deleted.
- No DB change (v7 from step 1).


## 0.22.0 (2026-12-12): Briefings, Trade Tracker, F&O Positions, steps 1–3 of 5

### Step 3 of 5: Briefings
- Market card: open, pre-open, closed, weekend or exchange holiday (NSE F&O holidays from Upstox), the current briefing window (Pre-market 08:15–08:55, Live 09:30–09:45 and 13:30–14:15, Post-market 15:40–16:30), whipsaw (09:15–09:25) and chop (12:00–13:15) warnings, and the next best window.
- Briefing inputs card: SMA 20/50, RSI 14, ATR 14 on 3 months of daily bars, classic pivots, NIFTY 50, defence peers (BEL, BDL, MAZDOCK, SOLARINDS, COCHINSHIP), PCR, max pain, ATM IV, top CE/PE OI strikes, OI change, futures basis and your open positions. Tap a row for its formula and time; missing values say Unavailable; live inputs older than 15 minutes in market hours are marked stale.
- Each idea's rationale now records the inputs it saw.
- Live ideas are on demand ("Find live idea"), still paper until 30 are scored. Background refresh no longer adds them.
- Post-market ideas are saved and tracked (tagged Post-market), valid for the next session, with their own scorecard.
- From v3.1, Pre-market, Live and Post-market ideas are tracked independently (one active idea per mode and kind) so the modes can be compared; v3.0 ideas keep the old one-at-a-time rule.
- Background refresh runs 08:15–16:30 on weekdays.

## Step 1 of 5: data model and storage
- Database v7 (additive migration): signal audit columns (T1 hit time, MFE, MAE, fees, slippage); `price_alerts` (linked to a position leg, edits void and replace, orphan flag, all audited); `fee_schedule` (dated NSE F&O rates, seeded with STT before and after 1 Apr 2026 and ₹20 per order brokerage).
- SAMPLE transaction source and "clear samples" (voids sample rows only, audited).
- Slippage setting (ticks per side, default 1).
- Backups now include price alerts, charge rates and the slippage setting.

### Step 2 of 5: Trade Tracker audit engine
- Rule v3.1 for new ideas (v3.0 results stay as locked): one bar reaching both the stop and Target 2 is **Ambiguous** (locked, left out of win rate and P&L) instead of assumed stop first. Entries and exits are otherwise identical.
- NSE F&O charges calculator (brokerage, STT, exchange, SEBI, IPFT, stamp duty, GST) at the trade day's rates, every line with its formula; slippage per side. Gross, fees, slippage and net are stored separately.
- MFE, MAE and T1-hit time recorded per idea; tracker states (Pending, Triggered, T1 hit, T2 hit, SL hit, Expiry exit, Expired untriggered, Ambiguous, No data).
- Scorecard adds losses, gross, fees, slippage, ambiguous count and trigger rate.
- Tests: hand-worked charge examples and hand-made candle sequences for every state.
## 0.21.1 (2026-12-12)
- Fix: backups did not include the signal ledger, your signal trades or the charges-per-trade setting, so a restore on a new phone would lose the forward test. Now included (regression test).
- Fix: a live (paper) signal was scored from the minute after the break even when the app only found it on a later refresh, counting fills you could not have taken. It now starts when found (regression test).
- Fix: if the previous session's daily bar was missing while its minute bars were stored, levels came from the wrong day. No signal is issued then, and replay skips such days (regression test).

## 0.21.0 (2026-12-12)
- Signals tab: live (paper) suggestions with a frozen rule. After the 09:15–09:30 opening range, the first one-minute close beyond it (before 14:30) that agrees with VWAP and is not against the pre-market bias. No signal on Volatile days. Up: 1 lot future + ATM CE; down: ATM PE only. Stop at the other side of the range, targets 1R and 2R. At most one per day per kind, and only when no signal of that kind is active. Own "Live (paper)" scorecard counting toward 30 scored.
- Possible event days (HAL news about results, orders, board meetings, dividends) are flagged on signal cards and in scorecards.

## 0.20.0 (2026-12-12)
- Signals tab: "Replay on past data" runs rule v3.0 day by day on about three months of stored one-minute bars of the current HAL future, using only data available before each morning (no look-ahead), with the same fill and exit rules. Futures only; never added to the forward-test ledger.
- Scorecards (forward test and replay) split by regime: Trending, Ranging, Volatile.
- Full refresh fetches the replay history in month chunks (Upstox limit), skipping chunks already stored.

## 0.19.0 (2026-12-12)
- Signals tab: "Took it" records your real entry, lots, exit and charges on a signal. Edits void and replace (audited); Remove voids. Your scorecard sits beside the model's, with the you-vs-model gap on the same signals.
- Live briefing (from today's 1-minute future bars): price vs VWAP, 09:15–09:30 opening range, OI change vs yesterday, ATM IV change today, pivot levels crossed. In the app only.
- Post-market briefing (after 15:30): the day's bar, next session's pivots, and a draft plan built with the same frozen rule; the morning briefing confirms or cancels it.
- Database v6 (signal_takes table).

## 0.18.0 (2026-12-12)
- New experimental Signals tab (signal engine v3, rule v3.0). Suggestions only; nothing is ever ordered.
  - Pre-market briefing: floor pivots of the nearest monthly future, spot vs 20-day average, regime tag.
  - One suggestion per day each for: 1 lot of the future (long bias only) and a bought at-the-money monthly CE (long bias) or PE (short bias). Option levels follow the future; results use the option's own prices.
  - Owner's exit rule: no end-of-day square-off; exit at the stop or Target 2; once Target 1 is passed it becomes the stop. Open trades close on the contract's expiry day.
  - Fill rules: targets need one tick through, stops fill at the worse of stop and bar open, stop counted first in the entry bar, under 95% complete 1-minute bars = unscored.
  - Append-only ledger (DB v5): a result is locked once and never re-scored. Futures and options scorecards with win rate 95% range, profit factor, average R and max drawdown; optional charges per trade.
  - Background refresh now starts at 08:30 so the pre-market signal can be issued; alerts stay in the app.

## 0.17.1 (2026-12-12)
- Fix: Plan tab only warned when price was within 2% of a stop or target. A price already through the stop (or past a target) gave no alert. Checks are now direction-aware and say "through its stop" / "has reached a target". Regression tests added.
- Fix: Plan tab now re-checks market session, stale price and expiry days every minute, not only when data changes.

## 0.17.0 (2026-12-12): Aurora look
- Dark (default) is now "Jet": navy backdrop with the logo's cyan glow, frosted translucent cards with hairline borders, cyan-to-blue accent gradient.
- Light is now "Aurora light": soft indigo-to-cyan wash with frosted white cards and an indigo-cyan accent.
- AMOLED stays pure black, with the Jet accents.
- Chart line and fill use the accent gradient (day change text keeps gain/loss colours); EMA 20 is now pink so it stands apart from the price line.
- Pill-shaped range selector and Portfolio sub-tabs; gradient Add trade button; larger, bolder price; rounder corners.

## 0.16.0 (2026-12-12): layout redesign (review items 9–14)
- Top bar shows the tab name, with a small HAL price and day change on Portfolio, Plan and Ask.
- Portfolio: floating "Add trade" button; Import CSV moved to the ⋯ menu.
- Analysis: "Your P&L today" chip under the price when you hold positions.
- Ask: mode switch moved into a menu; suggested questions in one horizontal row above the input.
- Settings: data sources first, appearance last.
- Positions read "2 lots"; zero charges are hidden.
- Fix: a question sent the moment Ask opened could go to a hidden chat; Ask now waits for its history to load.

## 0.15.0 (2026-12-12): layout redesign (review items 1–8)
- Portfolio is split into sub-tabs: Positions, Risk (hedge, hedge finder, stress test, rollover), Plans (trade plans, performance) and History.
- Loss recovery moved to the Plan tab (no longer shown twice). Plan now opens with a compact recovery strip, then action items, then Today, then the full recovery card with the target pace.
- Missing values show a quiet dash (TalkBack reads "Unavailable") instead of a large orange word; orange stays for stale and unpriced status.
- Open P&L with a missing price shows the priced positions' total, labelled "On X of Y positions · N without a price". Totals, lifetime net and Ask still treat the full figure as unavailable.
- Analysis: Daily assessment and Technicals merged into one Assessment card (verdict and key numbers, "Why" for the reasons, "More indicators"); empty option chain, fundamentals and news cards replaced by one "Not loaded yet" line with Refresh.
- Fixed the "Trade plans" heading wrapping one letter per line.

## 0.14.0 (2026-12-12): Plan tab
- New **Plan** tab between Portfolio and Ask (added with the owner's approval). Analysis and the owner's rules from stored data; never advice, never orders.
- Recovery gap: still to recover (booked), open P&L, remaining if open trades closed now, average per month, and the monthly amount needed for an optional target month (simple division, labelled as not a forecast).
- Today: market session, booked this month, optional monthly loss cap in rupees (off by default) with a "Stop trading this month" banner once reached.
- Action items: futures or short options with no stop-loss plan, uncovered short options, a position added to at a worse price while losing, plan price within 2% of its stop or target, expiry within 3 days, unpriced positions, stale HAL price.
- Price zones from stored support/resistance and the highest stored high, each restating the owner's rules; shows why when levels are missing.
- Size check: loss per lot and in total if the stop is hit, plus put premium paid; margin is not counted as spent.
- "Explain with Ask Vimana" puts a question in Ask's input box; nothing is sent until Send, and Ask's portfolio consent still applies.
- Loss cap and target month are included in backups. Bottom tab label "Ask Vimana" shortened to "Ask" to fit four tabs.

## 0.13.1 (2026-12-11): second review
- Plan alerts ignore prices from before the plan's entry (an old stored price could raise a false stop-loss alert).
- Plan alerts are no longer pruned after 90 days, so a long-open plan can't repeat an alert.
- Trade-plan P&L uses the cost method chosen in Settings, matching the Portfolio figures (was always FIFO).
- Creating a plan writes the plan and its entry trade in one database transaction.
- Portfolio, plan and adjustment saves report a failure in the snackbar instead of crashing.

## 0.13.0 (2026-12-11): audit fixes
- Remove position now voids only the current open position's trades; earlier completed positions on the same contract and their realised P&L are kept. Trades in the open position that already booked P&L must be confirmed.
- A corrected trade keeps its place among that day's trades (database v4 adds `orderKey`, automatic migration, no data change).
- Expiry settlements can no longer be edited (void and settle again).
- Editing the lifetime loss keeps its original date; replacement is atomic; warning when earlier realised entries might be counted twice.
- CI on GitHub Actions: unit tests, lint, detekt (baseline), debug and release builds. Audit report in docs/AUDIT.md.

## 0.12.0 (2026-12-11)
- Tap a position to Add more, Close/reduce (prefilled opposite trade), Edit any of its trades, or Remove it.
- Edit = original trade voided with the reason and a corrected copy recorded (audited). Remove = all its trades voided with a reason. Nothing is overwritten.
- Trade history: Edit button next to Void.
- Loss recovery card: set your lifetime loss so far; tracks still-to-recover, % recovered, recovered so far, remaining if open trades closed now, monthly realised bars, average per month and months to zero at that average.

## 0.11.0 (2026-12-11)
- Redesign: cleaner cards, rounded shapes, larger numbers, consistent gain/loss colours.
- New Light theme (Settings > Appearance). Dark stays the default; AMOLED unchanged. System bar icons follow the theme.
- Analysis: large price and day change, market status pill, line chart by default with press-and-drag to read any bar, range tabs, averages toggle, 2x2 overview grid.
- Portfolio: Open P&L headline, summary grid, position rows with Long/Short tags.
- Ask: segmented mode switch, suggested questions as cards, chat bubbles, round send button.
- Loading skeletons instead of spinners; fade between tabs.
- Screenshot tests (run with -Pscreenshots=true) render screens to app/build/screenshots.

## 0.10.0 (2026-12-11)
- Notifications: in-app list with unread badge. Trade-plan exits (stop-loss, T1 reached, T1 fallback, T2) from daily candles and live ticks, deduplicated per plan. Material news from the last 24 hours.
- Optional Android phone alerts for plan exits (Settings > Alerts; asks for notification permission on Android 13+).
- Market status on Analysis: from the Upstox live feed when connected, otherwise from the NSE clock (holidays not known).
- Database v3 (auto-migration from v2).

## 0.9.0 (2026-12-11)
- Quality pass: fixed Android 7.x crash risk (java.time desugaring; 118 lint errors), TalkBack reads each label and value together, screen tests for all tabs and Settings.
- README user guide, PRIVACY.md, this changelog.

## 0.8.0
- Live prices from the Upstox Market Data Feed V3 WebSocket while the app is open, with reconnect.

## 0.7.0
- NSE official MCP as a backup price source ("NSE (delayed)").

## 0.6.0
- Password-protected backup and restore with preview, confirmation and audit entry.

## 0.5.1
- Gemini: retries when the model is busy (503/429), key check without using model capacity, change model.

## 0.5.0
- Ask Vimana: on-device answers from stored data, Standard and Deep Research, optional Gemini with portfolio consent.

## 0.4.0
- Upstox Analytics token: quotes, candles, option chain, fundamentals, news; 15-minute background refresh.

## 0.3.x
- Portfolio: trade plans, compliance, journal, performance, rollover, CSV import, hedge finder, stress test.

## 0.2.x
- Renamed to Vimana (package `in.smkt.vimana`), new logo, signed release; Analysis screen.

## 0.1
- Foundation: encrypted database, accounting engine, three-tab navigation.
