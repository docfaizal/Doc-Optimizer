# PocoOptHelper Minimal Standalone Android Build Script
$ErrorActionPreference = "Stop"

$SDK_DIR = "C:\Users\Admin\AppData\Local\Android\Sdk"
$BUILD_TOOLS = "$SDK_DIR\build-tools\34.0.0"
$ANDROID_JAR = "$SDK_DIR\platforms\android-34\android.jar"
$JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.21.21-hotspot"
$env:JAVA_HOME = $JAVA_HOME
$env:PATH = "$JAVA_HOME\bin;$BUILD_TOOLS;" + $env:PATH
$JAVAC = "$JAVA_HOME\bin\javac.exe"
$KEYTOOL = "$JAVA_HOME\bin\keytool.exe"
$JAR = "$JAVA_HOME\bin\jar.exe"

$AAPT2 = "$BUILD_TOOLS\aapt2.exe"
$D8 = "$BUILD_TOOLS\d8.bat"
$ZIPALIGN = "$BUILD_TOOLS\zipalign.exe"
$APKSIGNER = "$BUILD_TOOLS\apksigner.bat"

$PROJECT_DIR = $PSScriptRoot
Set-Location $PROJECT_DIR

Write-Host ">>> [1/7] Cleaning previous build artifacts..." -ForegroundColor Cyan
if (Test-Path "build") { Remove-Item -Recurse -Force "build" }
New-Item -ItemType Directory -Path "build\compiled_res" | Out-Null
New-Item -ItemType Directory -Path "build\gen" | Out-Null
New-Item -ItemType Directory -Path "build\bin" | Out-Null

Write-Host ">>> [2/7] Compiling resources with aapt2..." -ForegroundColor Cyan
& $AAPT2 compile --dir res -o build\compiled_res.zip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host ">>> [3/7] Linking resources and generating R.java..." -ForegroundColor Cyan
& $AAPT2 link -I $ANDROID_JAR build\compiled_res.zip --manifest AndroidManifest.xml --java build\gen -o build\base.apk
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host ">>> [4/7] Compiling Java sources with javac..." -ForegroundColor Cyan
$JAVA_SOURCES = (Get-ChildItem -Path "src\com\poco\opthelper\*.java" -Recurse | ForEach-Object { $_.FullName }) + @("$PROJECT_DIR\build\gen\com\poco\opthelper\R.java")
& $JAVAC -encoding UTF-8 -cp $ANDROID_JAR -d build\bin $JAVA_SOURCES
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host ">>> [5/7] Converting class files to classes.dex using D8..." -ForegroundColor Cyan
& $JAR cf build\classes.jar -C build\bin .
if ($LASTEXITCODE -ne 0) { throw "jar packaging failed" }

& cmd.exe /c "`"$D8`" --release --min-api 30 --output `"$PROJECT_DIR\build`" `"$PROJECT_DIR\build\classes.jar`""
if ($LASTEXITCODE -ne 0) { throw "D8 dexing failed" }

Write-Host ">>> [6/7] Adding classes.dex to base.apk..." -ForegroundColor Cyan
Set-Location "$PROJECT_DIR\build"
& $JAR uf base.apk classes.dex
if ($LASTEXITCODE -ne 0) { throw "jar uf failed" }
Set-Location $PROJECT_DIR

Write-Host ">>> [7/7] Zipaligning and signing APK..." -ForegroundColor Cyan
& $ZIPALIGN -p -f 4 build\base.apk build\PocoOptHelper-aligned.apk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

$KEYSTORE = "$PROJECT_DIR\debug.keystore"
if (-not (Test-Path $KEYSTORE)) {
    Write-Host "Creating debug.keystore..."
    & $KEYTOOL -genkey -v -keystore $KEYSTORE -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

& cmd.exe /c "`"$APKSIGNER`" sign --ks `"$KEYSTORE`" --ks-pass pass:android --key-pass pass:android --out PocoOptHelper.apk build\PocoOptHelper-aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

$apkSize = (Get-Item "PocoOptHelper.apk").Length / 1KB
$apkMd5  = (Get-FileHash -Algorithm MD5 "PocoOptHelper.apk").Hash.ToLower()
Write-Host ">>> SUCCESS: Built PocoOptHelper.apk ($([math]::Round($apkSize, 1)) KB, md5: $apkMd5)" -ForegroundColor Green

# Sync host-embedded APK in modules/poco-appops-standby/app/ (AGENTS.md §5.8)
$EMBED_DIR = Join-Path (Split-Path -Parent (Split-Path -Parent $PROJECT_DIR)) "modules\poco-appops-standby\app"
if (Test-Path $EMBED_DIR) {
    $EMBED_APK = Join-Path $EMBED_DIR "PocoOptHelper.apk"
    Copy-Item "PocoOptHelper.apk" $EMBED_APK -Force
    $embedMd5 = (Get-FileHash -Algorithm MD5 $EMBED_APK).Hash.ToLower()
    if ($embedMd5 -ne $apkMd5) { throw "Host-embed MD5 mismatch after copy!" }
    Write-Host ">>> SYNCED host-embed APK: $EMBED_APK (md5: $embedMd5)" -ForegroundColor Green
}
Write-Host ">>> Next (when device connected): adb install -r -> PACKAGE_REPLACED broadcast -> verify_and_build.bat -> /data/adb/modules/poco_appops_standby/app sync -> /sdcard/Download push" -ForegroundColor Yellow
