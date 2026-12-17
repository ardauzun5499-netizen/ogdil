# Lenovo'daki Windows'ta calisir. Bluetooth kartinin numarasini ve Broadcom uretici
# dosyasini (BCM43142*.hex) USB'ye kopyalar. Bilgisayarda hicbir seyi degistirmez.
$hedef = Join-Path $PSScriptRoot '..\dosyalar\bluetooth'
New-Item -ItemType Directory -Force $hedef | Out-Null
$hedef = (Resolve-Path $hedef).Path

# Yalnizca uretici ve urun numarasi yazilir, aygitin seri numarasi yazilmaz.
$satir = @(Get-CimInstance Win32_PnPEntity | Where-Object {
    $_.DeviceID -match '^USB\\VID_' -and ($_.PNPClass -eq 'Bluetooth' -or $_.Name -match 'Bluetooth|BCM|Broadcom' -or $_.DeviceID -match 'VID_(0A5C|105B)') } |
  ForEach-Object { '{0} | {1} | durum={2}' -f $_.Name, ([regex]::Match($_.DeviceID, 'VID_[0-9A-F]{4}&PID_[0-9A-F]{4}').Value), $_.ConfigManagerErrorCode })
if (-not $satir) { $satir = @('Bluetooth aygiti bulunamadi') }

$kok = "$env:windir\System32\drivers", "$env:windir\System32\DriverStore\FileRepository"
$dosya = @(Get-ChildItem $kok[0] -Filter 'BCM43142*.hex' -File -ErrorAction SilentlyContinue)
$dosya += @(Get-ChildItem $kok[1] -Filter 'BCM43142*.hex' -File -Recurse -ErrorAction SilentlyContinue)
$inf = @(Get-ChildItem "$($kok[1])\bcbt*" -Filter 'bcbt*.inf' -File -Recurse -ErrorAction SilentlyContinue)
$kopya = @($dosya + $inf | Sort-Object Name -Unique)
$kopya | ForEach-Object { Copy-Item $_.FullName $hedef -Force }

$satir + ($kopya | ForEach-Object { "dosya: $($_.Name)" }) | Set-Content (Join-Path $hedef 'kart.txt') -Encoding UTF8
Write-Host ''
$satir | ForEach-Object { Write-Host $_ }
Write-Host "Kopyalanan dosya: $($kopya.Count)"
Write-Host 'Bitti. USB yi guvenle kaldirip MSI bilgisayara tak.'
