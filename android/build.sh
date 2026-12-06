#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
# A single numeric release version is authoritative in app/build.gradle.
version=$(sed -nE "s/^[[:space:]]*versionName[[:space:]]+['\"]([0-9]+\.[0-9]+\.[0-9]+)['\"][[:space:]]*$/\1/p" app/build.gradle)
if [[ ! "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "Expected exactly one numeric versionName in app/build.gradle" >&2
  exit 1
fi
if [[ $# -eq 1 && "$1" == --version ]]; then
  printf '%s\n' "$version"
  exit 0
fi
if [[ $# -ne 0 ]]; then
  echo "Usage: bash build.sh [--version]" >&2
  exit 2
fi
: "${ANDROID_SDK_ROOT:?Set ANDROID_SDK_ROOT to SDK35 and build-tools35}"
bt="$ANDROID_SDK_ROOT/build-tools/35.0.0"
# Always run the sidecar/legacy database safety suite before packaging.
command -v python3 >/dev/null || { echo "Python 3 required for DB safety tests" >&2; exit 1; }
python3 -m unittest discover -s tests -p 'test_*.py' -v
if [ ! -f node_modules/esbuild/package.json ]; then
  echo "Installing pinned Android JS build tools (npm ci)" >&2
  npm ci --no-audit --no-fund
fi
# Release candidates require both deterministic JS and browser UI tests.
# Chromium must be installed locally (npx playwright install chromium).
npm test
npm run test:ui
if [ -x ./gradlew ]; then gradle_command=./gradlew; else gradle_command=gradle; fi
# Resolve required SDK jars separately. Maven Central may temporarily throttle
# large Robolectric downloads; retry only an HTTP 429, not a failed test,
# compilation, lint, or other dependency error. Never skip SDK verification.
sdk_log=$(mktemp)
trap 'rm -f "$sdk_log"' EXIT
for attempt in 1 2 3; do
  if "$gradle_command" --no-daemon :app:prepareRobolectricSdks 2>&1 | tee "$sdk_log"; then
    break
  else
    sdk_status=$?
    if [[ "$attempt" == 3 ]] || ! grep -Eq 'Received status code 429|HTTP (Error )?429|429 Too Many Requests' "$sdk_log"; then
      exit "$sdk_status"
    fi
    delay=$((attempt * 30))
    echo "Robolectric SDK download rate limited; retrying in ${delay}s" >&2
    sleep "$delay"
  fi
done
rm -f "$sdk_log"
trap - EXIT
"$gradle_command" --no-daemon :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
mkdir -p build
"$bt/zipalign" -f -P 16 4 app/build/outputs/apk/release/app-release-unsigned.apk "build/HAL-Atlas-v${version}-unsigned.apk"
"$bt/zipalign" -c -P 16 4 "build/HAL-Atlas-v${version}-unsigned.apk"
if [ "${HAL_UNSIGNED_ONLY:-0}" = 1 ]; then echo "Unsigned build ready: build/HAL-Atlas-v${version}-unsigned.apk"; exit 0; fi
echo "HAL Atlas ${version} signing is blocked: verify legacy schema 1 and Library Room schema 2 upgrade compatibility first. Use the reviewed release-candidate signing procedure." >&2
exit 1
# Original signing implementation retained below for re-enabling only after migration verification.
: "${HAL_SIGNING_KEY_FILE:?Path to original private keystore required}"
: "${HAL_SIGNING_PASSWORD_FILE:?Path to private password file required}"
"$bt/apksigner" sign --ks "$HAL_SIGNING_KEY_FILE" --ks-key-alias hal-personal --ks-pass "file:$HAL_SIGNING_PASSWORD_FILE" --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --out "build/HAL-Atlas-v${version}-signed.apk" "build/HAL-Atlas-v${version}-unsigned.apk"
"$bt/apksigner" verify --verbose --print-certs "build/HAL-Atlas-v${version}-signed.apk" > build/signature-verification.txt
if ! grep -Fq 'a9e9cd47ef90edc5771ef9ec75046e1ff9033ad043f00325f286173b96837382' build/signature-verification.txt; then rm -f "build/HAL-Atlas-v${version}-signed.apk"; echo "Certificate mismatch; APK withheld" >&2; exit 1; fi
echo "Preserved identity verified: build/HAL-Atlas-v${version}-signed.apk"
