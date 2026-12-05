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
