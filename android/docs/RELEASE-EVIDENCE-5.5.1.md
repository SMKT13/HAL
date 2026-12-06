# HAL Atlas 5.5.1 — verified unsigned checkpoint (2026-12-05)

Scope: legacy in.smkt.haldesk only, version 5.5.1/code 62. Not the standalone application.

## Evidence
- Tested source: a1129d4f10dbce2e6593c6db3b766d3fa34b6757.
- Full web and Android workflow: https://github.com/SMKT13/HAL/actions/runs/47530228661 (success).
- Android job: 145705522560. 539 JavaScript tests passed, native AI checks, Python suite, release native tests, lint, Chromium checks, unsigned assembly and packaged audit succeeded.
- APK bytes reported by CI: 43,172,013. APK SHA-256: `3aaa48c323173819c6e9242f37fc985ab33ef0a3c9614840f02e450a14ee1744`.
- Artifact: https://github.com/SMKT13/HAL/actions/runs/47530228661/artifacts/15936329413 (42,614,745-byte ZIP archive, seven-day retention). Archive SHA-256: `b321d46de47c5272dbe2716b2f0c2299724671c823a29a2094b69c0430386eb1`. Archive digest is not APK digest.
- CI confirmed exact application identity, expected permissions, 16 KB ZIP and six 64-bit ELF library alignments, 37 asset hashes, no recognized credential patterns among 214 ZIP entries. CI explicitly did not verify a signing certificate or previous APK. No independent extraction of this candidate archive in this session.

## Retained signed APK identity
Original Library files copied read-only and SHA-256 computed locally:
- HAL-Atlas-5.3.0-signed.apk: 43,085,031 bytes; `04e2920b5c7924ae142ac6d84618cd34d2eae7d73d5098b70392cc228204e4c1` matches the release script pinned baseline.
- HAL-Atlas-5.5.0-signed.apk: 43,146,609 bytes; `04f2b656df0fcbb84986be79536688f40d2c348b8dce6007cb033f8fc533bf1e` matches the retained 5.5.0 verification report.
- Prior report records original certificate SHA-256 a9e9cd47ef90edc5771ef9ec75046e1ff9033ad043f00325f286173b96837382. Android signing tools not available in the current local session; hash match is not fresh signature verification.

## Main integration
Compared main 99d161a2a7b8fdbe368beb32c8967f70a909ba59 against the tested checkpoint: 24 of 45 changed paths are byte-identical. 21 differ, including deliberately newer release/version, workflow, financial safeguards and AI/navigation implementation. Do not equate matching paths with a completed merge. Root README and ignore rules corrected in this documentation follow-up. Further semantic reconciliation is required. No merge or force push.

## Remaining gates
Extra local release-script debug and coverage checks, private populated schema-1 and Room-v2 migration rehearsals, exact accepted unsigned digest, original-key signing and populated physical-device upgrade/live-provider acceptance remain pending. Keep original signed APKs and independent verified backups. Do not uninstall or overwrite private records. Existing 5.5 feature audit open items remain; passing CI is not proof of complete approved functionality.

## Superseding verified unsigned checkpoint
- Source: 44c7fd767a42c4a9f3a37fd744d72a44a93f2791; full workflow https://github.com/SMKT13/HAL/actions/runs/47531539036 passed both jobs.
- Android job 145709612685: 539/539 JS tests, browser regression including responsive chart changes, release native tests and lint, packaged audit, 37 asset digests and no recognized credential patterns across 214 entries.
- APK size 43,172,005 bytes; SHA-256 `0327e23c6655db6a5fb20ef1d025901da350609952d68e4fad8729d65dde0926`.
- Artifact https://github.com/SMKT13/HAL/actions/runs/47531539036/artifacts/15937991688 (42,615,100-byte ZIP, temporary).
- Both retained signed baseline APK file hashes were independently recalculated in the local container and match the hashes listed above. No new cryptographic signature verification is claimed.
- This follow-up adds debug native tests and debug lint to CI and retains their reports. New workflow success is required before those gates can be marked passed on the revised checkpoint. The independent Kotlin smoke, original signing baseline verification and actual populated-device checks remain separate requirements.

## Superseding expanded verification — 2026-12-05
- Tested source: d75774935445e9d9f96b2286e113cbd28382a1fb; workflow https://github.com/SMKT13/HAL/actions/runs/47532239633 passed both jobs. Android job 145711796507 passed 540/540 Node tests, both release and debug native regression and lint, browser checks, packaged audit, 37 asset hashes and no recognized credential patterns across 214 entries.
- APK: 43,172,005 bytes, SHA-256 `0327e23c6655db6a5fb20ef1d025901da350609952d68e4fad8729d65dde0926`, identical to the prior 44c7fd7 APK. Artifact https://github.com/SMKT13/HAL/actions/runs/47532239633/artifacts/15937868479 (42,667,258-byte archive, temporary); debug and release reports included.
- Local standalone Kotlin coverage smoke executed with kotlinc 1.9.0 / JRE 21, using Git-blob-verified NativeCoverage.kt (eab146b721e751d127c9cbb89448a45ff5db464c) and native-coverage-smoke.kt (97ca3325d8f2df4e5784052662bcb6895ee72b64). Output: PASS: HAL Atlas native coverage standalone smoke checks.
- Independently verified both retained 5.3.0 and 5.5.0 APKs: expected file hashes, v2/v3 RSA PKCS#1 SHA-256 signer signatures over signed data, certificate/public-key binding and recomputed chunked SHA-256 APK content digests (each scheme ID 0x103; v3 signed SDK range 24..2147483647). Both certificate SHA-256 values equal the pinned original certificate. This is a scoped independent cryptographic check using Python cryptography, not an Android apksigner run or device install. It supersedes the earlier hash-only baseline observation.
- Remaining: full main semantic reconciliation, private populated database rehearsal, accepted unsigned digest in reviewed original-key release procedure, signing and physical-device/live-provider acceptance. No private signer or actual user database used. No signed 5.5.1 APK produced.

## Superseding release checkpoint — 2026-12-06 IST
- Tested executable source: 6ae34fc18f13e71e8909a1e3bfeedf0b4c8f655c. Both CI jobs succeeded: https://github.com/SMKT13/HAL/actions/runs/47550235032. Android job 145768004007; web job 145768003635. 540/540 Android JS checks twice, 68 synthetic-bridge browser integration checks twice, debug/release native unit tests and lint, unsigned APK, packaged identity and content audit. 37 generated asset hashes; no recognized credential patterns in 214 entries.
- APK size 43,193,773 bytes; SHA-256 `6bb5d2894c9bb48a8e7c1b317a34817ca8006255543a2b0ed33e0789d04ddc6c` (reported by CI; artifact not independently extracted here). Artifact https://github.com/SMKT13/HAL/actions/runs/47550235032/artifacts/15945786133; ZIP size 42,695,806; ZIP SHA-256 `de886d3b2a20994fce4d1415ab520aa86ae7db1176b04595997f84f816bf965d`. CI explicitly reports baselineCertificateVerified=false for the unsigned candidate. No signed 5.5.1.
- Independently re-ran cryptographic checks of the retained signed 5.3.0 and 5.5.0 APK bytes on 6 December: both file hashes match the retained baseline records; v2 and v3 RSA PKCS#1 SHA-256 signatures (algorithm 0x0103) over signed data, embedded certificate/public key binding, and recomputed APK chunked content digests pass. Both pinned certificate fingerprints match. v3 SDK range 24..2147483647. This limited verifier is not a substitute for Android apksigner or an installed-device acceptance test. Local kotlinc -version reports 1.9.0 / JRE 21.
- Since the prior checkpoint: exact chain/IV/expiry corrections; private DB preflight hardening; explicit broker sync review with stale-preview rejection; native quote identity/trade clocks and independently listed instrument matching; archive control preservation, read-only comparison, memory-only SQLite reconstruction, three manually saved encrypted native copies and blocking incomplete legacy restores on Room v2. All these increments are covered by successful CI at the current executable checkpoint. No native live restore or automatic pre-change snapshots are claimed.
- Main remains 99d161a2a7b8fdbe368beb32c8967f70a909ba59. No merge performed. Full requirement reconciliation remains open. The retained Legacy Applications folder has signed 5.5.0 as its newest signed APK at this check; no populated private database rehearsal or actual signer use performed. Required next: automatic pre-change recovery and complete native restoration design/acceptance, remaining feature reconciliation, private populated schema-1 and Room-v2 rehearsal, original-key signing of accepted exact candidate, same-signer in-place Android acceptance, authenticated provider checks. Do not treat synthetic memory roundtrip as private populated-device proof.

## Release-blocker checkpoint — 2026-12-06 IST

Verified executable checkpoint f40ee82a3ff52357dd2af85c64bb7e19a09bfead: both jobs passed https://github.com/SMKT13/HAL/actions/runs/47601888383 (Android 145931741115, web 145931741362). 540/540 JS checks and 69/69 synthetic-bridge UI checks, each twice; debug/release native checks, lint, unsigned packaging and 37 asset digest checks across 214 entries. CI-reported APK size 43,208,597 bytes, SHA-256 `c660e1d31737faec2e2ce1123363d464dddf11c7ea290be80cc42202d3ca3e54`. Temporary artifact https://github.com/SMKT13/HAL/actions/runs/47601888383/artifacts/15967289096 (42,713,037-byte ZIP; ZIP SHA-256 `5a9f3f5d474debd8491801da4120cb583b27c2acb0cac9a2469dbd8d8bb51bd3`). Not independently extracted or signed in this session.

Subsequent implementation:
- 71b95591aca457e89b40bb0e69365e5dbcb3e858: explicitly confirmed, single-use reviewed populated financial restore with atomic authenticated pre-restore snapshot, exact scoped restoration, legacy mirror reconciliation and rollback; requires complete versioned goals in source and destination and enabled automatic recovery. Older/incomplete archives or unreconciled targets remain inspection-only. New tests are not yet verified at this checkpoint (run 47602472123 in progress).
- 8ed4e6ee6c584484e3c8b5ef9169c0a72139a7ef: strict broker quantities, duplicate economic contracts, independently verified listed metadata, no unvalidated mark, preview age measured from request start. Run 47602631902 pending at this checkpoint. No further speculative feature changes before reviewing its result.

### Reconciliation against 5.5.0 verification report and approved release scope

| Area | Verified or implemented | Remaining acceptance / gap |
|---|---|---|
| Identity, build, UI navigation | Legacy package, 5.5.1/code 62; 3-tab current navigation and retained PAPER/research records; green prior regression | Final exact executable candidate CI, Android UI/accessibility and scroll/theme/device replay |
| Financial core | Expiry/mark/fee/hedge/rollover safety, synthetic parity, manual reconciled session P&L | Unified native/WebView/desktop engine, broker-confirmed prior settlement/execution and charges, native-only/full short-call parity |
| Market/research | Independent listed metadata, foreground refresh and fail-closed unavailable states | Authenticated live-provider and full period/indicator/disclosure/option-liquidity parity |
| Broker | Explicit review, read-only, preserves local unmatched rows | Latest strict row validation CI; live account/transaction matching |
| Recovery and preservation | Combined encrypted source, manual/automatic three-copy recovery, read-only rehearsal, empty restore, versioned recovery goals verified through f40ee82 | Latest populated restore CI/device; older goal adoption and incomplete-archive handling; unrelated historical recovery tables and non-financial preferences excluded; no claim of full arbitrary database recovery |
| AI and alerts | Encrypted AI history export/merge, conversation titles, consent controls, inbox/freshness safeguards | Persistent local turns, full scoped consent/revocation and complete adaptive/background notifications and cooldown parity |
| Diagnostics | Redacted export | Full seven-day retention and device performance/diagnostic acceptance |
| Main fixes | 99d161a2a7b8fdbe368beb32c8967f70a909ba59 remains main; many exact or adapted fixes integrated | Final semantic review of divergent paths; not an actual branch merge |
| Release | Retained original APK identity evidence and previous unsigned CI artifacts | Actual private populated v1/v2 database rehearsal, reviewed local release procedure, original signer and exact unsigned digest, backed-up same-signer upgrade and authenticated providers |

Current environment check: java and kotlinc available; adb, emulator, Android build-tools/SDK, Gradle and configured HAL_SIGNING_KEY_FILE/HAL_SIGNING_PASSWORD_FILE were not available. No actual private populated database was accessed. The Legacy Applications folder inventory still shows 5.5.0 as newest signed APK. Do not retrieve or disclose key material merely to bypass missing upgrade acceptance; signer access must be in the authorized local release environment. Separate standalone package unchanged. Do not merge main, uninstall the trusted app, or issue a substitute-signed APK.

Next: finish only acceptance-blocking defects from the final exact candidate regression and approved requirements; use the existing reviewed release procedure with private data and original signer in the authorized Android environment. Preserve the old signed APK and off-device backup. Deliver signed 5.5.1, source and evidence to /Hal/03 Legacy Applications/ only after all required acceptance, otherwise report blockers explicitly.

## Final green unsigned candidate — 2026-12-06 IST

Executable source: bd5472b4048c8daa69088d558a57893f7ca8b766. Both jobs in run 47603203137 passed, after the test-only missing Cursor import correction (web 145935897008, Android 145935897170). Latest populated financial restore and strict broker import regressions are included.

- 540/540 JS tests and 69/69 synthetic-bridge browser integration checks, each twice.
- Downloaded native test reports: 167/167 debug and 167/167 release unit tests, zero failures and zero ignored; both lint jobs and unsigned assembly passed.
- Downloaded artifact 15968137467: https://github.com/SMKT13/HAL/actions/runs/47603203137/artifacts/15968137467. Independent local ZIP byte count 42,716,620, SHA-256 `fb02a85a9c0bfc8b7948188334ac12059b5d655b65bedd7854dd963bf04540a8`; CRC check passed. Extracted sole APK byte count 43,211,313, SHA-256 `9cd3777848e68578fb992ecac13b236dedf150dcf199c0df876a548364e34757`. Both match CI. Packaged source-commit report matches executable source. CI identity report confirms in.smkt.haldesk / 5.5.1 / 62, 16 KB ZIP and six native ELF alignments; 37 asset digests checked; no recognized credential patterns across 214 APK entries. CI explicitly reports unsigned packaging only and no baseline certificate verification for this candidate.
- This supersedes earlier unsigned candidates. No rebuild or executable source change is required to record this evidence. This is not final release acceptance: private populated schema-1 and schema-2 rehearsals, original-key local signing and backed-up installed-device upgrade/live-provider acceptance remain outstanding, along with the previously documented requirement gaps. Local tool check confirms no adb, emulator, Android SDK/build-tools, Gradle, or configured signing file paths. Do not mark the candidate accepted for signing merely because CI passed. Do not install this unsigned artifact over the trusted app or use a substitute signer. Main and standalone app unchanged.
