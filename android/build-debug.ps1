# PowerShell 7, JDK 17 and Android SDK 35. Builds without a Gradle plugin download.
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
Push-Location $PSScriptRoot
try {
    $sdk=$env:ANDROID_HOME ?? $env:ANDROID_SDK_ROOT ?? "$env:LOCALAPPDATA/Android/Sdk"
    $bt="$sdk/build-tools/35.0.0"
    $platform="$sdk/platforms/android-35/android.jar"
    $output="app/build/outputs/apk/debug"
    $work="build/standalone"
    New-Item -Type Directory -Force $output,"$work/classes","$work/dex" | Out-Null
    node src/build.cjs
    $manifest=Get-Content app/src/main/AndroidManifest.xml -Raw
    $manifest.Replace('<manifest ','<manifest package="com.jiawa.lyw.mobile" ').Replace('<application ','<application android:debuggable="true" ') |
        Set-Content "$work/AndroidManifest.xml" -Encoding utf8NoBOM
    & "$bt/aapt2.exe" compile --dir app/src/main/res -o "$work/main.zip"
    & "$bt/aapt2.exe" compile --dir app/src/debug/res -o "$work/debug.zip"
    & "$bt/aapt2.exe" link -o "$work/unsigned.apk" -I $platform --manifest "$work/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 35 --version-code 1 --version-name 1.0 -A app/build/mobile "$work/main.zip" -R "$work/debug.zip"
    javac -encoding UTF-8 --release 8 -classpath $platform -d "$work/classes" app/src/main/java/com/jiawa/lyw/mobile/MainActivity.java
    jar cf "$work/classes.jar" -C "$work/classes" .
    & "$bt/d8.bat" --lib $platform --min-api 26 --output "$work/dex" "$work/classes.jar"
    $apk=[IO.Compression.ZipFile]::Open("$PWD/$work/unsigned.apk",'Update')
    try { [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($apk,"$PWD/$work/dex/classes.dex","classes.dex")|Out-Null }
    finally { $apk.Dispose() }
    & "$bt/zipalign.exe" -f 4 "$work/unsigned.apk" "$work/aligned.apk"
    $key="$PSScriptRoot/build/debug.keystore"
    if(!(Test-Path $key)){
        keytool -genkeypair -keystore $key -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=Android Debug,O=Android,C=US' -storepass android -keypass android
    }
    & "$bt/apksigner.bat" sign --ks $key --ks-pass pass:android --out "$output/lyw-debug.apk" "$work/aligned.apk"
    & "$bt/apksigner.bat" verify --verbose "$output/lyw-debug.apk"
    & "$bt/zipalign.exe" -c 4 "$output/lyw-debug.apk"
    Get-Item "$output/lyw-debug.apk" | Select-Object FullName,Length
} finally { Pop-Location }

