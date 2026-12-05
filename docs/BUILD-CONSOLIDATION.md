# HAL build consolidation — Stage 2

Baseline: `e85819bcd09d79727f11f5cbe51df6f65c19afa9`, following successful PR #42.

The canonical Android build is `android/` (AGP 8.7.3, Gradle 8.10.2 with pinned distribution checksum, JDK 17, SDK and Build Tools 35, Node 22). Open that directory in Android Studio. Repository-root Gradle launchers are compatibility shims, not a second project. The abandoned root AGP 9.1.1 configuration and its duplicate asset generator are removed from the active tree and recoverable from Git history. No application source, database, package, version or signing identity changed.

From the repository root:

```sh
npm --prefix android ci
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
HAL_UNSIGNED_ONLY=1 ANDROID_SDK_ROOT="$ANDROID_HOME" bash android/build.sh
```

The Gradle wrapper delegates to `android/gradlew`, and `android/scripts/build-assets.js` is the only asset generator. It transpiles for Chrome 61 and emits the SHA-256 manifest. Build outputs are under `android/app/build/outputs` and `android/build`. Direct Gradle output is unsigned; no signing credentials are needed or used by CI.

The environment template and Render blueprint now agree with the existing web backend model default (`gemini-2.5-flash`), and preserve optional AI with search off by default. This does not change the running Render service or prove live provider access; configured environment overrides must be reviewed separately.

Acceptance: root wrapper selects Gradle 8.10.2, full Android and web CI pass, generated assets hash correctly, release identity unchanged. The Windows shim requires actual Windows execution for platform verification. Historical files, branches and recovery baseline remain recoverable; no branch or data deletion was performed.
