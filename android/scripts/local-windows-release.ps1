# HAL Atlas — local Windows verification without paid GitHub runners.
# Run on your own trusted machine, after manually backing up 4.6 data.
# This NEVER installs/uninstalls an app, opens a broker session or uploads keys.
[CmdletBinding()]
param(
  [switch]$Sign,
  [switch]$SkipBrowser
)
$ErrorActionPreference='Stop'
Set-StrictMode -Version Latest
if($Sign){throw 'HAL Atlas signing is blocked until both legacy and Library Room v2 database upgrades are verified.'}
if($Sign -and $SkipBrowser){throw 'Signed candidate requires browser tests. Omit -SkipBrowser.'}
$repoRoot=Split-Path -Parent $PSScriptRoot
$sdk=$env:ANDROID_SDK_ROOT
if([string]::IsNullOrWhiteSpace($sdk)){$sdk=$env:ANDROID_HOME}
if([string]::IsNullOrWhiteSpace($sdk)){throw 'Set ANDROID_SDK_ROOT to the Android SDK installation path (platform 35, build tools 35.0.0).'}
$buildTools=Join-Path $sdk 'build-tools\35.0.0'
$zipalign=Join-Path $buildTools 'zipalign.exe'
$apksigner=Join-Path $buildTools 'apksigner.bat'
$gradle=Join-Path $repoRoot 'gradlew.bat'
$release=Join-Path $repoRoot 'app\build\outputs\apk\release\app-release-unsigned.apk'
$dist=Join-Path $repoRoot 'build'
$buildText=Get-Content -LiteralPath (Join-Path $repoRoot 'app\build.gradle') -Raw
$versions=[regex]::Matches($buildText, '(?m)^\s*versionName\s+[''"]([0-9]+\.[0-9]+\.[0-9]+)[''"]\s*
$expected='a9e9cd47ef90edc5771ef9ec75046e1ff9033ad043f00325f286173b96837382'
foreach($path in @($zipalign,$apksigner,$gradle)){
 if(!(Test-Path -LiteralPath $path)){throw "Missing required build tool: $path"}
}
foreach($name in @('node.exe','npm.cmd','npx.cmd','java.exe')){
 if(!(Get-Command $name -ErrorAction SilentlyContinue)){throw "Missing $name. Install Node 22 and JDK 17."}
}
function Run-Checked([string]$exe,[string[]]$arguments){
 Write-Host "[VERIFY] $exe $($arguments -join ' ')"
 & $exe @arguments
 if($LASTEXITCODE -ne 0){throw "Command failed ($LASTEXITCODE): $exe"}
}
Push-Location $repoRoot
try{
 $py=Get-Command python.exe -ErrorAction SilentlyContinue
 if(!$py){throw 'Python 3 required to verify release identity and SQLite compatibility.'}
 Run-Checked 'python.exe' @('tests/check_release_identity.py')
 Write-Host '[VERIFY] Immutable package and upgrade version matched.'
 Run-Checked 'npm.cmd' @('ci','--no-audit','--no-fund')
 Run-Checked 'npm.cmd' @('test')
 Run-Checked 'python.exe' @('-m','unittest','discover','-s','tests','-p','test_*.py','-v')
 Run-Checked 'npm.cmd' @('run','assets')
 if(!$SkipBrowser){
  Run-Checked 'npx.cmd' @('playwright','install','chromium')
  Run-Checked 'npm.cmd' @('run','test:ui')
 }else{
  Write-Warning 'Browser tests intentionally skipped: this output is NOT release-verified.'
 }
 Run-Checked $gradle @('--no-daemon',':app:testReleaseUnitTest',':app:lintRelease',':app:assembleRelease')
 if(!(Test-Path -LiteralPath $release)){throw "Gradle did not produce expected release APK: $release"}
 New-Item -ItemType Directory -Force -Path $dist | Out-Null
 Run-Checked $zipalign @('-f','-P','16','4',$release,$unsigned)
 Run-Checked $zipalign @('-c','-P','16','4',$unsigned)
 Write-Host "[OK] Built aligned unsigned candidate: $unsigned"
 if(!$Sign){
  Write-Host '[STOP] Unsigned only. It cannot update your existing signed HAL Desk/Atlas installation.'
  return
 }
 $key=$env:HAL_SIGNING_KEY_FILE
 $password=$env:HAL_SIGNING_PASSWORD_FILE
 if([string]::IsNullOrWhiteSpace($key) -or [string]::IsNullOrWhiteSpace($password) -or
    !(Test-Path -LiteralPath $key) -or !(Test-Path -LiteralPath $password)){
  throw 'Original keystore and password file required outside the repository. Set HAL_SIGNING_KEY_FILE and HAL_SIGNING_PASSWORD_FILE.'
 }
 if(Test-Path -LiteralPath $signed){Remove-Item -LiteralPath $signed -Force}
 try{
  Run-Checked $apksigner @('sign','--ks',$key,'--ks-key-alias','hal-personal',
    '--ks-pass',("file:"+$password),'--v1-signing-enabled','false',
    '--v2-signing-enabled','true','--v3-signing-enabled','true',
    '--out',$signed,$unsigned)
  $certOutput=(& $apksigner 'verify' '--verbose' '--print-certs' $signed 2>&1 | Out-String)
  if($LASTEXITCODE -ne 0){throw 'apksigner verification failed'}
  if($certOutput.ToLowerInvariant() -notmatch [regex]::Escape($expected)){throw 'Original signing certificate fingerprint does not match installed HAL Atlas/Desk'}
  if($certOutput -notmatch 'Verified using v2 scheme.*true' -or $certOutput -notmatch 'Verified using v3 scheme.*true'){
   throw 'Expected APK v2 and v3 signatures were not both verified'
  }
  Write-Host "[OK] Original certificate and v2/v3 signatures checked. Candidate: $signed"
  Write-Warning 'Do not install until you have backed up the real book and completed a careful phone upgrade test.'
 }catch{
  if(Test-Path -LiteralPath $signed){Remove-Item -LiteralPath $signed -Force}
  throw
 }
}finally{Pop-Location}
)
if($versions.Count -ne 1){throw 'Expected one numeric versionName in app/build.gradle'}
$version=$versions[0].Groups[1].Value
$unsigned=Join-Path $dist "HAL-Atlas-v$version-unsigned.apk"
$signed=Join-Path $dist "HAL-Atlas-v$version-signed.apk"
$expected='a9e9cd47ef90edc5771ef9ec75046e1ff9033ad043f00325f286173b96837382'
foreach($path in @($zipalign,$apksigner,$gradle)){
 if(!(Test-Path -LiteralPath $path)){throw "Missing required build tool: $path"}
}
foreach($name in @('node.exe','npm.cmd','npx.cmd','java.exe')){
 if(!(Get-Command $name -ErrorAction SilentlyContinue)){throw "Missing $name. Install Node 22 and JDK 17."}
}
function Run-Checked([string]$exe,[string[]]$arguments){
 Write-Host "[VERIFY] $exe $($arguments -join ' ')"
 & $exe @arguments
 if($LASTEXITCODE -ne 0){throw "Command failed ($LASTEXITCODE): $exe"}
}
Push-Location $repoRoot
try{
 $buildText=Get-Content -LiteralPath (Join-Path $repoRoot 'app\build.gradle') -Raw
 if(!$buildText.Contains("applicationId 'in.smkt.haldesk'") -or
    !$buildText.Contains('versionCode 59') -or
    !$buildText.Contains("versionName '5.3.0'")){
  throw 'Release identity mismatch: expected in.smkt.haldesk / versionCode 59 / 5.3.0'
 }
 Write-Host '[VERIFY] Immutable package and upgrade version matched.'
 Run-Checked 'npm.cmd' @('ci','--no-audit','--no-fund')
 Run-Checked 'npm.cmd' @('test')
 $py=Get-Command python.exe -ErrorAction SilentlyContinue
 if(!$py){throw 'Python 3 required to run the SQLite v1/v2 compatibility tests.'}
 Run-Checked 'python.exe' @('-m','unittest','discover','-s','tests','-p','test_*.py','-v')
 Run-Checked 'npm.cmd' @('run','assets')
 if(!$SkipBrowser){
  Run-Checked 'npx.cmd' @('playwright','install','chromium')
  Run-Checked 'npm.cmd' @('run','test:ui')
 }else{
  Write-Warning 'Browser tests intentionally skipped: this output is NOT release-verified.'
 }
 Run-Checked $gradle @('--no-daemon',':app:testReleaseUnitTest',':app:lintRelease',':app:assembleRelease')
 if(!(Test-Path -LiteralPath $release)){throw "Gradle did not produce expected release APK: $release"}
 New-Item -ItemType Directory -Force -Path $dist | Out-Null
 Run-Checked $zipalign @('-f','-P','16','4',$release,$unsigned)
 Run-Checked $zipalign @('-c','-P','16','4',$unsigned)
 Write-Host "[OK] Built aligned unsigned candidate: $unsigned"
 if(!$Sign){
  Write-Host '[STOP] Unsigned only. It cannot update your existing signed HAL Desk/Atlas installation.'
  return
 }
 $key=$env:HAL_SIGNING_KEY_FILE
 $password=$env:HAL_SIGNING_PASSWORD_FILE
 if([string]::IsNullOrWhiteSpace($key) -or [string]::IsNullOrWhiteSpace($password) -or
    !(Test-Path -LiteralPath $key) -or !(Test-Path -LiteralPath $password)){
  throw 'Original keystore and password file required outside the repository. Set HAL_SIGNING_KEY_FILE and HAL_SIGNING_PASSWORD_FILE.'
 }
 if(Test-Path -LiteralPath $signed){Remove-Item -LiteralPath $signed -Force}
 try{
  Run-Checked $apksigner @('sign','--ks',$key,'--ks-key-alias','hal-personal',
    '--ks-pass',("file:"+$password),'--v1-signing-enabled','false',
    '--v2-signing-enabled','true','--v3-signing-enabled','true',
    '--out',$signed,$unsigned)
  $certOutput=(& $apksigner 'verify' '--verbose' '--print-certs' $signed 2>&1 | Out-String)
  if($LASTEXITCODE -ne 0){throw 'apksigner verification failed'}
  if($certOutput.ToLowerInvariant() -notmatch [regex]::Escape($expected)){throw 'Original signing certificate fingerprint does not match installed HAL Atlas/Desk'}
  if($certOutput -notmatch 'Verified using v2 scheme.*true' -or $certOutput -notmatch 'Verified using v3 scheme.*true'){
   throw 'Expected APK v2 and v3 signatures were not both verified'
  }
  Write-Host "[OK] Original certificate and v2/v3 signatures checked. Candidate: $signed"
  Write-Warning 'Do not install until you have backed up the real book and completed a careful phone upgrade test.'
 }catch{
  if(Test-Path -LiteralPath $signed){Remove-Item -LiteralPath $signed -Force}
  throw
 }
}finally{Pop-Location}
