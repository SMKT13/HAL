# HAL repository consolidation — 2026-12-06

## Scope and release boundary

Legacy package `in.smkt.haldesk`, version 5.5.1 / code 62. The standalone app is separate. Default branch `main` is now the authoritative source; PR #47 merged after both integrated regressions passed. New changes should target main through short-lived reviewed branches. This is source consolidation, not signing or release certification. Do not upload signer material, install an unsigned candidate over the trusted app, revive retired screens, or discard historical data.

Green pre-consolidation source: [c638fc3cb97ff877405feca982344b41d78b9f29](https://github.com/SMKT13/HAL/commit/c638fc3cb97ff877405feca982344b41d78b9f29), [CI 47622885006](https://github.com/SMKT13/HAL/actions/runs/47622885006). Main input: [99d161a2a7b8fdbe368beb32c8967f70a909ba59](https://github.com/SMKT13/HAL/commit/99d161a2a7b8fdbe368beb32c8967f70a909ba59). Staging: `integration/hal-consolidated-20261206`. Merge parents retain both histories; no force push or branch deletion. Main promotion verified: [2961fb72](https://github.com/SMKT13/HAL/commit/2961fb72b325e24ff26956974d4a15a79eff1d9d) has the exact source tree of the [green integrated candidate](https://github.com/SMKT13/HAL/actions/runs/47624404686). Post-merge workflow [47625478489](https://github.com/SMKT13/HAL/actions/runs/47625478489) is a separate check.

## Main reconciliation

Reviewed all 45 main-delta paths against the 5.5.1 tree and common ancestor. Exact matching files are retained. Main-only AiPolicyTest change tests obsolete 2.5 default / broad thinking mode policy; retain the current native default and stricter consent/evidence checks rather than regress them. Web backend and deployment template already match main. Reintroduce root wrapper verification and canonical build/deployment assertions. Keep version 62, version-derived artifact names, generated asset digest checks, both debug and release regression and original-key release gate. Main's legacy README navigation is superseded by the current README.

Keep newer WebView and native navigation, secure window even in debug, consumed system/IME/cutout insets, non-null WebResourceResponse headers, native AI redaction, exact historical ledger and futures-LTP mark behavior, and newer chart/portfolio constraints. Retain date-aware HAL expiry clock and parity tests. Old main tests referencing superseded display copy or static release names are not restored. The older raw ledger implementation is not merged over the validated shared ledger. Integrated web and Android regression passed in run 47624404686.

## Branch inventory

67 original branches; 41 historical branches already reachable from the development head; 25 diverged heads including main; one active development head. All names and immutable tips recorded. The unique-commit count is relative to the pre-consolidation development head, not a claim about feature coverage. Existing branch refs and all release/restore baselines are retained. A divergent branch is not fully integrated merely because its prior changes have an equivalent newer implementation.

| Branch | Tip at inventory | Unique commits vs development | Disposition |
|---|---|---:|---|
| `SMKT13-patch-1` | [f5c948239061](https://github.com/SMKT13/HAL/commit/f5c94823906105d9c62464855788a78a14452e01) | 0 | Already reachable from 5.5.1 |
| `arena/01a0e16e-hal` | [62cca75057b8](https://github.com/SMKT13/HAL/commit/62cca75057b8ce8f7bcb03c0ac1fa482379a0fe7) | 0 | Already reachable from 5.5.1 |
| `arena-futures-sizing` | [131a6773bc9f](https://github.com/SMKT13/HAL/commit/131a6773bc9f2032d877ade3a96fee18959ee12e) | 1 | Historical alternate UI; retain, no layout regression |
| `arena-workspace` | [87008195e3d3](https://github.com/SMKT13/HAL/commit/87008195e3d3fde6e1eaa58a670f162563fce9ac) | 2 | Historical alternate UI; retain, no layout regression |
| `audit/hal-atlas-source` | [78a5e38fce0d](https://github.com/SMKT13/HAL/commit/78a5e38fce0d335d00bd9585503556f3af9c2f5a) | 31 | Historical audit; useful fixes to reconcile selectively |
| `ci/hal28-signed-build-20261020` | [0c20dc27930b](https://github.com/SMKT13/HAL/commit/0c20dc27930bcf43d5d3b0449b3563a9fb7dfd16) | 3 | Historical tool/signing workflow; do not activate |
| `codex/android-ai-copilot-20261018` | [2756c9a3ce66](https://github.com/SMKT13/HAL/commit/2756c9a3ce660228e1fa4f456005224ca7226418) | 0 | Already reachable from 5.5.1 |
| `codex/dashboard-reliability-and-risk-20261010` | [0e0c742583d3](https://github.com/SMKT13/HAL/commit/0e0c742583d3bd5b0a07707c0966c6583aa497b2) | 0 | Already reachable from 5.5.1 |
| `codex/fix-hal-freshness-saves-20261018` | [0bfccbd7ea14](https://github.com/SMKT13/HAL/commit/0bfccbd7ea14cd410aa8d95ff513f29581a2e5ca) | 0 | Already reachable from 5.5.1 |
| `codex/fix-hal-repo-bugs-20261017` | [6a17ffac2829](https://github.com/SMKT13/HAL/commit/6a17ffac28296e2ee9690613809b14f7f536e823) | 0 | Already reachable from 5.5.1 |
| `codex/position-desk-20261019` | [a64ba038e519](https://github.com/SMKT13/HAL/commit/a64ba038e519e3fb6543c7377c80bd0ae92c19bc) | 0 | Already reachable from 5.5.1 |
| `codex/restore-feeds-keep-ai` | [1c50f8fdd4a0](https://github.com/SMKT13/HAL/commit/1c50f8fdd4a022f669a20873c60c42a2c36ef91f) | 0 | Already reachable from 5.5.1 |
| `design/hal-atlas` | [c5cb8671f69c](https://github.com/SMKT13/HAL/commit/c5cb8671f69cd4a67be14f0609ced690296f3516) | 16 | Historical alternate UI; retain, no layout regression |
| `feat/analytics-first-hal-desk-20261027` | [2027207d1c7e](https://github.com/SMKT13/HAL/commit/2027207d1c7e1fe85abde86aa5a18f29119eb09d) | 0 | Already reachable from 5.5.1 |
| `feat/analytics-release-readiness-20261027` | [289ca741dbdb](https://github.com/SMKT13/HAL/commit/289ca741dbdb062a876489cb512bd4abbc522843) | 0 | Already reachable from 5.5.1 |
| `feat/android-offline-finbert-20261025` | [0a56b438d155](https://github.com/SMKT13/HAL/commit/0a56b438d15594b01f733dcadca35ad3b517808a) | 0 | Already reachable from 5.5.1 |
| `feat/groww-inspired-hal-redesign-20261021` | [40dabe39ef0d](https://github.com/SMKT13/HAL/commit/40dabe39ef0d4e64bc5e2544496a19e552cbabd1) | 0 | Already reachable from 5.5.1 |
| `feat/hal-desk-3-1-position-first-20261023` | [df38836e6615](https://github.com/SMKT13/HAL/commit/df38836e6615e98b1c814a470cbda8a2a550c387) | 4 | Historical alternative; retain, semantic review outstanding |
| `feat/hal-desk-stage1-2-20261016` | [789e1698e34b](https://github.com/SMKT13/HAL/commit/789e1698e34b9c6c3553e4217601e0428a861108) | 0 | Already reachable from 5.5.1 |
| `feat/hal-hedge-finder-20261016` | [30002debafe7](https://github.com/SMKT13/HAL/commit/30002debafe76373d3f2ae9440881429cd489e1a) | 0 | Already reachable from 5.5.1 |
| `feat/hal-option-chain-intelligence-20261027` | [f9ffc7d180ff](https://github.com/SMKT13/HAL/commit/f9ffc7d180ffb6d28b7c02efcdb5c1dc7e1b7e8e) | 1 | Historical alternative; retain, semantic review outstanding |
| `feat/hal-options-lab-4-4` | [baca52513aae](https://github.com/SMKT13/HAL/commit/baca52513aae7c9bf7020ef6490a024560c0acac) | 17 | Historical research/UI lineage; retain, selective safety review |
| `feat/hal-options-lab-4-5` | [6d16d0966717](https://github.com/SMKT13/HAL/commit/6d16d0966717a077e8c0a278ac266425e1d9884a) | 22 | Historical research/UI lineage; retain, selective safety review |
| `feat/hal-trading-skills-coach-20261021` | [3d437272be0c](https://github.com/SMKT13/HAL/commit/3d437272be0c9cdc178dcbfb26656f595d00de60) | 0 | Already reachable from 5.5.1 |
| `feat/hal-v3-futures-participation-20261027` | [8e90c94fe335](https://github.com/SMKT13/HAL/commit/8e90c94fe335f4863d0911dee7281a4779b8c3d8) | 0 | Already reachable from 5.5.1 |
| `feat/hal-v3-protobuf-preview-20261027` | [84b83109fb60](https://github.com/SMKT13/HAL/commit/84b83109fb60f859bac7d565e38302d9d1b2aceb) | 0 | Already reachable from 5.5.1 |
| `feat/hal-v3-websocket-transport-20261027` | [840466d73924](https://github.com/SMKT13/HAL/commit/840466d739241f10ab1579e0138b7f4a77994c54) | 0 | Already reachable from 5.5.1 |
| `feat/held-put-v3-greeks-20261027` | [163143d0b269](https://github.com/SMKT13/HAL/commit/163143d0b26988cafa8bc330367bedff5dac6f9d) | 0 | Already reachable from 5.5.1 |
| `feat/nse-mcp-insights-4-3` | [fb6ee159d8f9](https://github.com/SMKT13/HAL/commit/fb6ee159d8f93f70a0c874772025f2afec8e181b) | 23 | Historical alternative; retain, semantic review outstanding |
| `feat/tradingagents-android-27-20261020` | [394a79d2b657](https://github.com/SMKT13/HAL/commit/394a79d2b657b7cbbb2c0cc1c2ee3d1e7681c1e1) | 0 | Already reachable from 5.5.1 |
| `feat/tradingagents-hal-desk` | [ae8e8a3f09eb](https://github.com/SMKT13/HAL/commit/ae8e8a3f09eb6d1ad7fed9d8659aee1b4eb89f76) | 0 | Already reachable from 5.5.1 |
| `feat/upstox-readonly-hal-fno-20261015` | [5c1bebe0fb24](https://github.com/SMKT13/HAL/commit/5c1bebe0fb24232ffd64ca3c21038851077011f4) | 0 | Already reachable from 5.5.1 |
| `feature/hal-atlas-5.5.0-simplification` | [c638fc3cb97f](https://github.com/SMKT13/HAL/commit/c638fc3cb97ff877405feca982344b41d78b9f29) | 0 | Green 5.5.1 source baseline |
| `feature/hal-atlas-ai-desk-5.4.0` | [c1f30f2869c4](https://github.com/SMKT13/HAL/commit/c1f30f2869c429f32d09f4af1d0f64f16e63ddf8) | 4 | Earlier CI/build lineage; retain current adapted fixes |
| `feature/hal-atlas-branding-20261119` | [a37e02394205](https://github.com/SMKT13/HAL/commit/a37e0239420513daa5b4235350be9036529fd60a) | 0 | Already reachable from 5.5.1 |
| `feature/hal-desk-4-7-quant-rebuild` | [42d28f9ab3b4](https://github.com/SMKT13/HAL/commit/42d28f9ab3b4032ff442e2aa3c51f5f76829b277) | 21 | Historical research/UI lineage; retain, selective safety review |
| `feature/hal-evidence-analysis-20261119` | [201a05f83435](https://github.com/SMKT13/HAL/commit/201a05f834350fe170575c3a3fe2002924a9e78a) | 0 | Already reachable from 5.5.1 |
| `fix/full-repo-audit-20261027` | [e0b48b127654](https://github.com/SMKT13/HAL/commit/e0b48b127654f7f2d75d2b7b6cca6ee5f3fd50f8) | 0 | Already reachable from 5.5.1 |
| `fix/hal-ci-build-20261201` | [0277683fab99](https://github.com/SMKT13/HAL/commit/0277683fab997f46f1f9b5056d556abbcd613580) | 3 | Earlier CI/build lineage; retain current adapted fixes |
| `fix/hal-desk-4-2-2-second-audit-20261111` | [db2a2e390af6](https://github.com/SMKT13/HAL/commit/db2a2e390af6b5d677a8eeb7fd09e076f267b716) | 0 | Already reachable from 5.5.1 |
| `fix/hal-desk-4-2-3-expiry-and-manual-marks` | [fdf1a349c99d](https://github.com/SMKT13/HAL/commit/fdf1a349c99d55a0c68cb0771ceb777e538ce110) | 0 | Already reachable from 5.5.1 |
| `fix/hal-desk-4-2-4-audit-and-signed-release` | [b18a995f20c3](https://github.com/SMKT13/HAL/commit/b18a995f20c3294500383c36bfb71ebac11b2b83) | 0 | Already reachable from 5.5.1 |
| `fix/hal-desk-4-2-audit-20261111` | [4bd4d7f20641](https://github.com/SMKT13/HAL/commit/4bd4d7f20641fb8d9454da536107c3a72548d6e3) | 0 | Already reachable from 5.5.1 |
| `fix/hal-gemini-max-tokens-20261021` | [446042964291](https://github.com/SMKT13/HAL/commit/446042964291adb137d4ba8491f215a490326384) | 0 | Already reachable from 5.5.1 |
| `fix/hal-stage1-stabilization` | [58ef60552f49](https://github.com/SMKT13/HAL/commit/58ef60552f49626b99e015625488276ceec81536) | 3 | Earlier CI/build lineage; retain current adapted fixes |
| `fix/hal-stage2-consolidation` | [6ae4253637d3](https://github.com/SMKT13/HAL/commit/6ae4253637d399a480fe806a4cd6e4ad0732c56c) | 4 | Earlier CI/build lineage; retain current adapted fixes |
| `fix/hal-stage3-expiry-calendar` | [6cccb82482d4](https://github.com/SMKT13/HAL/commit/6cccb82482d41c09a0cb5117786c3f8fa940c971) | 6 | Earlier CI/build lineage; retain current adapted fixes |
| `fix/hal-stage3-validation` | [539cca6ca315](https://github.com/SMKT13/HAL/commit/539cca6ca3150f6d00e53ae8390bfc71fd8253f5) | 5 | Earlier CI/build lineage; retain current adapted fixes |
| `fix/options-lab-4-5-1-audit` | [77b61d1ea08f](https://github.com/SMKT13/HAL/commit/77b61d1ea08f3c95096a6b8e086bfacec437fbce) | 30 | Historical research/UI lineage; retain, selective safety review |
| `fix/signed-v33-workflow-20261027` | [377307aabe45](https://github.com/SMKT13/HAL/commit/377307aabe45df42bd67dd4a0c90df0fb6be755d) | 0 | Already reachable from 5.5.1 |
| `main` | [99d161a2a7b8](https://github.com/SMKT13/HAL/commit/99d161a2a7b8fdbe368beb32c8967f70a909ba59) | 6 | Main ancestry joined by this merge |
| `rebuild/hal-atlas-5.3.0` | [651146da203d](https://github.com/SMKT13/HAL/commit/651146da203d9108d60a9728d07ee3546a66459b) | 0 | Already reachable from 5.5.1 |
| `rebuild/hal-desk-5-fincept` | [dfcfede57eb2](https://github.com/SMKT13/HAL/commit/dfcfede57eb2c8b13101acdecfe17998bd40a480) | 0 | Already reachable from 5.5.1 |
| `refactor/hal-desk-4-6-core-hardening` | [7a0ce5013cf8](https://github.com/SMKT13/HAL/commit/7a0ce5013cf8e694d07978582bf9c30b57ac28d1) | 34 | Historical research/UI lineage; retain, selective safety review |
| `release/hal-desk-5-0-local` | [9218c0e7a27b](https://github.com/SMKT13/HAL/commit/9218c0e7a27b946fe50b5f4c98b30d7087b2feb3) | 0 | Already reachable from 5.5.1 |
| `restore/hal-atlas-5.3.0` | [d282f223a9da](https://github.com/SMKT13/HAL/commit/d282f223a9dafa4e8b63e75678eddf76228cdc6c) | 0 | Already reachable from 5.5.1 |
| `upgrade/classic-blueprint-5.1.16` | [8546e673850a](https://github.com/SMKT13/HAL/commit/8546e673850a4d17f50699cbf7c7239a7e603ae6) | 1 | Historical upgrade lineage; retain, selective safety review |
| `upgrade/hal-atlas-5.1.17-daily-analysis` | [a5a328fc1d03](https://github.com/SMKT13/HAL/commit/a5a328fc1d03b506f573a46da0bb180e632e05d4) | 25 | Historical upgrade lineage; retain, selective safety review |
| `upgrade/hal-atlas-5.1.18-audit` | [b80053644d12](https://github.com/SMKT13/HAL/commit/b80053644d127088f544fe62d16dccaa08ce339f) | 26 | Historical upgrade lineage; retain, selective safety review |
| `upgrade/hal-atlas-5.1.19-fundamentals` | [11659d65d11b](https://github.com/SMKT13/HAL/commit/11659d65d11b4abf11f3dd652bf495586a8df11d) | 27 | Historical upgrade lineage; retain, selective safety review |
| `work/hal-accounting-implementation` | [0da31508d2c0](https://github.com/SMKT13/HAL/commit/0da31508d2c03736f9023a91f6f9eec578b65562) | 0 | Already reachable from 5.5.1 |
| `work/hal-breakeven-implementation` | [efd9dab96095](https://github.com/SMKT13/HAL/commit/efd9dab96095a512b2996eb70743378929eb93d4) | 0 | Already reachable from 5.5.1 |
| `work/hal-daily-review` | [aa315a7421b7](https://github.com/SMKT13/HAL/commit/aa315a7421b78ef6dbb54729b2d67ff39557b962) | 0 | Already reachable from 5.5.1 |
| `work/hal-lifetime-recovery` | [9eb154defe3a](https://github.com/SMKT13/HAL/commit/9eb154defe3a2301ecd1f514159e40a17a739b8c) | 0 | Already reachable from 5.5.1 |
| `work/hal-mobile-qa` | [e3f619d51f93](https://github.com/SMKT13/HAL/commit/e3f619d51f93c4f874b554794f3c530f0f550259) | 0 | Already reachable from 5.5.1 |
| `work/hal-period-reviews` | [92891e361023](https://github.com/SMKT13/HAL/commit/92891e361023780f8f8e9727a0b50ada0c112480) | 0 | Already reachable from 5.5.1 |
| `work/hal-private-signing-tools` | [40ea0ec28e66](https://github.com/SMKT13/HAL/commit/40ea0ec28e661ea967e303aceaba2e8633fef3ac) | 1 | Historical tool/signing workflow; do not activate |

## Remaining consolidation work

- Selectively reconcile useful historical audit fixes, with fresh tests. Preserve archived alternative designs, PAPER research history and old signing-tool branches without merging obsolete version identities or re-enabling retired routes.
- Review any remaining unique historical changes before declaring all compatible functionality integrated. Do not use an ancestry-only merge to hide unreviewed content.
- Main promotion is complete. Treat the old development and integration branches as historical checkpoints; do not continue development there. Branch removal is a separate operation; retain all original refs until explicitly reviewed.
- Continue the [31-item functional register](../android/docs/REMAINING-FUNCTIONS-5.5.1.md) and [private release acceptance](../android/docs/RELEASE-EVIDENCE-5.5.1.md). Signing, authenticated provider/device tests and populated original-key upgrade remain separate gates.

## Historical audit integration increment

Ported useful audit-lineage safeguards from the 5.1.18/5.1.19 and audit/hal-atlas-source work: period-tagged financial metric classification (including P/E and margins), precise same-day and future timestamp handling, withholding direction on integrity failure, valid volume history, protection-gap review across all put expiries, calendar-date expiry display, early legacy migration sanitization, and one shared CSV formula-escaping helper for desktop and Android. Regression fixtures added. Do not reintroduce older UI, package/version, or signing workflow. Remaining historical cash movement reconciliation and other unique alternative-branch features still require review. This increment passed both integrated regressions in run 47624404686.

## Main-only development and historical cash reconciliation

New development should branch from current main and enter through a reviewed PR. The canonical workflow on main runs on main pushes and ready-for-review PRs targeting main, with manual dispatch retained. Old branch workflow files remain historical snapshots. Historical settlement records are included in recorded settlement-cash totals using the shared history engine; funding and settlement cash remain excluded from trading P&L. These are recorded movements, not independently broker-reconciled cash statements. Both regression suites passed in run 47625657694.

## Historical reconciliation increment 2

PR #48 merged into main at 47e877abc31b1d225c2626a4a6038d117c9ef48e after both web and Android regression passed (run 47625657694, failed Android job retried after Maven Central throttling). The recorded settlement-cash fix is now integrated. This follow-up restores dated-news session bounds, malformed-news tolerance, quote freshness only with verified REST/retrieval/trade clocks, and native UTF-8 export limits matching restore. Both regression suites passed in run 47627123267; PR #49 merged into main at 5a80b232a0259fc58883dd540dc9e77141aaca3b.

Historical lineage checks: the 5.1.16/17/18/19 upgrade tips are ancestors of audit/hal-atlas-source; its useful news, fundamental, backup/CSV and cash reporting fixes have been selectively carried forward. The ARENA sizing branch is an ancestor of the ARENA workspace and design/hal-atlas tips; its obsolete navigation is not restored. Current code retains the Options Lab calculation/PAPER ledger regressions, read-only NSE modern and legacy transport, viewer authentication and origin protection, and version-derived signing/build names. Quant Lab's standalone interface is superseded by the approved simpler navigation. These checks are targeted, not a claim of exhaustive equivalence across every divergent historical commit. Preserve all historical refs and release evidence; do not declare remaining unique features fully reconciled until assessed.

## Historical lineage comparison — additional evidence

The 3.1 position-first branch used retired pre-engine4 UI and removed rollover; its old routes and version/signing configuration are superseded by the current app (not merged wholesale). The option-chain intelligence branch contains a single old browser-test change for the old Today/Markets views; the current navigation uses F&O in Analysis. The 4.5.1 audited Options Lab advanced engine and its three calculation test files are byte-identical to main. The 4.6 core-hardening branch's options engine, immutable PAPER ledger regression, Python API and authentication tests are byte-identical to main. The later native NSE client is present but differs from the 4.3 branch; it retains both protocol modes. The historical expiry-clock document is byte-identical to main; parity tests have evolved. Older build and signing branches must not replace the current version-derived names or private upgrade gate.

This increment completes the shared CSV escape path for imported-history CSV in addition to the journal and desktop exports, and preserves sanitized migration metadata in schema-2 preview. Both fixes passed web and Android regression in run 47632191394; PR #50 merged into main at 7ee617dce97277fa3cc8ade4effaa9b768ed32cd. Older design-only alternatives remain recoverable by their recorded branch references. Further semantic comparison of distinct quantitative tools and remaining useful non-UI functionality is open. No branch deletions or old-version release certifications are implied.

## Historical quantitative reconciliation

Recovered the ARENA whole-lot sizing calculation from 131a6773, with integer-paise boundary handling and current supported quantity limits. It is a deterministic, read-only engine helper, not a restored workspace, live recommendation or guaranteed stop-loss bound. It does not account for slippage, charges, gaps or margin, and has no new UI in this increment. Tests cover exact budget boundaries, zero affordable lots, fractional-paise rejection and supported quantity/overflow guards. The current separate scenario, Monte Carlo, hedge and backtest engines remain authoritative for their respective models; the old Quant Lab's duplicate interface is not reactivated. This targeted recovery does not certify every unique historical feature. Both regression suites passed in run 47633792629; PR #51 merged into main at fe60dd1beff4a6246d74ef81f10bfdbd70d0caff.

## Historical news grouping reconciliation

Restores the useful dated official-report grouping from audit/hal-atlas-source with a conservative variant: only a single identified aircraft programme and single matching crore amount within three days can join a rewritten unofficial order headline to a uniquely matching official report. Conflicting explicit event dates, ambiguous official candidates and repeated headlines outside the window remain separate; all grouped reports retain source attribution. Generic undated identical-headline grouping is retained for compatibility, not asserted as proof of event identity. Focused synthetic tests added. Both regression suites passed in run 47635256086; PR #52 merged into main at bfe4bff31e47b1d82c669e31279102bdc2d5df0a.

Remaining archive policy: older alternative workspaces, duplicate quantitative interfaces, obsolete release identities and old signing workflows are retained as recoverable historical source, not reactivated as features. Frozen/repriced historical hedge comparison archives and old agenda UI are not automatically reinstated; they would require explicit product scope and compatibility review. Current approved functionality continues in the separate remaining-functions register. No claim of exhaustive equivalence or release certification.

## Verified branch-retirement register — after PR #52

Snapshot: bfe4bff31e47b1d82c669e31279102bdc2d5df0a. GitHub default branch is main. All 67 original branch names remain present; 66 non-main tips are unchanged. Six consolidation branches were added, bringing the total to 73. No open pull requests at this snapshot. PRs #47–52 are merged; their source candidates passed integrated web and Android regression. The latest push workflow 47636127831 was not complete at inspection. This is a branch-retention decision register, not a signed release or exhaustive behavioral equivalence certificate.

| Category | Count | Decision |
|---|---:|---|
| Authoritative main | 1 | Keep |
| Historical branches reachable from main | 48 | Eligible for retirement after explicit approval and checking external dependencies |
| Divergent original branches | 24 | Retain intact; no deletion without durable archive refs and review |

The 48 reachable branches comprise the 41 original ancestor branches, original active development tip, and six integration/maintenance branches. The original inventory established the 41 as ancestors of the active development tip; the current comparison confirms that tip and the six new tips are ancestors of main. Reachability is not proof that no external CI, documentation, installed-release or recovery workflow depends on the branch name. Recheck all live tips and dependencies before any cleanup.

### Consolidation branches — verified zero unique commits versus current main

| Branch | Immutable tip |
|---|---|
| `fix/hal-consolidated-history-export` | [42bc9e075cbf](https://github.com/SMKT13/HAL/commit/42bc9e075cbf86a7e772df56db8c4b1d7106f2d1) |
| `fix/hal-historical-news-grouping` | [33b824a1dea0](https://github.com/SMKT13/HAL/commit/33b824a1dea06b88ae8fc426463ef69c1c733e3c) |
| `fix/hal-historical-news-safety` | [cbab10136aab](https://github.com/SMKT13/HAL/commit/cbab10136aab9655aaef57c71a7cbafe83bd1a15) |
| `fix/hal-historical-sizing` | [ab86510ac92d](https://github.com/SMKT13/HAL/commit/ab86510ac92de9cacb98f5861524d82f2a628a2d) |
| `integration/hal-consolidated-20261206` | [a06d567568a5](https://github.com/SMKT13/HAL/commit/a06d567568a5254c03d94f2373d631904b0b5b1f) |
| `maintenance/hal-main-consolidation` | [ccf2397b7e4b](https://github.com/SMKT13/HAL/commit/ccf2397b7e4b577d7cd0c768181317ea2119e32c) |

### Divergent history — verified against current main

| Branch | Unique commits | Source disposition |
|---|---:|---|
| `arena-futures-sizing` | 1 | Sizing engine recovered by #51; old UI retained only in archive |
| `arena-workspace` | 2 | Sizing engine recovered; alternative workspace superseded |
| `audit/hal-atlas-source` | 31 | Targeted evidence, news, history, CSV and cash fixes recovered; old blueprint retained |
| `ci/hal28-signed-build-20261020` | 3 | Old signing workflow must not be reactivated |
| `design/hal-atlas` | 16 | Alternative design; quote/backup/sizing recovered; frozen comparison archive and agenda not restored |
| `feat/hal-desk-3-1-position-first-20261023` | 4 | Retired old routes; removal of rollover conflicts with current scope |
| `feat/hal-option-chain-intelligence-20261027` | 1 | Old browser-test-only variant; superseded navigation |
| `feat/hal-options-lab-4-4` | 17 | Options Lab historical research; current engine/test lineage retained, no old UI |
| `feat/hal-options-lab-4-5` | 22 | Options Lab historical research; current engine/test lineage retained, no old UI |
| `feat/nse-mcp-insights-4-3` | 23 | Current native client supports both protocols; retain original transport checkpoint |
| `feature/hal-atlas-ai-desk-5.4.0` | 4 | Version-aware build fixes adapted; old version gate not reactivated |
| `feature/hal-desk-4-7-quant-rebuild` | 21 | Current separate risk/backtest/Monte Carlo models; old Quant Lab UI retained only historically |
| `fix/hal-ci-build-20261201` | 3 | Version-aware CI and packaging adapted |
| `fix/hal-stage1-stabilization` | 1 | Current AI policy and regression supersede old variant |
| `fix/hal-stage2-consolidation` | 1 | Build/deployment and root-wrapper fixes adapted |
| `fix/hal-stage3-expiry-calendar` | 1 | Current date-aware expiry rules retained |
| `fix/hal-stage3-validation` | 1 | Current web valuation and WebView safety supersede old variant |
| `fix/options-lab-4-5-1-audit` | 30 | Audited advanced engine and three test files match current source |
| `refactor/hal-desk-4-6-core-hardening` | 34 | Identical PAPER ledger engine/tests and Python auth/tests; current origin policy retained |
| `upgrade/classic-blueprint-5.1.16` | 1 | Ancestor of historical audit tip; superseded blueprint |
| `upgrade/hal-atlas-5.1.17-daily-analysis` | 25 | Ancestor of historical audit tip; daily analysis recovered |
| `upgrade/hal-atlas-5.1.18-audit` | 26 | Ancestor of historical audit tip; evidence/expiry fixes recovered |
| `upgrade/hal-atlas-5.1.19-fundamentals` | 27 | Ancestor of historical audit tip; fundamental classification recovered |
| `work/hal-private-signing-tools` | 1 | Private local tooling checkpoint; preserve, do not activate old workflow |

Keep every divergent branch recoverable. Do not manufacture ancestry-only merges, merge obsolete trees, delete refs, or revive old signing pipelines. The source consolidation baseline is ready for further approved implementation through main; remaining feature acceptance, original-key signing and private populated upgrades are separate work. The current connector does not expose a branch-delete or archive-tag operation. No branch cleanup has been attempted. Preserve historical branch names unless an explicit retirement procedure is approved and verified.

## Consolidated main checkpoint — PRs #47–64
Main at ca03e4b1a30e7cf83e818db0f3e13fa942edda54 passed both jobs of [47656768818](https://github.com/SMKT13/HAL/actions/runs/47656768818). All PRs #47–64 merged, including signed native exposure modelling, reviewed native position entry, listed contract selection, primary Portfolio access, valuation and native ledger safeguards. Main unsigned artifact independently verified; see android/docs/RELEASE-EVIDENCE-5.5.1.md. The historical branch register above is an earlier snapshot, not a fresh branch count. Preserve all existing refs; no branch deletion or archival mutation performed. Source consolidation does not establish exhaustive feature equivalence, complete interoperability, or original-key release acceptance.
