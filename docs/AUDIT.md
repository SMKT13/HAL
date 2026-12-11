# Vimana audit (Phase A), 2026-12-11, version 0.12.0 (versionCode 16)

Scope: all 7,700 lines of main source in `:core` and `:app`, Gradle setup, Room schemas v1–v3, the test suites (126 core, 42 app tests), manifest and security settings. Findings were checked against the code, not the docs.

## Confirmed defects

| # | Severity | Where | Root cause | Fix | Proof |
|---|---|---|---|---|---|
| D1 | High | `Daos.kt` `voidInstrumentWithAudit`; `PortfolioRepository.removePosition` | Voids every active trade on the contract key, including earlier completed round trips, so their realised P&L disappears from lifetime figures. | Remove only the trades of the current open cycle (since the contract was last flat). Trades in that cycle that also realised P&L (partial closes) are listed and must be confirmed. Earlier cycles are never touched. Atomic, reason required, each void audited. | Regression tests with two completed cycles plus an open cycle on one contract, with and without a partial close inside the open cycle. |
| D2 | High | `PortfolioDialogs.kt` `CarriedLossDialog` | The date field always starts as today, so editing just the amount moves the loss start date and changes which months count as recovery. | Prefill the existing date when editing. Replacement (void old + insert new) runs in one database transaction, audited. | Tests: change amount only (date kept), change date only, both, with earlier historical P&L entries present. |
| D3 | Medium | `AccountingEngine.process` (sort by date, id); `replaceWithAudit` | An edited trade gets a new id, so on a day with several trades it moves after later same-day trades. A corrected opening trade can then be replayed after its own close, changing lot matching (direction of the match, and FIFO pairing with several lots). | Keep a stable sequence: a corrected trade inherits the original's sequence number (new `sequence` column, DB v4, automatic non-destructive migration; existing rows use their id). | Test: edit the opening trade of a same-day open/close pair; matches and realised P&L unchanged except for the corrected value. Migration test 1→4. |
| D4 | Medium | `PortfolioRepository.edit`, `draftFor(TransactionEntity)` | Editing an expiry settlement turns it into an ordinary trade (kind lost), so the position is no longer marked as settled. | Settlement rows can't be edited; the UI offers Void, then settle again. | Test: edit of a settlement row is refused. |
| D5 | Low | `LossRecovery`, carried-loss dialog | No warning when trades or historical P&L entries are dated before the carried-forward loss date; if they are part of the same history they are counted twice. | Dialog shows the count and total of realised P&L dated before the chosen date and asks the owner to confirm it is not included in the figure. | Test for the pre-date total. |

## Verified correct (no change needed)
- Integer paise for all money; prorating distributes remainders so totals reconcile exactly (ledger reconciliation test).
- FIFO and weighted average, partial and multiple exits, reversals, long and short futures and options, expiry settlement at intrinsic value, charges allocation: covered by `AccountingEngineTest`.
- Owner's fixture: premium ₹8,835; coverage 100%; break-even ₹4,956.80; max expiry loss ₹1,67,040; futures −₹36,645; put −₹5,835; open −₹42,480; lifetime net −₹86,380; recovery price ₹5,103.13. All asserted in `SpecFixtureTest` and passing. Loss-recovery figures for the fixture are not yet asserted (added in Phase B).
- Room: export on, only automatic migrations (1→2 and 2→3 add tables only), no destructive fallback, migration test from v1.
- Backup: PBKDF2-SHA256 (310k) + AES-256-GCM with authenticated header; restore is one transaction; older backups restore because later versions only added tables.
- Secrets and the database key: AES-GCM with keys inside Android Keystore, fresh IV per write, stored in no-backup storage, atomic rename on write. `allowBackup=false`, no cleartext traffic, no logging calls in the app.
- Upstox: GET only, token only in the Authorization header, 401/403 reported as invalid or expired token, retries on 429/5xx and network errors, each refresh part fails independently.
- NSE MCP: used only when Upstox fails or there is no token; labelled "NSE (delayed)".
- Gemini: per-question consent before portfolio data is sent; key stored encrypted; retries on 429/5xx.

## Risks (documented, not changed now)
- R1: If Android wipes the Keystore key (rare, e.g. after some OS restores), the database can't be unlocked and the app fails at start. The fix needs a recovery screen with a data reset, which deletes records, so it needs the owner's decision. Encrypted backups are the safeguard.
- R2: Option quotes are stamped with fetch time (the option chain API has no trade time), so after market close they don't show as stale. Labelled with the source; documented.
- R3: No CI and no static analysis yet (Phase D).

## Missing tests (added in Phases B–D)
- D1–D5 regressions; fixture loss-recovery figures; migration to v4; backup round trip compares ledger totals; ViewModel edit/remove validation; detekt baseline.

## Second review (0.13.1)

| # | Severity | Where | Root cause | Fix | Proof |
|---|---|---|---|---|---|
| D6 | Medium | `AlertRepository.check` | Used the stored quote regardless of age; a price from before the plan was entered could raise a false stop-loss alert. | Only quotes timestamped at or after the plan entry are used. | `AlertRepositoryTest.quoteOlderThanPlanEntryGivesNoAlert` |
| D7 | Low | `AlertRepository.check`, `NotificationDao` | Pruning after 90 days removed plan alerts whose keys prevent repeats, so a long-open plan could alert again. | Only news alerts are pruned. | `planAlertsSurvivePruningSoTheyDoNotRepeat` |
| D8 | Medium | `TradePlanRepository.state` | Plan P&L always used FIFO while Portfolio uses the cost method chosen in Settings, so the two could disagree. | Plans use the chosen method. | `TradePlanRepositoryTest.planPnlFollowsChosenCostMethod` |
| D9 | Low | `TradePlanRepository.create` | Plan and entry trade were two separate writes; a failure between them left a plan without its entry. | One database transaction. | Covered by existing plan tests. |
| D10 | Low | `PortfolioViewModel` | Storage errors during saves were uncaught and would crash the app. | Writes go through one helper that reports failures in the snackbar. | Compile and screen tests. |

Reviewed with no change needed: live feed (read-only socket, reconnect backoff, stops on 401/403, ticks batched), exit-dialog quantity limits, Ask consent gate, NSE fallback labelling.
