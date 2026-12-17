# Linux kurmadan önce: kullanıcı dosyalarını ve Ögdil öğrenci kayıtlarını USB'ye kopyalar.
# Bilgisayardaki hiçbir dosyayı değiştirmez ya da silmez.
param(
  [string]$Hedef = (Join-Path ([IO.Path]::GetPathRoot($PSScriptRoot)) 'Lenovo-Yedek'),
  [string]$Kullanicilar = 'C:\Users',
  [string]$OgdilProfil = 'C:\Ogdil\profil'
)
$ErrorActionPreference = 'Stop'
$klasorler = 'Desktop', 'Documents', 'Downloads', 'Pictures', 'Videos', 'Music', 'Favorites', 'OneDrive*'
$atla = 'Default', 'Default User', 'All Users', 'Ogdil', 'defaultuser0'
$cevrimdisi = [IO.FileAttributes]::Offline

function Get-Dosyalar($k) {
  # Bağlantı klasörlerine girmez; açılamayan klasörleri sayar.
  $yigin = New-Object Collections.Stack; $yigin.Push($k)
  while ($yigin.Count) {
    $d = $yigin.Pop()
    try { $ic = @(Get-ChildItem -LiteralPath $d -Force -ErrorAction Stop) } catch { $script:acilamayan += $d; continue }
    foreach ($x in $ic) {
      if ($x.PSIsContainer) {
        # OneDrive klasörleri de bağlantı gibi görünür; yalnızca gerçek kısayol klasörlerini atla.
        if ($x.LinkType -notin 'Junction', 'SymbolicLink') { $yigin.Push($x.FullName) }
      } else { $x }
    }
  }
}
function Format-Boyut($b) { if ($b -ge 1GB) { '{0:N1} GB' -f ($b / 1GB) } else { '{0:N0} MB' -f ($b / 1MB) } }

$usb = [IO.Path]::GetPathRoot($Hedef)
if ($usb -eq 'C:\' -and -not $PSBoundParameters.ContainsKey('Hedef')) { throw 'Bu dosyayı USB''den çalıştır.' }
[void](New-Item -ItemType Directory -Force $Hedef)

Write-Host '1/4 Bilgisayar bilgileri toplanıyor...'
$b = @()
$pc = Get-CimInstance Win32_ComputerSystem
$b += "Model      : $($pc.Manufacturer) $($pc.Model) / $((Get-CimInstance Win32_ComputerSystemProduct).Version)"
$b += "Sistem     : $((Get-CimInstance Win32_OperatingSystem).Caption)"
$b += "Islemci    : $((Get-CimInstance Win32_Processor | Select-Object -First 1).Name)"
$b += "Bellek     : $([math]::Round($pc.TotalPhysicalMemory / 1GB, 1)) GB"
$b += "BIOS       : $((Get-CimInstance Win32_BIOS).SMBIOSBIOSVersion)"
$b += "Acilis turu: $env:firmware_type"
foreach ($d in Get-CimInstance Win32_DiskDrive) { $b += "Disk       : $($d.Model), $(Format-Boyut $d.Size), $($d.InterfaceType)" }
foreach ($d in Get-CimInstance Win32_LogicalDisk) { $b += "Surucu     : $($d.DeviceID) $($d.VolumeName) tur=$($d.DriveType) boyut=$(Format-Boyut $d.Size) bos=$(Format-Boyut $d.FreeSpace)" }
foreach ($d in Get-CimInstance Win32_PnPEntity | Where-Object { $_.PNPClass -in 'Net', 'Display', 'MEDIA' -and $_.DeviceID -match '^(PCI|USB|HDAUDIO)' }) { $b += "Aygit      : [$($d.PNPClass)] $($d.Name) | $($d.DeviceID)" }
$b += "C: ana klasorleri: $((Get-ChildItem C:\ -Directory -ErrorAction SilentlyContinue | ForEach-Object Name) -join ', ')"
$b | Set-Content -LiteralPath (Join-Path $Hedef 'bilgisayar-bilgisi.txt') -Encoding UTF8

Write-Host '2/4 Dosyalar sayılıyor...'
$acilamayan = @(); $liste = @()
foreach ($u in Get-ChildItem -LiteralPath $Kullanicilar -Directory -Force | Where-Object { $_.Name -notin $atla -and $_.LinkType -notin 'Junction', 'SymbolicLink' }) {
  foreach ($k in $klasorler) {
    foreach ($y in @(Get-ChildItem -LiteralPath $u.FullName -Directory -Force -ErrorAction SilentlyContinue | Where-Object { $_.Name -like $k -and $_.LinkType -notin 'Junction', 'SymbolicLink' })) {
      $liste += [pscustomobject]@{ Kaynak = $y.FullName; Alt = Join-Path $u.Name $y.Name }
    }
  }
}
if (Test-Path -LiteralPath $OgdilProfil) { $liste += [pscustomobject]@{ Kaynak = $OgdilProfil; Alt = 'Ogdil-kayitlari' } }
$isler = @(); $buluttaki = @(); $buyuk = @()
$fat = ([IO.DriveInfo]::new($usb)).DriveFormat -eq 'FAT32'
foreach ($l in $liste) {
  $t = 0
  foreach ($f in Get-Dosyalar $l.Kaynak) {
    if ($f.Attributes -band $cevrimdisi) { $buluttaki += $f.FullName; continue }
    if ($fat -and $f.Length -ge 4GB) { $buyuk += $f.FullName; continue }
    $t += $f.Length
    $isler += [pscustomobject]@{ K = $f.FullName; H = (Join-Path (Join-Path $Hedef $l.Alt) $f.FullName.Substring($l.Kaynak.Length).TrimStart('\')); B = $f.Length }
  }
  Write-Host ("   {0,-40} {1}" -f $l.Alt, (Format-Boyut $t))
}
$toplam = ($isler | Measure-Object B -Sum).Sum
$bos = ([IO.DriveInfo]::new($usb)).AvailableFreeSpace
Write-Host "   Toplam: $($isler.Count) dosya, $(Format-Boyut $toplam). USB'de boş yer: $(Format-Boyut $bos)"
$gereken = ($isler | Where-Object { -not (Test-Path -LiteralPath $_.H) } | Measure-Object B -Sum).Sum
if ($gereken + 200MB -gt $bos) { throw 'USB''de yer yetmiyor. Hiçbir şey kopyalanmadı. Bu ekranın fotoğrafını gönder.' }

Write-Host '3/4 Kopyalanıyor ve karşılaştırılıyor. Uzun sürebilir, pencereyi kapatma...'
$sorun = @(); $n = 0
foreach ($i in $isler) {
  $n++
  if ($n % 50 -eq 0 -or $n -eq $isler.Count) { Write-Progress -Activity 'Yedekleniyor' -Status "$n / $($isler.Count)" -PercentComplete (100 * $n / $isler.Count) }
  try {
    [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($i.H))
    if ([IO.File]::Exists($i.H)) { [IO.File]::SetAttributes($i.H, 'Normal') }
    [IO.File]::Copy($i.K, $i.H, $true)
    if ((Get-FileHash -LiteralPath $i.K).Hash -ne (Get-FileHash -LiteralPath $i.H).Hash) { throw 'kopya farklı' }
  } catch { $sorun += "$($i.K) : $($_.Exception.Message)" }
}
Write-Progress -Activity 'Yedekleniyor' -Completed

Write-Host '4/4 Rapor yazılıyor...'
$r = @("Tarih: $(Get-Date)", "Kopyalanan: $($isler.Count - $sorun.Count) / $($isler.Count)", "Boyut: $(Format-Boyut $toplam)",
  '', "KOPYALANAMAYAN ($($sorun.Count))") + $sorun + @('', "YALNIZCA ONEDRIVE BULUTUNDA ($($buluttaki.Count))") + $buluttaki +
  @('', "4 GB'TAN BUYUK, USB'YE SIGMAYAN ($($buyuk.Count))") + $buyuk + @('', "ACILAMAYAN KLASORLER ($($acilamayan.Count))") + $acilamayan
$r | Set-Content -LiteralPath (Join-Path $Hedef 'yedek-raporu.txt') -Encoding UTF8
Write-Host ''
if ($sorun.Count + $buyuk.Count + $acilamayan.Count) {
  Write-Host "DİKKAT: $($sorun.Count) dosya kopyalanamadı, $($buyuk.Count) dosya çok büyük, $($acilamayan.Count) klasör açılamadı. Henüz Linux KURMA." -ForegroundColor Yellow
} else { Write-Host "Tamam. $($isler.Count) dosya yedeklendi ve karşılaştırıldı." -ForegroundColor Green }
Write-Host 'USB''yi güvenle kaldırıp MSI bilgisayara tak.'
