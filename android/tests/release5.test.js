'use strict';
const test=require('node:test'),A=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const root=path.resolve(__dirname,'..'),read=p=>fs.readFileSync(path.join(root,p),'utf8');
test('release build retains package identity, API 26 minimum and higher upgrade code',()=>{
 const b=read('app/build.gradle');
 A.match(b,/applicationId\s+['"]in\.smkt\.haldesk['"]/);
 A.match(b,/namespace\s+['"]in\.smkt\.haldesk['"]/);
 A.match(b,/minSdk\s+26\b/);
 const code=Number(b.match(/versionCode\s+(\d+)/)?.[1]);
 A.ok(code===62,'Atlas must upgrade code 61');
 A.match(b,/versionName\s+['"]5\.5\.1['"]/);
});
test('source version matches Gradle and npm lock metadata',()=>{
 const pkg=JSON.parse(read('package.json')),lock=JSON.parse(read('package-lock.json'));
 A.equal(pkg.version,'5.5.1');
 A.equal(lock.version,pkg.version);
 A.equal(lock.packages[''].version,pkg.version);
 A.match(read('app/src/main/java/in/smkt/haldesk/MainActivity.java'),
  /obj\.put\("version","5\.5\.1"\)/);
});
test('private original-certificate release signing remains mandatory',()=>{
 const build=read('build.sh');
 A.match(build,/HAL_SIGNING_KEY_FILE/);
 A.match(build,/HAL_SIGNING_PASSWORD_FILE/);
 A.match(build,/hal-personal/);
 A.match(build,/a9e9cd47ef90edc5771ef9ec75046e1ff9033ad043f00325f286173b96837382/);
 A.match(build,/apksigner["']?\s+verify --verbose --print-certs/);
 A.match(build,/HAL_UNSIGNED_ONLY/);
 A.match(build,/HAL-Atlas-v\$\{version\}-signed\.apk/);
 A.match(build,/HAL-Atlas-v\$\{version\}-unsigned\.apk/);
});
test('existing offline data, cleartext and order-routing restrictions remain explicit',()=>{
 const manifest=read('app/src/main/AndroidManifest.xml');
 A.match(manifest,/android:allowBackup="false"/);
 A.match(manifest,/android:usesCleartextTraffic="false"/);
 A.doesNotMatch(manifest,/android\.permission\.READ_SMS|android\.permission\.SEND_SMS/);
 A.match(read('README.md'),/read-only, no orders/i);
});

test('new independently audited risk modules are in the Android WebView source bundle',()=>{
 const script=read('scripts/build-assets.js');
 for(const name of ['attribution5.js','rollover5.js','path5.js','continuity5.js','reconcile5.js']){
  A.ok(script.includes("'"+name+"'"),'Unbundled source module '+name);
 }
 const pkg=JSON.parse(read('package.json'));
 for(const name of ['attribution5.test.js','rollover5.test.js']){
  A.ok(pkg.scripts.test.includes(name),'Missing calculation regression '+name);
 }
});
test('free Windows local verifier defaults to unsigned, requires full checks before original-key signing',()=>{
 const script=read('scripts/local-windows-release.ps1');
 A.match(script,/\[switch\]\$Sign/);
 A.match(script,/\$Sign\s+-and\s+\$SkipBrowser/);
 A.match(script,/npm\.cmd/);
 A.match(script,/test:ui/);
 A.match(script,/:app:testReleaseUnitTest/);
 A.match(script,/:app:lintRelease/);
 A.match(script,/:app:assembleRelease/);
 A.match(script,/zipalign\.exe/);
 A.match(script,/apksigner\.bat/);
 A.match(script,/HAL_SIGNING_KEY_FILE/);
 A.match(script,/HAL_SIGNING_PASSWORD_FILE/);
 A.match(script,/a9e9cd47ef90edc5771ef9ec75046e1ff9033ad043f00325f286173b96837382/);
 A.match(script,/Remove-Item -LiteralPath \$signed/);
 A.doesNotMatch(script,/adb\s+uninstall|pm\s+clear|gh\s+workflow\s+run/);
});

test('local release scripts run read-only legacy/Room compatibility audits',()=>{
 const bash=read('build.sh'),win=read('scripts/local-windows-release.ps1');
 A.ok(bash.includes("test_*.py"));
 A.ok(win.includes("test_*.py"));
 A.match(bash,/Python 3 required/);
 A.match(win,/Python 3 required/);
});

test('local scripts run the audit and memory-only migration rehearsal',()=>{
 const bash=read('build.sh'),win=read('scripts/local-windows-release.ps1');
 const rehearsal=read('tests/rehearse_room_v2.py');
 A.ok(bash.includes("test_*.py"));
 A.ok(win.includes("test_*.py"));
 A.match(rehearsal,/sqlite3\.connect\(":memory:"\)/);
 A.match(rehearsal,/mode=ro/);
 A.match(bash,/signing is blocked/);
 A.match(win,/signing is blocked/);
});

test('bash release source requires finance and browser tests before Gradle packaging',()=>{
 const src=read('build.sh');
 A.match(src,/npm test/);
 A.match(src,/npm run test:ui/);
 A.ok(src.indexOf('npm test') < src.indexOf(':app:testReleaseUnitTest'));
 A.ok(src.indexOf('npm run test:ui') < src.indexOf(':app:testReleaseUnitTest'));
});
test('build script resolves actual Gradle version and rejects invalid arguments', {skip:process.platform==='win32'},()=>{
 const cp=require('node:child_process');
 const version=read('app/build.gradle').match(/^\s*versionName\s+['"](\d+\.\d+\.\d+)['"]\s*$/m)[1];
 A.equal(cp.execFileSync('bash',['build.sh','--version'],{cwd:root,encoding:'utf8'}).trim(),version);
 const bad=cp.spawnSync('bash',['build.sh','--invalid'],{cwd:root,encoding:'utf8'});
 A.equal(bad.status,2);
});
test('workflow uploads the exact versioned unsigned APK and installs browser before packaging',()=>{
 const workflow=read('../.github/workflows/test.yml');
 A.ok(workflow.includes('HAL-Atlas-v'+'${{ steps.release.outputs.version }}-unsigned.apk'));
 A.ok(workflow.includes('test -s "android/build/HAL-Atlas-v'));
 A.ok(workflow.indexOf('Install Chromium for Android browser tests')>=0);
 A.ok(workflow.indexOf('Install Chromium for Android browser tests')<workflow.indexOf('Native tests, lint and unsigned APK'));
 A.match(workflow,/HAL_UNSIGNED_ONLY=1/);
});

test('CI APK audit is explicitly unsigned and preserves the original baseline gate',()=>{
 const verifier=read('scripts/verify-apk.py'),workflow=read('../.github/workflows/test.yml');
 A.match(verifier,/--ci-unsigned requires --unsigned and forbids --previous/);
 A.match(verifier,/--previous is required for original-identity release verification/);
 A.match(verifier,/baselineCertificateVerified/);
 A.match(workflow,/scripts\/verify-apk\.py "\$apk" --unsigned --ci-unsigned/);
 A.match(workflow,/scripts\/audit-release-contents\.py "\$apk"/);
 A.ok(workflow.indexOf('Audit packaged unsigned APK')<workflow.indexOf('Upload unsigned candidate and test reports'));
 const local=read('scripts/release-5.4.sh');
 A.match(local,/--previous "\$HAL_BASELINE_APK"/);
 A.match(local,/HAL_ACCEPTED_UNSIGNED_SHA256/);
 A.doesNotMatch(local,/--ci-unsigned/);
});

test('CI verifies both Android build variants before publishing unsigned artifacts',()=>{
 const workflow=read('../.github/workflows/test.yml'),bash=read('build.sh');
 A.match(bash,/:app:testReleaseUnitTest :app:lintRelease :app:assembleRelease/);
 A.match(workflow,/:app:testDebugUnitTest :app:lintDebug/);
 A.ok(workflow.indexOf('Debug native regression and lint')<workflow.indexOf('Upload unsigned candidate and test reports'));
 A.match(workflow,/reports\/tests\/testDebugUnitTest\//);
 A.match(workflow,/reports\/lint-results-debug\.html/);
});

test('only the canonical Android build and transpiling asset generator remain',()=>{
 for(const p of ['../settings.gradle','../build.gradle','../app/build.gradle','../gradle.properties','../gradle/wrapper/gradle-wrapper.jar','../gradle/wrapper/gradle-wrapper.properties']){
  A.equal(fs.existsSync(path.resolve(root,p)),false,'Unexpected parallel build file '+p);
 }
 A.match(read('../gradlew'),/exec sh \.\/gradlew "\$@"/);
 A.match(read('../gradlew.bat'),/call gradlew\.bat %\*/);
 A.match(read('gradle/wrapper/gradle-wrapper.properties'),/distributionSha256Sum=/);
 A.match(read('scripts/build-assets.js'),/esbuild\.transformSync\(source,\{target:'chrome61'/);
 A.match(read('app/build.gradle'),/scripts\/build-assets\.js/);
});
test('deployment template aligns with web model default and preserves opt-in search',()=>{
 const env=read('../.env.example'),render=read('../render.yaml'),backend=read('../backend/app.ts');
 const model=backend.match(/env\.GEMINI_MODEL \|\| "([^"]+)"/)[1];
 A.ok(env.includes('GEMINI_MODEL='+model+'\n'));
 A.ok(render.includes('value: '+model+'\n'));
 A.match(env,/^GEMINI_API_KEY=$/m);
 A.match(env,/^HAL_VIEWER_KEY=$/m);
 A.match(env,/^HAL_AI_SEARCH=0$/m);
});

test('native portable export uses the same UTF-8 byte limit as restore',()=>{
 const main=read('app/src/main/java/in/smkt/haldesk/MainActivity.java');
 A.match(main,/data\.getBytes\(StandardCharsets\.UTF_8\)\.length>2000000/);
 A.match(main,/bytes\.size\(\)\+n>2000000/);
});
