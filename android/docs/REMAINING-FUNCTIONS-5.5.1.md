# Remaining function register — 5.5.1
Verified integrated baseline da09df0d, CI 47616483962. This is a targeted source/docs review and prioritization of the 31-item delegated acceptance scope, not a new full executable/device acceptance run. Existing work is retained. Status: present = implementation located, not blanket feature certification; partial = material known gap; gate = release acceptance evidence required. No reintroduction of retired standalone options lab/backtest routes.

| # | Function | Current disposition / next evidence |
|---|---|---|
| 1 | Market overview | Present: HAL spot, futures, benchmark context and source clocks; verify live fields on device. |
| 2 | Price charts | Partial: cash candle/line/ranges/volume/fullscreen; this increment EMA20/50/SMA200 overlays; exact-expiry futures candle source still missing. |
| 3 | Daily intelligent analysis | Present: analysis5 and analysis-ui5, local evidence/levels/scenarios; live freshness acceptance required. |
| 4 | Technical indicators | Partial: engine4 multi-frame RSI/MACD/ATR/Bollinger/MFI/volatility/pivots; new EMA20/50 and Wilder ADX/DI; verify timeframe controls and provider VWAP semantics. |
| 5 | F&O / option chain | Partial: listed futures, calls/puts, quote fields, native identity/IV guards; full-chain aggregates and dated Greeks need provider acceptance. |
| 6 | Fundamentals | Partial: provider statements, ratios and business notes; automated authoritative backlog/execution extraction not established. |
| 7 | News/disclosures | Present: newsroom filters, bookmarks, official filings and daily material headlines; live materiality/source acceptance. |
| 8 | Portfolio P&L | Partial: history5/portfolio5 and native reviewed sessions; session persistence/automated prior settlement/charges not established. |
| 9 | Active positions | Partial: main long FUT/PE, native short/CE; unified all-side editor not established. |
| 10 | Trade recording | Present: actual partial/full close with atomic native inventory; native-only interchange still restricted. |
| 11 | Journal/history | Present: history-ui5, imported history, CSV; native-only journal reconciliation still requires review. |
| 12 | Broker sync | Partial: reviewed native and main previews, separated credentials; authenticated account test outstanding. |
| 13 | Risk/coverage | Present: risk5/expiry5 and native nominal coverage; mixed-expiry and short/call model gaps. |
| 14 | Hedge finder | Present: engine4/hedge5; confirm three differentiated ranked alternatives with actual liquidity and costs. |
| 15 | Stress testing | Present: engine4 scenario/payoff; exact all-side mixed-expiry parity not established. |
| 16 | Rollover | Present: rollover5 and native linked bundles; native listed-contract picker still missing. |
| 17 | Recovery | Present: recovery5/recovery-ui5/native goals; verify actual historical opening balance on isolated private data. |
| 18 | Capital/funding | Partial: manual snapshots/goals; verified broker margin/funds and cash reconciliation not established. |
| 19 | Local intelligence | Present: local evidence and Ask Atlas local answer path. |
| 20 | AI assistant | Present: optional Gemini, native and primary desk; authenticated consent/request test outstanding. |
| 21 | Deep research | Present: six-perspective workflow; external source quality and live provider test outstanding. |
| 22 | Conversation history | Present: encrypted local history, search/title/pin/delete; retention/restore device validation required. |
| 23 | Consent/usage | Present: AiDailyBudget default 20, 1–60 configurable, scoped portfolio/history consent. |
| 24 | Data/credentials | Partial: centralized Upstox roles and provider alternatives; authenticated and credential migration tests outstanding. |
| 25 | Alerts | Partial: foreground inbox, native WorkManager safeguards; persistent reviewed session daily-loss alert not established. |
| 26 | Backup | Partial: encrypted book/Room/AI archives, recovery copies, desktop encrypted interchange; complete native/desktop bidirectional editing not supported. |
| 27 | Appearance/privacy | Present: three tabs, display preferences, secure native screens; real device/accessibility/privacy checks needed. |
| 28 | Diagnostics | Present: redacted diagnostic export and data health; verify installed output. |
| 29 | Native consolidation | Partial: focused entry routes; safe separate native-only path retained until all-side compatibility established. |
| 30 | Desktop/web | Partial: shared historical ledger, read-only v4 review, stale write protection; full schema/valuation parity and atomic cross-tab locking not established. |
| 31 | Signing/upgrades | Gate: original key, exact artifact content verification, populated private upgrade, live testing, device UI and release evidence. |

## Increment: missing technical calculations
Reuse engine4 EMA and completed-bar pipeline, add EMA20/50 and Wilder ADX14/+DI/-DI with explicit warm-up. No scoring changes to the existing daily report. Chart uses the approved EMA20/50/SMA200 overlays; existing SMA20/50 remain available in indicator table. ADX strength is not direction or a probability. Synthetic monotonic, falling, flat, warm-up and unfinished-bar fixtures added. Fresh CI required. Exact-expiry futures chart is the next targeted implementation after regression. No real financial records, signer, schema or package modified.

## Exact-contract futures chart increment
Spot remains default and daily/technical reports continue using spot. Chart instrument selector uses listed HAL future keys and expiry; native research route verifies key/expiry against HAL discovery, restricts request destination to read-only Upstox daily/15-minute candles. Distinct response/cache identity includes interval, key and expiry; mismatched packets, missing history and expired selections cannot fall back to spot or another expiry. Existing chart controls and indicators reused. Selected quote and overlays scoped to selected contract; no continuous series. Synthetic identity tests added. Fresh integrated CI and authenticated provider validation required; available history for a recently listed contract may be shorter than requested display range.

## Native rollover contract picker
Verified technical indicator baseline 24429eed (CI 47617303377); chart CI 47617985531 still pending at implementation time. Native actual-fill form now discovers listed HAL contracts from the existing public instrument master, excludes ambiguous duplicate keys, offers only later active matching type and lot size, and filters options by expiry and strike. No manual instrument key entry; exact identity automatically accompanies actual lots, prices and separate charges to the existing independent review and atomic save. Nothing is recorded while loading/selecting. Failure shows retry, no stale catalog fallback. Synthetic tests cover catalog and eligibility. Full installed UI, authenticated price feed and new CI acceptance remain required.

## Persistent native daily-session review
Green baseline 10c95608 (CI 47618314665) covers both exact-contract chart and picker. Native session review now persists only versioned confirmed inputs in existing encrypted tradebook preferences, with a length-framed SHA-256 digest of exact positions and ledger rows plus IST trading date. Reload revalidates all inputs and matching records; old date, changed row, malformed input or unavailable fresh marks cannot display a net daily value. Save and clear recheck expected prior review inside the native Room transaction; encrypted preference write has its own durability boundary, so the hash is rechecked at every use rather than claiming cross-store atomicity. Review is local to this device, intentionally excluded from portable financial archives, not a posted trade or a cached market quote. No new database schema. Synthetic round-trip, mutation, clock and missing-mark tests added. Background daily cap remains next; fresh CI required. No authenticated provider or populated device certification claimed.

## Background daily-loss cap
Existing opt-in WorkManager monitor now reads encrypted current-session evidence and reuses NativeSessionStore and nativeSessionPnl against rechecked Room positions/ledger and fresh marks. Exact paise threshold comparison shared with foreground warning. No alert for missing/invalid review, stale mark, absent cap or disabled notification delivery. At most one background notification per IST date using a single persistent last-reported date; no rearm on recovery or invalid evidence and no lock-screen financial amounts. Stable notification identity reduces retry duplicates; notification delivery and preference commits are not a single atomic operation. Android scheduling is best-effort, not continuous surveillance; no broker orders. Tests cover exact threshold, missing evidence, disabled cap, prior date, same date and clock rollback. New CI required; prior persistent-review run 47619641793 was still running at implementation time. Real Android notification permission/scheduling and authenticated quote acceptance remain open.

## Native/WebView ledger identity hardening
Green baseline 52e264e4, CI 47619879408, covers saved session review and daily-loss monitoring. Before extending all-side modelling, fix the native-close alias boundary: exact date, leg identity, side/type, expiry, strike, lots, lot size, entry/exit, opening date, instrument key, rounded actual fees and note must agree; raw JSON formatting and derived gross are not identity. Verify native execution amount against payload and reject simultaneous native/mirrored IDs. An older replacement omitting immutable native close is rejected atomically, not accepted then silently reintroduced. Tests cover equal-P&L changed execution, omitted close, normalization and corrupted ledger amount. Existing native-only short/call positions still fail closed in legacy editor; no claim of complete all-side calculation parity. Fresh CI required.

## All-side read-only accounting foundation
Reuse existing engine4 validation via a separately gated signed review and history5 execution P&L primitive. Signed FUT/PE/CE BUY/SELL entries and closes retain direction, strike, exact identity and absolute lot quantity. Independent read-only valuation with bid for long option exit, ask for short option cover, exact strike match, conflicting keys withheld and missing marks withhold combined net. Historical gross is signed and cumulative charge coverage still separate. Desktop schema4 review now uses signed booked totals (never displays open value as booked). Existing editable WebView/desktop validators and all long-only hedge/risk/scenario paths remain locked for native-only exposure; no Java schema broadening or migration. Tests cover all six sides, historical charges, quote mismatch, and refusal to edit. This is a foundation for full parity, not a completed unified editor. CI 47620844496 pending at implementation time; new integrated CI required.

## Signed conditional expiry risk
Reuse risk5 signed expiryPayoff (long/short) via explicit BUY/SELL adapter. Per-expiry piecewise-linear bounds evaluated at zero and strikes plus exact signed upper-tail slope; distinguish finite maximum loss from unbounded loss, and withhold expired groups pending actual settlement. Explicit hypothetical settlement base per expiry gives -20/-10/-5/0/+5/+10/+20% stress. Desktop Android archive preview exposes results without storing or editing records. No combined mixed-expiry bound, live forecast, pre-expiry time-value model, margin or physical-settlement guarantee; common settlement value is explicitly conditional. Tests cover naked short calls, short futures, covered calls, protective puts, dated scenarios, invalid inputs. Prior signed-accounting CI 47621151503 pending at implementation time. Full native/WebView all-side editor and pre-expiry modelling still outstanding; new CI required.

## Native conditional expiry review

Consolidated main 7d5dee4d after verified PRs #47–53. Native portfolio now uses its existing payoff and breakeven functions separately for each exact expiry and supports recorded BUY/SELL futures, puts and calls without merging maturity dates. Validate saved quantities/prices/types, withhold expired groups using the authoritative native expiry clock, and withhold spot-centred charts when the spot reference is stale or missing. Label the graph as hypothetical common settlement and entry-based gross P&L, not current P&L or a margin forecast. No change to storage, trading, signing, or native-only editor compatibility. Targeted tests added for group separation, signed payoff, invalid records and expiry-clock cutoff. Full CI and installed device acceptance remain required.

## Native conditional bounds and settlement stress

PR #54 passed Android and web regression in run 47638038320 and merged at 36c91c15. Extend the same native payoff primitive with exact single-expiry extrema at zero, option strikes and the signed upper-tail slope. Show conditional maximum gross loss (or unbounded downside) and maximum gross P&L. Explicit per-expiry hypothetical settlement base gives -20/-10/-5/0/+5/+10/+20% gross outcomes, including when no market quote is available. Reject nonpositive, out-of-range, nonfinite and expired inputs. No combined mixed-expiry bound, no new position storage or trading action, and no claim of pre-expiry time-value or margin modelling. Tests use synthetic protective-put, naked and covered call cases. Fresh integrated CI and device acceptance required.
