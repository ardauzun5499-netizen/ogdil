# USB'ye kopyalanacak Lenovo paketlerini hazırlar: kurulum dosyaları + en son uygulama.
# Yalnızca lenovo\hazir klasörüne yazar. Bu bilgisayara bir şey kurmaz.
# Elle:  powershell -ExecutionPolicy Bypass -File lenovo\paket-hazirla.ps1
$ErrorActionPreference = 'Stop'
$uygulama = Join-Path (Split-Path $PSScriptRoot) 'uygulama'
$hazir = Join-Path $PSScriptRoot 'hazir'

foreach ($g in 'index.html', 'ses\liste.json', 'dinle\liste.json', 'dinle\model.tar.gz') {
  if (-not (Test-Path (Join-Path $uygulama $g))) { throw "Eksik dosya: uygulama\$g" }
}
# Linux betikleri Windows satır sonuyla çalışmaz
foreach ($b in Get-ChildItem "$PSScriptRoot\linux" -Recurse -File | Where-Object { $_.Extension -in '.sh', '.py', '.script' }) {
  if ([IO.File]::ReadAllBytes($b.FullName) -contains 13) { throw "Satır sonları bozulmuş (CRLF): $($b.Name). Düzenleyicide LF seçip yeniden kaydet." }
}

function Copy-Klasor($kaynak, $hedef) {
  foreach ($d in Get-ChildItem $kaynak -Recurse -File -Force) {
    $y = $hedef + $d.FullName.Substring($kaynak.Length)
    [void](New-Item -ItemType Directory -Force (Split-Path $y))
    Copy-Item -LiteralPath $d.FullName -Destination $y
    if ((Get-FileHash -LiteralPath $d.FullName).Hash -ne (Get-FileHash -LiteralPath $y).Hash) { throw "Kopya bozuk: $y" }
  }
}

foreach ($p in @(@('windows', 'Ogdil-B50'), @('linux', 'Ogdil-B50-Linux'))) {
  $h = Join-Path $hazir $p[1]
  if (Test-Path $h) { Remove-Item $h -Recurse -Force }
  Copy-Klasor (Join-Path $PSScriptRoot $p[0]) $h
  Copy-Klasor $uygulama "$h\dosyalar\uygulama"
  $n = @(Get-ChildItem $h -Recurse -File -Force)
  Write-Host ("TAMAM  {0}: {1} dosya, {2:N0} MB" -f $p[1], $n.Count, (($n | Measure-Object Length -Sum).Sum / 1MB))
}
# Başka telefonlara internetsiz kurulum (karekodla). APK yalnızca bu bilgisayarda ve USB'de durur, GitHub'da yoktur.
$kok = Split-Path $PSScriptRoot
$h = Join-Path $hazir 'Ogdil-Telefona-Kur'
if (Test-Path $h) { Remove-Item $h -Recurse -Force }
$apk = Get-ChildItem $kok -Filter 'Ogdil-*.apk' | Where-Object { $_.BaseName -match '^Ogdil-\d+(\.\d+)+$' } |
  Sort-Object { [version]($_.BaseName -replace '^Ogdil-') } | Select-Object -Last 1
if ($apk) {
  foreach ($d in 'TELEFONA-KUR.cmd', $apk.Name, 'araclar\telefona-kur.ps1', 'araclar\ogdil.ico', 'uygulama\logo.webp') {
    [void](New-Item -ItemType Directory -Force (Split-Path "$h\$d"))
    Copy-Item -LiteralPath "$kok\$d" -Destination "$h\$d"
    if ((Get-FileHash -LiteralPath "$kok\$d").Hash -ne (Get-FileHash -LiteralPath "$h\$d").Hash) { throw "Kopya bozuk: $d" }
  }
  Copy-Item "$PSScriptRoot\telefona-kur\OKU-BENI.txt" $h
  Write-Host "TAMAM  Ogdil-Telefona-Kur: $($apk.Name)"
} else { Write-Host 'ATLANDI  Ogdil-Telefona-Kur: proje klasöründe Ogdil-1.53.apk gibi bir dosya yok.' }

Write-Host "`nPaketler hazır: $hazir"
Write-Host 'Windows için Ogdil-B50, Linux için Ogdil-B50-Linux klasörünü USB''ye kopyala. Kurulum adımları içindeki OKU-BENI.txt dosyasında.'
