# HAL legacy release readiness — 2026-12-05

Scope: repository SMKT13/HAL, package in.smkt.haldesk only. The standalone in.smkt.halatlas app is independent and is not a release candidate from this repository.

## Verified checkpoints

- Main 5.2.0: 99d161a2a7b8fdbe368beb32c8967f70a909ba59; post-merge run 47487400598 passed both jobs. Unsigned candidate/reports artifact present (31,716,798 bytes compressed archive). https://github.com/SMKT13/HAL/actions/runs/47487400598
- Recovery 5.3.0: restore/hal-atlas-5.3.0 at d282f223a9dafa4e8b63e75678eddf76228cdc6c, unchanged.
- 5.4.0: c1f30f2869c429f32d09f4af1d0f64f16e63ddf8; run 47484346204 passed both jobs and published unsigned candidate/reports (42,571,103 bytes compressed archive). https://github.com/SMKT13/HAL/actions/runs/47484346204
- 5.5.0: e552af6137d68549d41cfa0d43a1808ddec1a4cf; run 47489394609 web passed, Android 523 JavaScript tests and native AI checks passed, 31 of 55 browser checks passed before loading-state failure. This patch keeps connection header state synchronized during focused form edits, including refresh start, error and resume. Fresh CI required. https://github.com/SMKT13/HAL/actions/runs/47489394609

CI archives above are temporary (seven-day retention), not published signed releases. Sizes refer to ZIP archives, not standalone APK bytes. No APK contents, checksum or certificate have been independently verified by this inventory.

## Release gates

1. All 5.5 browser, native, lint and unsigned packaging checks pass on the same commit.
2. Use the reviewed release-5.4.sh procedure on the intended version branch; include its extra native coverage and packaged-content audit, original signed 5.3 baseline digest check, and verify-apk.py. Ordinary CI success is not evidence that these extra release-script checks ran.
3. On isolated private copies, audit the legacy SQLite v1 and Room v2 data and rehearse migration. Preserve actual holdings, history, charges, PAPER data, configuration and existing credentials; never upload a private database or signing key.
4. Only after the unsigned acceptance prerequisites and exact APK digest are documented, use the original signing key and existing certificate SHA-256 a9e9cd47ef90edc5771ef9ec75046e1ff9033ad043f00325f286173b96837382. Preserve package and increase version code; do not use a substitute certificate.
5. Verify the signed test candidate in-place on a backed-up device with populated legacy and Room data. No uninstall, destructive downgrade, or publication before acceptance. Validate live provider behavior and physical-device layout separately.

The current connector session has not executed the local original-key release workflow, inspected the private database, or performed an Android device upgrade. Those remain blockers; no signing gate is changed by this patch.
