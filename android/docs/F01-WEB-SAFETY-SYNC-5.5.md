# 5.5 F01 — synchronize verified web financial and provider safeguards

The 5.5 branch at 796c1dd2efd259ea07f27f378b72b73590f9afd9 had no divergent feature changes in the web application, backend, root test suite or web-engine relative to the merge base a37e0239420513daa5b4235350be9036529fd60a. It was six main commits behind. Port the exact main 99d161a2a7b8fdbe368beb32c8967f70a909ba59 blobs in these paths, including the tested PR42/43/44/45 web fixes, environment example and Render model setting. No deployment action or credentials change.

Most importantly, web expiry handling now uses the same HAL stock F&O closing clock as Android, blocks expired unreconciled marks and zero manual futures marks, retains zero put marks where appropriate, and includes cross-platform synthetic ledger/payoff and expiry-boundary tests. Include the corresponding UI/backend time propagation, tests, docs and root script registration, not merely the engine file. The existing Android engine already has the three date regimes.

Exact copied paths:
- .env.example
- backend/app.ts
- docs/HAL-EXPIRY-CLOCK.md
- docs/STAGE3-VALIDATION.md
- feed_service.py
- package.json
- render.yaml
- research_feed.py
- src/components/AICopilotView.tsx
- src/components/MarketsView.tsx
- src/components/OverviewView.tsx
- src/components/PositionsView.tsx
- src/components/ResearchView.tsx
- src/components/SettingsModal.tsx
- src/components/UI.tsx
- src/utils/api.ts
- tests/api.test.ts
- tests/book.test.ts
- tests/ui.mjs
- web-engine/analytics.js
- web-engine/core.js
- web-engine/tests/analytics.test.js
- web-engine/tests/core.test.js
- web-engine/tests/parity.test.js

No Android source, signing, existing actual records or standalone package changes in this commit. Fresh CI must validate the integrated branch. This is a targeted synchronization, not a merge or claim that all main fixes or all portfolio features are complete.
