# Ögdil Sesi (bilgisayar): telefondaki Piper DFKI Türkçe sesini bilgisayardaki Ögdil'e hazırlar.
# Dosyalar yayımlanmaz: masaüstüne kurulu Ögdil uygulaması onları bu klasörden okur (desktop.fs).
# Varsayılan hedef: Belgeler\Ogdil-Ses. Tarayıcı denemesi için aynı klasör bir yerel sunucunun ses\ yoluna da konabilir.
param([string]$Hedef = "$env:USERPROFILE\Documents\Ogdil-Ses", [int]$Parca = 8000000)
$ErrorActionPreference = 'Stop'
$kok   = Split-Path $MyInvocation.MyCommand.Path
$ven   = Join-Path (Split-Path $kok) 'vendor\sherpa'
$paket = Join-Path $ven 'wasm-1.13.8\sherpa-onnx-wasm-simd-1.13.8-vits-piper-de_DE-thorsten_emotional-medium'
$u8 = New-Object Text.UTF8Encoding $false
if (Test-Path $Hedef) { Get-ChildItem $Hedef -File | Remove-Item -Force }   # yalnızca önceki paketin dosyaları
New-Item -ItemType Directory -Force $Hedef | Out-Null

function Get-Meta([string]$js) {
    $i = $js.IndexOf('loadPackage({files:[')
    $j = $js.IndexOf('})', $js.IndexOf('remote_package_size:', $i))
    $m = $js.Substring($i + 12, $j - $i - 12 + 1)
    $f = [regex]::Matches($m, 'filename:"([^"]+)",start:(\d+),end:(\d+)') | ForEach-Object {
        [pscustomobject]@{ n = $_.Groups[1].Value; s = [int64]$_.Groups[2].Value; e = [int64]$_.Groups[3].Value } }
    return @{ i = $i + 12; len = $m.Length; files = $f }
}
# Baytları $Parca büyüklüğünde parçalara yazar, parça adlarını döndürür.
function Write-Parts([byte[]]$all, [string]$ad) {
    $parts = @()
    for ($o = 0; $o -lt $all.Length; $o += $Parca) {
        $n = [Math]::Min($Parca, $all.Length - $o); $b = New-Object byte[] $n
        [Array]::Copy($all, $o, $b, 0, $n)
        $p = $ad + '.' + ($parts.Count + 1); [IO.File]::WriteAllBytes((Join-Path $Hedef $p), $b); $parts += $p
    }
    return ,$parts
}
# Dosyaları tek veri paketine dizer ve glue'daki dosya listesini ona göre değiştirir.
function Write-Pack([string]$glueIn, [string]$glueOut, [string]$dataName, $items) {
    $js = [IO.File]::ReadAllText($glueIn, $u8)
    $old = Get-Meta $js
    $ms = New-Object IO.MemoryStream; $list = @()
    foreach ($it in $items) { $s = $ms.Position; $ms.Write($it.b, 0, $it.b.Length); $list += ('{filename:"' + $it.n + '",start:' + $s + ',end:' + $ms.Position + '}') }
    $all = $ms.ToArray()
    $js = $js.Substring(0, $old.i) + '{files:[' + ($list -join ',') + '],remote_package_size:' + $all.Length + '}' + $js.Substring($old.i + $old.len)
    [IO.File]::WriteAllText((Join-Path $Hedef $glueOut), $js, $u8)
    return ,(Write-Parts $all $dataName)
}
function J($a) { '["' + ($a -join '","') + '"]' }

# 1) espeak-ng (piper-phonemize): yalnızca Türkçe sözlük + ortak dosyalar
$phJs = Join-Path $paket 'piper-phonemize\piper-phonemize-wasm-main.js'
$phData = [IO.File]::ReadAllBytes((Join-Path $paket 'piper-phonemize\piper-phonemize-wasm-main.data'))
$phItems = foreach ($f in (Get-Meta ([IO.File]::ReadAllText($phJs, $u8))).files) {
    if ($f.n -match '_dict$' -and $f.n -notmatch '/tr_dict$') { continue }
    $b = New-Object byte[] ($f.e - $f.s); [Array]::Copy($phData, $f.s, $b, 0, $b.Length); [pscustomobject]@{ n = $f.n; b = $b }
}
$phVeri = Write-Pack $phJs 'ph-glue.js' 'ph.data' $phItems
$phWasm = Write-Parts ([IO.File]::ReadAllBytes((Join-Path $paket 'piper-phonemize\piper-phonemize-wasm-main.wasm'))) 'ph.wasm'
Copy-Item (Join-Path $paket 'piper-phonemize\piper-phonemize.js') (Join-Path $Hedef 'ph-api.js')

# 2) Ses modeli: telefondakiyle aynı DFKI Türkçe (fp32 + sherpa metadata; fp16 tarayıcıda da açılmıyor)
$ttItems = @(
    [pscustomobject]@{ n = '/model.onnx'; b = [IO.File]::ReadAllBytes((Join-Path $ven 'piper-tr\model.onnx')) },
    [pscustomobject]@{ n = '/tokens.txt'; b = [IO.File]::ReadAllBytes((Join-Path $ven 'piper-tr\tokens.txt')) })
$ttVeri = Write-Pack (Join-Path $paket 'sherpa-onnx-wasm-main-tts.js') 'tts-glue.js' 'model.data' $ttItems
$ttWasm = Write-Parts ([IO.File]::ReadAllBytes((Join-Path $paket 'sherpa-onnx-wasm-main-tts.wasm'))) 'tts.wasm'

# 3) sherpa-onnx-tts.js: telefondaki ayarlar (noiseScale .5, noiseScaleW .333), sessiz log
$api = [IO.File]::ReadAllText((Join-Path $paket 'sherpa-onnx-tts.js'), $u8).Replace("`r`n", "`n")
$api = $api.Replace("    noiseScale: 0.667,`n    noiseScaleW: 0.8,", "    noiseScale: 0.5,`n    noiseScaleW: 0.333,").Replace("    debug: 1,", "    debug: 0,")
if ($api -notmatch 'noiseScaleW: 0\.333') { throw 'sherpa-onnx-tts.js yamasi tutmadi' }
[IO.File]::WriteAllText((Join-Path $Hedef 'tts-api.js'), $api, $u8)

# 4) Liste ve bilgi
$liste = '{"surum":"dfki-1.13.8-fp32","ph":{"glue":"ph-glue.js","api":"ph-api.js","wasm":' + (J $phWasm) + ',"veri":' + (J $phVeri) + '},' +
         '"tts":{"glue":"tts-glue.js","api":"tts-api.js","wasm":' + (J $ttWasm) + ',"veri":' + (J $ttVeri) + '}}'
[IO.File]::WriteAllText((Join-Path $Hedef 'liste.json'), $liste, $u8)
Copy-Item (Join-Path $kok 'OKU-BENI.txt') $Hedef
Get-ChildItem $Hedef | Select-Object Name, Length | Format-Table -AutoSize | Out-String
"Toplam: {0:N1} MB -> {1}" -f ((Get-ChildItem $Hedef | Measure-Object Length -Sum).Sum / 1MB), $Hedef
