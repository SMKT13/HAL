# HAL Atlas

Personal research, derivatives risk and portfolio accounting for **Hindustan Aeronautics Limited (NSE: HAL)**. This repository contains two **separate** applications: the primary HAL Atlas Android app (formerly HAL Desk) and an older desktop/browser viewer. Neither application sends orders or transfers funds. Android supports explicitly reviewed read-only broker-position imports; it does not silently replace the saved book.

## Project status — 6 December 2026

| Area | Status |
| --- | --- |
| Canonical development branch | `main`; consolidation and subsequent reviewed fixes merged |
| Latest inspected code checkpoint | [d50c7e0](https://github.com/SMKT13/HAL/commit/d50c7e05707f2cb80fc49f67cbc2bf2ed635a3c9), protecting completed-trade basis during position corrections |
| Latest inspected regression | [47658559519](https://github.com/SMKT13/HAL/actions/runs/47658559519) passed both suites, as recorded in the merge commit; [main push run 47662845397](https://github.com/SMKT13/HAL/actions/runs/47662845397) was in progress at inspection |
| Independently documented unsigned artifact | [Consolidated checkpoint ca03e4b](https://github.com/SMKT13/HAL/actions/runs/47656768818/artifacts/15990747449): 565 JS tests, 71 browser checks, 195 native tests in each debug/release configuration; not the latest code or a signed release |
| Signed release | 5.5.0 is the last documented signed release; 5.5.1/code 62 remains an unsigned candidate |
| Release acceptance | Original-key signing, populated migration/upgrade, authenticated Upstox and Gemini, physical-device UI/accessibility, and remaining functional gaps are open |

The consolidated implementation includes native signed futures/options exposure, listed-contract entry and rollover, reviewed position corrections, dated settlement and pre-expiry scenarios, daily-loss monitoring, ledger integrity and indicative bid/ask close estimates. These are implemented capabilities, not a claim of complete cross-platform accounting parity or live acceptance.

Develop from `main` using short-lived reviewed branches. Historical branches remain recoverable; do not merge obsolete UI or signing workflows merely to eliminate divergence. See the [consolidation register](docs/REPOSITORY-CONSOLIDATION.md) for historical branch dispositions and the [Actions dashboard](https://github.com/SMKT13/HAL/actions) for current CI results.

## Current release sources

| Application | Source | Version | Storage |
| --- | --- | --- | --- |
| Android HAL Atlas | `android/` | **5.5.1 unsigned CI candidate**, versionCode **62** | SQLite real-book schema 4, protected Android Keystore credentials, separate PAPER research cache |
| Desktop/web HAL viewer | `src/`, `backend/`, `server.ts`, `server.py` | Separate web product | Browser-origin-local portfolio, optional local Python market feed |

**The two apps do not automatically share positions, history, model outputs or subscriptions.** Export/import only through documented, validated formats. The web viewer is not the canonical Android portfolio.

## Current navigation and scope

The Android app has three primary destinations: **Analysis**, **Portfolio**, and **Ask Atlas**. Settings and notifications are available from the header.

- **Analysis:** evidence-led market review, cash and exact-expiry futures charts, technical indicators, F&O and news/company research. Missing or stale observations remain explicitly unavailable.
- **Portfolio:** actual positions, booked and open P&L, history, risk, dated stress scenarios, completed close/rollover review, backup and recovery. Short futures and call/put editing are supported in the native terminal; the legacy WebView and desktop long-futures/protective-put editors remain guarded until full parity is verified.
- **Ask Atlas:** local-first explanations and optional consented Gemini requests. Deterministic app calculations remain authoritative.
- **Settings and notifications:** read-only connection settings, display preferences, diagnostic and recovery tools. Live-provider and physical-device acceptance remain release gates.

The retired standalone Options Lab, Quant Lab and backtest navigation are not active product requirements. Older source and research remain recoverable through Git history. The separately developed standalone Android app (package `in.smkt.halatlas`) is not this repository's legacy package and must not be merged into it.

**Authoritative status and navigation:** [remaining 5.5.1 functions](android/docs/REMAINING-FUNCTIONS-5.5.1.md), [release evidence](android/docs/RELEASE-EVIDENCE-5.5.1.md), and [repository consolidation register](docs/REPOSITORY-CONSOLIDATION.md). Historical guides describe their own versions and do not override these documents.

## Run and test

### Android source

The canonical Android Gradle project is `android/`; root Gradle launchers delegate to its pinned wrapper. See [5.5.1 verification evidence](android/docs/RELEASE-EVIDENCE-5.5.1.md). CI artifacts are unsigned, not approved for installation over a signed app.

Requires **JDK 17**, Android **SDK 35** and Build Tools **35.0.0**, Gradle wrapper **8.10.2**, Node **22** and pinned npm packages.

```sh
cd android
npm ci
npm test
npx playwright install chromium
npm run test:ui
HAL_BASELINE_APK=/path/to/HAL-Atlas-5.3.0-signed.apk ANDROID_SDK_ROOT="$ANDROID_HOME" bash scripts/release-5.4.sh build
```

**Generated assets:** `app/src/main/assets/desk4.js` and `web-assets-sha256.json` are generated artifacts, **not committed files**. The pinned build script `scripts/build-assets.js` regenerates them for browser tests, and Gradle automatically regenerates and verifies them before Android packaging. No hand-edited or stale WebView bundle is used as source of truth.

Android application ID stays `in.smkt.haldesk`. An upgrade requires the **original HAL signing certificate**, not a new keystore. Use [private local signing instructions](android/INSTALL.md); never commit, paste into issues, or upload the JKS/password to CI.

### Desktop/web viewer

```sh
npm ci
cp .env.example .env
npm run lint
npm run test:python
npm test
npm run test:web-engine
npm run build
npm run dev
```

Set a **separate** `HAL_VIEWER_KEY` and any optional provider credentials in the local environment. Web API routes require viewer authentication. For production behind a reverse proxy, set `HAL_PUBLIC_ORIGIN` to the actual HTTPS origin; POST-origin checks include scheme and port. The optional standalone Python server also requires the viewer key for all `/api/*` endpoints.

See [web viewer deployment](docs/WEB-VIEWER.md), [Android architecture](android/README.md) and [provider capabilities](android/docs/API-CAPABILITIES.md).

## System boundaries and reliability

- **Financial accounting:** deterministic, revision-checked local saved book; exact expiry and lot validation; actual positions are never merged with hypothetical paper positions.
- **Market adapters:** direct read-only Upstox Android access; independent official NSE cash research; cached/offline states explicitly marked. Web feed is a separate service.
- **Security:** native Keystore AES-GCM, HTTPS and request allowlists, restricted bundled WebView origin, backup credential screening, no Android cloud/device transfer of the book or credentials. Keep any public clone free of signing material.
- **Regression gates:** Node finance tests, Android native/Robolectric tests, AI policy tests, lint, browser simulations, and local unsigned release APK assembly. These tests **do not** establish live Upstox access or a physical-device upgrade.
- **Android release process:** follow the [local release guide](android/docs/LOCAL-RELEASE.md) to build and verify the APK, then sign with the original certificate.

A previous HAL Desk 5.0.0 APK is documented as built from [release source 9218c0e](https://github.com/SMKT13/HAL/commit/9218c0e7a27b946fe50b5f4c98b30d7087b2feb3). Its SHA-256 is `d6d61285ce24ef9de4249c453b1a005379a51a35e76f178cebf2df303f890a4d`.

## Historical refactor (4.6)

The 4.6 source refactor removes stale generated files, adds an immutable PAPER ledger state machine (with backward-compatible old draft migration), requires authentication on the optional Python API, validates complete HTTPS origins for web AI POSTs, and expands regression coverage. **It is not a claim that every historical module was rewritten or every issue is eliminated.** Physical installation, original-key signing and authenticated broker validation remain release acceptance steps.

See [refactor audit and remaining tasks](docs/REFACTOR-4.6.md).

**HAL Atlas 5.3.0 is the restore baseline.** Keep its signed APK and a separately verified data backup. The 5.5.1 candidate uses the same package ID and requires the original signing certificate.
