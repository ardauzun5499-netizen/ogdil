# Ögdil'i Windows 10'a yerleştirir: "Ogdil" adlı ayrı bir kullanıcıda masaüstü yerine Ögdil başlar.
# Bilgisayardaki öbür kullanıcılar, dosyalar ve programlar değişmez.
# -GeriAl : yapılanları geri alır, öğrenci kayıtlarını silmez.
# -Prova  : hiçbir şeyi değiştirmeden adımları yazar.
param([switch]$GeriAl, [switch]$Prova)
$ErrorActionPreference = 'Stop'

$hedef = 'C:\Ogdil'
$ad = 'Ogdil'
$not = 'Ogdil-B50 paketi'
$durumYolu = "$hedef\durum.json"
$winlogon = 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Winlogon'
$oobe = 'HKLM:\SOFTWARE\Policies\Microsoft\Windows\OOBE'
$ps = "$env:SystemRoot\System32\WindowsPowerShell\v1.0\powershell.exe"
$kabuk = "$ps -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File $hedef\baslat.ps1 -Kabuk"
$kisayollar = (Join-Path ([Environment]::GetFolderPath('CommonDesktopDirectory')) 'Ögdil.lnk'),
              (Join-Path ([Environment]::GetFolderPath('CommonPrograms')) 'Ögdil.lnk')

Add-Type -Namespace Ogdil -Name Profil -MemberDefinition @'
[DllImport("userenv.dll", CharSet = CharSet.Unicode)]
public static extern int CreateProfile(string sid, string ad, System.Text.StringBuilder yol, uint boy);
'@

function Invoke-Adim([string]$yazi, [scriptblock]$is) {
  Write-Host " - $yazi"
  if (-not $Prova) { & $is }
}
function Invoke-Komut([string]$exe, [string[]]$arg) {
  $cikti = & $exe @arg
  if ($LASTEXITCODE -ne 0) { throw "$exe başarısız oldu (kod $LASTEXITCODE): $cikti" }
}
function Set-KabukAyari([string]$kok) {
  $sistem = "$kok\Software\Microsoft\Windows\CurrentVersion\Policies\System"
  Invoke-Komut reg.exe @('add', "$kok\Software\Microsoft\Windows NT\CurrentVersion\Winlogon", '/v', 'Shell', '/t', 'REG_SZ', '/d', $kabuk, '/f')
  Invoke-Komut reg.exe @('add', $sistem, '/v', 'Shell', '/t', 'REG_SZ', '/d', $kabuk, '/f')
  Invoke-Komut reg.exe @('add', $sistem, '/v', 'DisableTaskMgr', '/t', 'REG_DWORD', '/d', '1', '/f')
  Invoke-Komut reg.exe @('add', $sistem, '/v', 'DisableChangePassword', '/t', 'REG_DWORD', '/d', '1', '/f')
}
function Save-Durum($d) { $d | ConvertTo-Json | Set-Content -LiteralPath $durumYolu -Encoding UTF8 }
function Get-Durum {
  if (Test-Path $durumYolu) { return Get-Content -LiteralPath $durumYolu -Raw -Encoding UTF8 | ConvertFrom-Json }
  return [pscustomobject]@{ otomatikGiris = $false; gizlilikSorusu = $false }
}

$yonetici = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $yonetici -and -not $Prova) { throw 'Yönetici izni gerekli. KUR.cmd ya da GERI-AL.cmd ile aç ve çıkan soruya Evet de.' }

if ($GeriAl) {
  Write-Host 'Ögdil geri alınıyor:'
  $d = Get-Durum
  if ($d.otomatikGiris) {
    Invoke-Adim 'Otomatik giriş kapatılıyor' {
      Set-ItemProperty $winlogon AutoAdminLogon '0'
      Remove-ItemProperty $winlogon DefaultPassword -ErrorAction SilentlyContinue
    }
  }
  if ($d.gizlilikSorusu) { Invoke-Adim 'İlk açılış ayarı eski hâline dönüyor' { Remove-ItemProperty $oobe DisablePrivacyExperience -ErrorAction SilentlyContinue } }
  $u = Get-LocalUser -Name $ad -ErrorAction SilentlyContinue
  if ($u -and $u.Description -eq $not) { Invoke-Adim 'Ogdil kullanıcısı kapatılıyor (silinmiyor)' { Disable-LocalUser -Name $ad } }
  Invoke-Adim 'Kısayollar kaldırılıyor' { foreach ($k in $kisayollar) { if (Test-Path -LiteralPath $k) { Remove-Item -LiteralPath $k } } }
  if (-not $Prova -and (Test-Path $durumYolu)) { Save-Durum ([pscustomobject]@{ otomatikGiris = $false; gizlilikSorusu = $false }) }
  Write-Host "Tamam. Windows eskisi gibi açılacak. Öğrenci kayıtları $hedef\profil klasöründe duruyor."
  return
}

# --- Kurmadan önceki kontroller ---
$pc = Get-CimInstance Win32_ComputerSystem
$os = Get-CimInstance Win32_OperatingSystem
Write-Host "Bilgisayar: $($pc.Manufacturer) $($pc.Model)"
Write-Host "Sistem    : $($os.Caption)"
if ([Environment]::OSVersion.Version.Major -lt 10) { throw 'Bu paket Windows 10 ya da 11 ister.' }
$tarayici = @("$env:ProgramFiles\Google\Chrome\Application\chrome.exe", "${env:ProgramFiles(x86)}\Google\Chrome\Application\chrome.exe",
  "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe", "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe") |
  Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $tarayici) { throw 'Chrome ya da Edge bulunamadı. Önce birini kur.' }
$u = Get-LocalUser -Name $ad -ErrorAction SilentlyContinue
if ($u -and $u.Description -ne $not) { throw "Bu bilgisayarda zaten '$ad' adlı başka bir kullanıcı var. Ona dokunmadım." }

Write-Host ''
Write-Host 'Bu bilgisayar açılınca masaüstü yerine Ögdil gelecek.'
if ("$($pc.Manufacturer)" -notmatch 'lenovo') { Write-Host 'DİKKAT: Bu bilgisayar Lenovo değil! Yanlış bilgisayarda olabilirsin.' -ForegroundColor Yellow }
if (-not $Prova -and (Read-Host 'Devam etmek için EVET yaz') -notin 'EVET', 'evet', 'Evet') { Write-Host 'Vazgeçildi, hiçbir şey değişmedi.'; return }

# --- Kurulum ---
Invoke-Adim "Ögdil $hedef klasörüne kopyalanıyor" {
  [void](New-Item -ItemType Directory -Force "$hedef\profil")
  Copy-Item -Path "$PSScriptRoot\uygulama" -Destination $hedef -Recurse -Force
  Copy-Item -Path "$PSScriptRoot\baslat.ps1", "$PSScriptRoot\ogdil.ico" -Destination $hedef -Force
  if (-not (Test-Path "$hedef\tarayici.txt")) { Set-Content -LiteralPath "$hedef\tarayici.txt" -Value $tarayici -Encoding UTF8 }
  # Uygulamayı yalnızca yönetici değiştirebilir; kayıt klasörüne öğrenciler de yazabilir.
  Invoke-Komut icacls.exe @($hedef, '/inheritance:r', '/grant:r', '*S-1-5-18:(OI)(CI)F', '*S-1-5-32-544:(OI)(CI)F', '*S-1-5-32-545:(OI)(CI)RX', '/q')
  Invoke-Komut icacls.exe @("$hedef\profil", '/grant', '*S-1-5-32-545:(OI)(CI)M', '/q')
}
$d = Get-Durum

Invoke-Adim 'Şifresiz, yetkisi sınırlı Ogdil kullanıcısı hazırlanıyor' {
  if (-not $u) { Invoke-Komut net.exe @('user', $ad, '/add', '/passwordchg:no', '/expires:never', "/comment:$not") }
  Set-LocalUser -Name $ad -PasswordNeverExpires $true
  Enable-LocalUser -Name $ad
}

Invoke-Adim 'Bu kullanıcıda masaüstü yerine Ögdil ayarlanıyor' {
  $sid = (Get-LocalUser -Name $ad).SID.Value
  if (Test-Path "Registry::HKEY_USERS\$sid") { Set-KabukAyari "HKU\$sid" }
  else {
    $liste = "HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\ProfileList\$sid"
    if (-not (Test-Path $liste)) {
      $kod = [Ogdil.Profil]::CreateProfile($sid, $ad, (New-Object Text.StringBuilder 260), 260)
      if ($kod -ne 0) { throw ('Kullanıcı klasörü oluşturulamadı (0x{0:X8}).' -f $kod) }
    }
    $klasor = [Environment]::ExpandEnvironmentVariables((Get-ItemProperty $liste).ProfileImagePath)
    Invoke-Komut reg.exe @('load', 'HKU\OgdilKur', "$klasor\NTUSER.DAT")
    try { Set-KabukAyari 'HKU\OgdilKur' } finally { Invoke-Komut reg.exe @('unload', 'HKU\OgdilKur') }
  }
}

Invoke-Adim 'İlk açılıştaki gizlilik soruları kapatılıyor' {
  if ($null -eq (Get-ItemProperty $oobe -ErrorAction SilentlyContinue).DisablePrivacyExperience) {
    if (-not (Test-Path $oobe)) { [void](New-Item $oobe -Force) }
    Set-ItemProperty $oobe DisablePrivacyExperience 1 -Type DWord
    $d.gizlilikSorusu = $true; Save-Durum $d
  }
}

$w = Get-ItemProperty $winlogon
if ("$($w.AutoAdminLogon)" -eq '1' -and $w.DefaultUserName -ne $ad) {
  Write-Host ' ! Bu bilgisayar zaten başka bir kullanıcıyla otomatik açılıyor. Ona dokunmadım; açılışta Ogdil kullanıcısını sen seç.' -ForegroundColor Yellow
} else {
  Invoke-Adim 'Bilgisayar açılınca Ogdil kullanıcısına otomatik giriş ayarlanıyor' {
    $d.otomatikGiris = $true; Save-Durum $d
    Set-ItemProperty $winlogon DefaultUserName $ad
    Set-ItemProperty $winlogon DefaultDomainName $env:COMPUTERNAME
    Set-ItemProperty $winlogon DefaultPassword ''
    Set-ItemProperty $winlogon AutoAdminLogon '1'
  }
}

Invoke-Adim 'Öbür kullanıcılar için masaüstüne ve Başlat menüsüne Ögdil simgesi konuyor' {
  $wsh = New-Object -ComObject WScript.Shell
  foreach ($k in $kisayollar) {
    $gecici = Join-Path $env:TEMP 'ogdil-kisayol.lnk'   # WScript Türkçe harfli dosya adını bozabiliyor
    $s = $wsh.CreateShortcut($gecici)
    $s.TargetPath = $ps
    $s.Arguments = "-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File $hedef\baslat.ps1"
    $s.WorkingDirectory = $hedef
    $s.IconLocation = "$hedef\ogdil.ico"
    $s.WindowStyle = 7
    $s.Save()
    Move-Item -LiteralPath $gecici -Destination $k -Force
  }
  # İlk paketin (yalnızca kısayollu sürüm) bıraktığı kısayollar
  foreach ($e in "$([Environment]::GetFolderPath('Startup'))\Ogdil B50.lnk", "$([Environment]::GetFolderPath('Desktop'))\Ogdil B50.lnk") {
    if (Test-Path -LiteralPath $e) { Remove-Item -LiteralPath $e }
  }
}

Write-Host ''
if ($Prova) { Write-Host 'Prova bitti, hiçbir şey değişmedi.' }
else { Write-Host 'Tamam. Bilgisayarı yeniden başlat: Ögdil kendiliğinden açılacak.' -ForegroundColor Green }
