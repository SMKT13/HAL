"""Verify source release identity. Artifact certificate verification is done after signing."""
from pathlib import Path
import re
root=Path(__file__).resolve().parents[1]
build=(root/'app/build.gradle').read_text();main=(root/'app/src/main/java/in/smkt/haldesk/MainActivity.java').read_text()
assert re.search(r"applicationId ['\"]in.smkt.haldesk['\"]",build)
assert re.search(r'versionCode\s+62\b',build)
assert re.search(r"versionName ['\"]5\.5\.1['\"]",build)
assert 'https://appassets.androidplatform.net/' in main
assert 'obj.put("version","5.5.1")' in main
assert 'android:label="${halAppLabel}"' in (root/'app/src/main/AndroidManifest.xml').read_text()
assert "manifestPlaceholders = [halAppLabel: halParallelInstall ? 'HAL Atlas Parallel' : 'HAL Atlas']" in build
assert "if (halParallelInstall) applicationId 'in.smkt.haldesk.parallel'" in build
assert "getOrElse(false)" in build
assert 'HAL_SIGNING_KEY_FILE' in (root/'build.sh').read_text()
print('Source identity verified: in.smkt.haldesk 5.5.1 / 62; legacy origin retained')
