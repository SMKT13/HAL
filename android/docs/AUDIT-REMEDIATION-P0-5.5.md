# Audit remediation — P0 financial safety, first increment

Baseline 4bb0f84 / CI 47511010545 passed 537 Android JS and 67 browser checks, native tests, lint and unsigned build. Current patch is unverified until new CI passes.

- Native recorded closes now require actual exit, explicit charges and completed date; charge paise are persisted; close cannot predate known opening. Native aggregate log charges no longer default to zero.
- Native opening-date reader understands legacy opened and openedDate; conflicting values are unknown. New native edits write both aliases; invalid date and changed lot metadata are guarded.
- Native mark use is bounded by expiry clock and freshness; no zero marks. The legacy daily-loss alert is deliberately withheld because its ledger lacks prior-session settlement and complete fee evidence. Use the reconciled session review in the main app. Other stop/target and risk alerts remain. This is fail-closed mitigation, not a replacement native session engine.
- Daily analysis uses the central derivative expiry cutoff, including same-day expiry.
- Desktop futures close at zero rejected in recording and validation. Existing invalid backup bytes remain untouched when validation blocks import/load. Explicit exit and fee fields no longer default to zero. Put bid preference only applies to puts; automatic marks require listed lot size and successful relevant refresh.
- New regression cases for expiry cutoff, aliases, actual closes and mark safeguards.

Open: full shared engine and broker-confirmed daily reconciliation, all desktop quote/trade clock checks, exact native listed-contract metadata validation, full Room restore including control records, native three-copy recovery, credential unification, sync difference approvals, notification policy parity, web import compatibility/concurrency/encryption, duplicate IDs, privacy, deduplication, release version/signing and populated-device testing. No database migration, private data change, signing, or merge to main. Standalone app unaffected.