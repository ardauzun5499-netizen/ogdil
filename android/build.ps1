# Builds Ogdil.apk without Gradle or Android Studio: aapt2 -> javac -> d8 -> zipalign -> apksigner.
# Usage:  .\build.ps1                 (version 1 / 1.0)
#         .\build.ps1 -VersionCode 2 -VersionName 1.1   (raise VersionCode for every update you install over an old one)
# Keep the signing folder: an update installs over the old app only if it is signed with the same key.
param([int]$VersionCode = 1, [string]$VersionName = '1.0')
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot

$jdk = Get-ChildItem 'C:\Program Files\Microsoft' -Directory -Filter 'jdk-17*' | Sort-Object Name -Descending | Select-Object -First 1
if (-not $jdk) { throw 'JDK 17 not found under C:\Program Files\Microsoft' }
$env:JAVA_HOME = $jdk.FullName
$env:Path = "$($jdk.FullName)\bin;$env:Path"
$sdk = "$env:USERPROFILE\Android\Sdk"
$bt  = "$sdk\build-tools\35.0.0"
$jar = "$sdk\platforms\android-35\android.jar"

function Invoke-Step([string]$Name, [scriptblock]$Cmd) {
    Write-Host "== $Name"
    $ErrorActionPreference = 'Continue'
    & $Cmd
    if ($LASTEXITCODE) { throw "$Name failed (exit $LASTEXITCODE)" }
}

$b = Join-Path $root 'build'
if (Test-Path $b) { Remove-Item -Recurse -Force $b }
foreach ($d in 'assets', 'gen', 'classes', 'dex') { New-Item -ItemType Directory -Force (Join-Path $b $d) | Out-Null }

# 1. Web app + Android bridge into assets
# The page comes from ..\uygulama (one source for web and phone). ses\ and dinle\ are left out: the phone has its own voice and Vosk.
Get-ChildItem "$root\..\uygulama" | Where-Object { $_.Name -notin 'ses', 'dinle' } | Copy-Item -Destination "$b\assets\" -Recurse
Copy-Item "$root\bridge\android-bridge.js", "$root\bridge\compat.js" "$b\assets\"
# ÖGDİL Klavye's offline dictionary
Copy-Item "$root\keyboard\sozluk.tsv" "$b\assets\"
# Offline speech recognition (Vosk, Apache-2.0) and its small Turkish model, from vendor\.
# The uuid file tells the app to copy the model out again when it changes.
$vendor = Join-Path $root 'vendor'
$voskJar = "$vendor\vosk-android-0.3.75\classes.jar"
$jnaJar  = "$vendor\jna-5.18.1\classes.jar"
# Ögdil Sesi: sherpa-onnx (Apache-2.0) runs the Turkish Piper voice (DFKI, CC BY-NC-SA 4.0) offline.
$sherpaJar = "$vendor\sherpa\aar-1.13.8\classes.jar"
$kotlinJar = "$vendor\sherpa\indirilen\kotlin-stdlib-2.1.0.jar"
foreach ($f in $voskJar, $jnaJar, "$vendor\vosk-model-tr\final.mdl", $sherpaJar, $kotlinJar, "$vendor\sherpa\piper-tr\model.onnx") { if (-not (Test-Path $f)) { throw "Missing $f (see vendor\README.txt)" } }
Copy-Item "$vendor\vosk-model-tr" "$b\assets\vosk-tr" -Recurse
Copy-Item "$vendor\sherpa\piper-tr" "$b\assets\piper-tr" -Recurse
[IO.File]::WriteAllText("$b\assets\vosk-tr\uuid", 'vosk-model-small-tr-0.3', (New-Object System.Text.UTF8Encoding $false))
# Old-WebView fallbacks (Chrome 87+): see tools\Compat.java
Invoke-Step 'compat' { & java "$root\tools\Compat.java" "$b\assets\index.html" }
$utf8 = New-Object System.Text.UTF8Encoding $false
$html = [IO.File]::ReadAllText("$b\assets\index.html", $utf8)
$rx = [regex]'(?i)<head[^>]*>'
if (-not $rx.IsMatch($html)) { throw 'No <head> in uygulama\index.html' }
$html = $rx.Replace($html, '$0' + "`n<script src=""compat.js""></script>`n<script src=""android-bridge.js""></script>", 1)
# Offline: no requests to Google Fonts. Use bundled fonts (uygulama\fonts\fonts.css) if present, else the system font.
$fontLinks = [regex]'(?im)^[ \t]*<link[^>]+fonts\.(googleapis|gstatic)\.com[^>]*>[ \t]*\r?\n?'
$localFonts = if ((Test-Path "$b\assets\fonts\fonts.css") -and -not $html.Contains('fonts/fonts.css')) { "<link href=""fonts/fonts.css"" rel=""stylesheet"">`n" } else { '' }
$html = $fontLinks.Replace($html, '', [int]::MaxValue)
$html = $rx.Replace($html, '$0' + "`n" + $localFonts, 1)
if ($html -match 'https://fonts\.(googleapis|gstatic)\.com') { throw 'Google Fonts link still in index.html' }
[IO.File]::WriteAllText("$b\assets\index.html", $html, $utf8)

# aapt2 on Windows stores files in asset subfolders as "assets/fonts\x.woff2", which Android
# cannot open. So link only the top-level assets and add the subfolders afterwards with "/".
$extra = Join-Path $b 'extra'
New-Item -ItemType Directory -Force "$extra\assets" | Out-Null
Get-ChildItem "$b\assets" -Directory | ForEach-Object { Move-Item $_.FullName "$extra\assets\" }
$extraFiles = Get-ChildItem "$extra\assets" -Recurse -File | ForEach-Object { $_.FullName.Substring($extra.Length + 1).Replace('\', '/') }

# 2. Resources and manifest
Invoke-Step 'aapt2 compile' { & "$bt\aapt2.exe" compile --dir "$root\res" -o "$b\res.zip" }
Invoke-Step 'aapt2 link' {
    & "$bt\aapt2.exe" link -I $jar --manifest "$root\AndroidManifest.xml" -A "$b\assets" --java "$b\gen" `
        --min-sdk-version 24 --target-sdk-version 34 --version-code $VersionCode --version-name $VersionName `
        -o "$b\app.unsigned.apk" "$b\res.zip"
}

# 3. Java -> dex
$srcs = Get-ChildItem "$root\src", "$b\gen" -Recurse -Filter *.java | ForEach-Object FullName
Invoke-Step 'javac' { & javac -encoding UTF-8 --release 8 -Xlint:-options -classpath "$jar;$voskJar;$jnaJar;$sherpaJar;$kotlinJar" -d "$b\classes" @srcs }
$classes = Get-ChildItem "$b\classes" -Recurse -Filter *.class | ForEach-Object FullName
Invoke-Step 'd8' { & "$bt\d8.bat" --release --min-api 24 --lib $jar --output "$b\dex" @classes $voskJar $jnaJar $sherpaJar $kotlinJar }
$dexes = @(Get-ChildItem "$b\dex" -Filter 'classes*.dex' | ForEach-Object Name)
Push-Location "$b\dex"
try { Invoke-Step 'add classes.dex' { & "$bt\aapt.exe" add "$b\app.unsigned.apk" @dexes | Out-Null } } finally { Pop-Location }
# Native libraries for Vosk and JNA (phones with 64-bit and 32-bit ARM processors)
$native = Join-Path $b 'native'
$libs = @()
foreach ($abi in 'arm64-v8a', 'armeabi-v7a') {
    New-Item -ItemType Directory -Force "$native\lib\$abi" | Out-Null
    Copy-Item "$vendor\vosk-android-0.3.75\jni\$abi\libvosk.so", "$vendor\jna-5.18.1\jni\$abi\libjnidispatch.so" "$native\lib\$abi\"
    $libs += "lib/$abi/libvosk.so", "lib/$abi/libjnidispatch.so"
    # sherpa-onnx's JNI library needs only onnxruntime (not the c/cxx API libraries).
    Copy-Item "$vendor\sherpa\aar-1.13.8\jni\$abi\libsherpa-onnx-jni.so", "$vendor\sherpa\aar-1.13.8\jni\$abi\libonnxruntime.so" "$native\lib\$abi\"
    $libs += "lib/$abi/libsherpa-onnx-jni.so", "lib/$abi/libonnxruntime.so"
}
Push-Location $native
try { Invoke-Step 'add native libs' { & "$bt\aapt.exe" add "$b\app.unsigned.apk" @libs | Out-Null } } finally { Pop-Location }
Push-Location $extra
try { Invoke-Step 'add asset folders' { & "$bt\aapt.exe" add "$b\app.unsigned.apk" @extraFiles | Out-Null } } finally { Pop-Location }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead("$b\app.unsigned.apk")
try { $bad = @($zip.Entries | Where-Object { $_.FullName.Contains('\') }) } finally { $zip.Dispose() }
if ($bad.Count) { throw "Backslash in APK paths: $($bad[0].FullName)" }

# 4. Align and sign
Invoke-Step 'zipalign' { & "$bt\zipalign.exe" -p -f 4 "$b\app.unsigned.apk" "$b\app.aligned.apk" }
$sign = Join-Path $root 'signing'
$ks = Join-Path $sign 'ogdil.keystore'
$pw = Join-Path $sign 'keystore-password.txt'
if (-not (Test-Path $ks)) {
    New-Item -ItemType Directory -Force $sign | Out-Null
    $chars = [char[]]'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789'
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create(); $bytes = New-Object byte[] 24; $rng.GetBytes($bytes)
    $pass = -join ($bytes | ForEach-Object { $chars[$_ % $chars.Length] })
    [IO.File]::WriteAllText($pw, $pass, (New-Object System.Text.ASCIIEncoding))
    Invoke-Step 'keytool' {
        & keytool -genkeypair -keystore $ks -storetype PKCS12 -alias ogdil -keyalg RSA -keysize 2048 -validity 10000 `
            -storepass $pass -keypass $pass -dname 'CN=Ogdil, O=Ogdil, C=TR' 2>$null
    }
}
$out = Join-Path $root 'Ogdil.apk'
Invoke-Step 'apksigner sign' {
    & "$bt\apksigner.bat" sign --ks $ks --ks-key-alias ogdil --ks-pass "file:$pw" --out $out "$b\app.aligned.apk"
}
Invoke-Step 'apksigner verify' { & "$bt\apksigner.bat" verify $out }
Write-Host ("== Done: {0} ({1:N1} MB)" -f $out, ((Get-Item $out).Length / 1MB))
