#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/test-libs build/test-classes
test_json_jar="${HAL_JSON_JAR:-build/test-libs/json-20250517.jar}"
python3 - "$test_json_jar" <<'PY'
import hashlib, pathlib, sys, time, urllib.error, urllib.request, tempfile
p=pathlib.Path(sys.argv[1])
expected='3ea61b2a06e31edf1c91134fe9106b0ebb16628be169f3db75bc7a2b06b45796'
if not p.exists():
    # Reuse the same checksum-pinned dependency if Gradle has already fetched it.
    cache=pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1/org.json/json/20250517'
    data=None
    for candidate in cache.glob('*/json-20250517.jar'):
        contents=candidate.read_bytes()
        if hashlib.sha256(contents).hexdigest()==expected:
            data=contents
            break
    if data is None:
        url='https://repo.maven.apache.org/maven2/org/json/json/20250517/json-20250517.jar'
        for attempt in range(4):
            try:
                with urllib.request.urlopen(url,timeout=30) as response:
                    data=response.read(2_000_001)
                break
            except (urllib.error.URLError, TimeoutError) as exc:
                if isinstance(exc,urllib.error.HTTPError) and exc.code not in (408,429,500,502,503,504):
                    raise
                if attempt==3:
                    raise
                delay=2**(attempt+2)
                if isinstance(exc,urllib.error.HTTPError):
                    retry=exc.headers.get('Retry-After','')
                    if retry.isdigit():
                        delay=min(60,max(delay,int(retry)))
                print(f'Transient test dependency download failure: {exc}; retry in {delay}s',file=sys.stderr)
                time.sleep(delay)
    if hashlib.sha256(data).hexdigest()!=expected:
        raise SystemExit('Test-only org.json dependency checksum mismatch')
    p.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=p.parent,prefix=p.name+'.',delete=False) as tmp:
        tmp.write(data)
        temp=pathlib.Path(tmp.name)
    try:
        temp.replace(p)
    finally:
        temp.unlink(missing_ok=True)
if hashlib.sha256(p.read_bytes()).hexdigest()!=expected:
    raise SystemExit('Test-only org.json dependency checksum mismatch')
PY
sources=(app/src/main/java/in/smkt/haldesk/AiEvidence.java app/src/main/java/in/smkt/haldesk/AiPolicy.java app/src/main/java/in/smkt/haldesk/AiUsageMetrics.java app/src/main/java/in/smkt/haldesk/AiNumericClaimGuard.java app/src/main/java/in/smkt/haldesk/AiStructuredReply.java app/src/main/java/in/smkt/haldesk/AiModelProbe.java app/src/main/java/in/smkt/haldesk/AiClient.java app/src/main/java/in/smkt/haldesk/AgentDesk.java tests/AiPolicyTest.java tests/AiClientTest.java tests/AgentDeskTest.java tests/AiEvidenceTest.java app/src/main/java/in/smkt/haldesk/AiHistoryRetention.java app/src/main/java/in/smkt/haldesk/AiConversationContext.java tests/AiHistoryRetentionTest.java tests/AiConversationContextTest.java tests/AiStructuredReplyTest.java tests/AiNumericClaimGuardTest.java tests/AiUsageMetricsTest.java tests/AiModelProbeTest.java)
if command -v javac >/dev/null; then
 javac -encoding UTF-8 -source 8 -target 8 -cp "$test_json_jar" -d build/test-classes "${sources[@]}"
else
 : "${ECJ_JAR:?Set ECJ_JAR when javac is unavailable}"
 java -jar "$ECJ_JAR" -encoding UTF-8 -source 8 -target 8 -cp "$test_json_jar" -d build/test-classes "${sources[@]}"
fi
java -cp "build/test-classes:$test_json_jar" in.smkt.haldesk.AiPolicyTest
java -cp "build/test-classes:$test_json_jar" in.smkt.haldesk.AiClientTest
java -cp "build/test-classes:$test_json_jar" in.smkt.haldesk.AgentDeskTest


java -cp "build/test-classes:$test_json_jar" in.smkt.haldesk.AiEvidenceTest

java -cp "build/test-classes:$test_json_jar" in.smkt.haldesk.AiHistoryRetentionTest

java -cp "build/test-classes:$test_json_jar" in.smkt.haldesk.AiConversationContextTest

java -cp "build/test-classes:$test_json_jar" in.smkt.haldesk.AiStructuredReplyTest

java -cp "build/test-classes:$test_json_jar" in.smkt.haldesk.AiModelProbeTest

java -cp "build/test-classes:$test_json_jar" in.smkt.haldesk.AiNumericClaimGuardTest

java -cp "build/test-classes:$test_json_jar" in.smkt.haldesk.AiUsageMetricsTest
