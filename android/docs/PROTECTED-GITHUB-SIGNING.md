# Protected GitHub Actions signing — proposed opt-in

The legacy Android package remains `in.smkt.haldesk`. This workflow is specific to 5.5.1 (version code 62) and is not a signed release certificate or a replacement for the private local signing procedure. Ordinary CI stays unsigned. No automatic publication or order execution is introduced.

## Owner setup (before any signing)

1. Review the workflow source and merge through the normal reviewed PR process.
2. In Settings → Environments, create `hal-release-signing`. Restrict deployments to the exact protected main branch; enable required reviewers, prevent self-review where available, and disable administrator bypass where available. If the required protections cannot be configured, keep signing local.
3. Add these four **environment secrets**, not repository-wide secrets, in that environment:
   - `HAL_KEYSTORE_BASE64`: Base64 of the original HAL release JKS.
   - `HAL_KEYSTORE_PASSWORD`: its store password.
   - `HAL_KEY_ALIAS`: `hal-personal`.
   - `HAL_KEY_PASSWORD`: the original private-key password (may match the store password; verify rather than guess).
4. Restrict changes to workflows and main to trusted reviewed changes. Never commit secret values, upload the JKS as an artifact, paste passwords into chat/issues, or put the original key into unprotected CI. A self-hosted signing runner or private local signing remains preferable if cloud secret storage is not acceptable.

## Execute only after acceptance

- Complete and review populated legacy schema 1 and Room schema 2 migration rehearsals, and record approval of the exact unsigned candidate. Preserve the previous signed APK and a verified backup outside the phone.
- On main, locate a completed successful run of `.github/workflows/test.yml` for the exact current main commit. Independently verify the downloaded unsigned APK against the CI report and record the SHA-256. Do not use a PR run, stale commit or unreviewed APK.
- In Actions, choose **HAL Atlas protected release signing**, select main, supply the CI run ID and reviewed APK SHA-256, and check the migration acceptance input only if true. Obtain the environment approval.
- The workflow checks the run and source commit, both successful regression jobs, candidate identity and digest, zip alignment, original signer fingerprint, and v2/v3 signatures. It downloads the existing reviewed APK rather than rebuilding it with a secret present. Secrets are available only to the signing step; the temporary JKS is removed. The workflow has no checkout or build of repository source in the signing job.
- Download the signed candidate and its verification report. Verify signature and digest locally against the original installed release and complete a backed-up, populated in-place device upgrade, UI/accessibility and authenticated provider testing before release certification. Never uninstall the old app to bypass signature errors.

Expected original certificate SHA-256: `a9e9cd47ef90edc5771ef9ec75046e1ff9033ad043f00325f286173b96837382`.

The checkbox is an operator attestation, not automated evidence of migration success. GitHub runner signing cannot certify a populated physical-device upgrade. Artifact retention is seven days; on a public repository, signed artifacts and reports may be downloadable by other signed-in users. Do not enable hosted signing if that distribution is unacceptable. No secrets or environment protections are provisioned by this source change.
