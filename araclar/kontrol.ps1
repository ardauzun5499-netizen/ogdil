# Yayından önce kontrol: dosyalar yerinde mi, gizli bir şey sızmış mı, uygulama gerçekten açılıyor mu?
# Kullanım:  powershell -ExecutionPolicy Bypass -File araclar\kontrol.ps1
$ErrorActionPreference = 'Stop'
$kok = Split-Path $PSScriptRoot
$sorun = 0
function Write-Sonuc([bool]$iyi, [string]$m) { if ($iyi) { Write-Host "TAMAM  $m" } else { Write-Host "SORUN  $m" -ForegroundColor Red; $script:sorun++ } }

# 1) Dosyalar
foreach ($d in 'uygulama\index.html', 'uygulama\logo.webp', 'uygulama\fonts\fonts.css', 'uygulama\ses\liste.json', 'uygulama\dinle\liste.json', 'README.md') {
  Write-Sonuc (Test-Path (Join-Path $kok $d)) "dosya var: $d"
}

# 2) Yayımlanmaması gereken dosyalar (imza anahtarı, öğrenci yedeği, kayıt klasörü)
$yasak = @(Get-ChildItem $kok -Recurse -File -Force | Where-Object {
    $_.FullName -notmatch '\\\.git\\' -and ($_.Name -match '\.keystore$|\.jks$|keystore-password|^ogdil-yedek.*\.json$|\.apk$' -or $_.FullName -match '\\(signing|profil)\\') })
$git = "$env:ProgramFiles\Git\cmd\git.exe"
# Git bu dosyayı sürümlerin dışında mı bırakıyor? (Telefon uygulaması Ogdil-*.apk gibi)
function Test-GitDisi($dosya) {
  if (-not (Test-Path $git)) { return $false }
  $yol = $dosya.FullName.Substring($kok.Length + 1).Replace('\', '/')
  if (@(& $git -C $kok ls-files -- $yol).Count) { return $false }
  & $git -C $kok check-ignore -q -- $yol
  return $LASTEXITCODE -eq 0
}
$yasak = @($yasak | Where-Object { -not ($_.Extension -eq '.apk' -and (Test-GitDisi $_)) })
# android\signing burada durabilir, ama yalnızca Git onu dışarıda bırakıyorsa
$imza = @($yasak | Where-Object { $_.FullName.StartsWith((Join-Path $kok 'android\signing\'), 'OrdinalIgnoreCase') })
if ($imza.Count) {
  $korunuyor = $false
  if (Test-Path $git) {
    $izlenen = @(& $git -C $kok ls-files -- android/signing)
    & $git -C $kok check-ignore -q android/signing/ogdil.keystore
    $korunuyor = ($LASTEXITCODE -eq 0) -and ($izlenen.Count -eq 0)
  }
  if ($korunuyor) {
    $yasak = @($yasak | Where-Object { $imza -notcontains $_ })
    Write-Host 'DİKKAT imza anahtarı bu klasörde (android\signing). Git onu almaz, ama klasörü birine verirken ya da ziplerken önce çıkar.' -ForegroundColor Yellow
  }
}
Write-Sonuc ($yasak.Count -eq 0) 'sürüme girecek gizli ya da öğrenciye ait dosya yok'
$yasak | ForEach-Object { Write-Host "       $($_.FullName)" }
$buyuk = @(Get-ChildItem $kok -Recurse -File -Force | Where-Object { $_.FullName -notmatch '\\\.git\\|\\android\\(vendor|build)\\' -and $_.Length -gt 95MB -and -not (Test-GitDisi $_) })
Write-Sonuc ($buyuk.Count -eq 0) 'GitHub sınırını (100 MB) aşan dosya yok'

# 3) Uygulama açılıyor mu? Görünmez bir tarayıcıda, geçici bir profille açar; gerçek kayıtlara dokunmaz.
$tarayici = "$env:ProgramFiles\Google\Chrome\Application\chrome.exe", "${env:ProgramFiles(x86)}\Google\Chrome\Application\chrome.exe",
            "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe" | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $tarayici) { Write-Sonuc $false 'Chrome ya da Edge bulunamadı, açılış denenemedi' }
else {
  $gecici = Join-Path $env:TEMP ('ogdil-kontrol-' + [guid]::NewGuid().ToString('N'))
  New-Item -ItemType Directory $gecici | Out-Null
  $adres = ([Uri](Join-Path $kok 'uygulama\index.html')).AbsoluteUri
  $cikti = Join-Path $gecici 'sayfa.html'; $gunluk = Join-Path $gecici 'gunluk.txt'
  $p = Start-Process $tarayici -PassThru -WindowStyle Hidden -RedirectStandardOutput $cikti -RedirectStandardError $gunluk -ArgumentList `
    "--headless=new --user-data-dir=`"$gecici\profil`" --no-first-run --allow-file-access-from-files --enable-logging=stderr --virtual-time-budget=9000 --dump-dom `"$adres`""
  if (-not $p.WaitForExit(60000)) { Stop-Process -Id $p.Id -Force }
  # Tarayıcının yardımcı süreçleri çıktı dosyalarını biraz daha açık tutabilir; bırakmalarını bekle (en çok 30 sn)
  foreach ($dosya in $cikti, $gunluk) {
    for ($i = 0; $i -lt 120; $i++) {
      try { [IO.File]::Open($dosya, 'Open', 'Read', 'None').Close(); break } catch { Start-Sleep -Milliseconds 250 }
    }
  }
  $dom = if (Test-Path $cikti) { [IO.File]::ReadAllText($cikti) } else { '' }
  Write-Sonuc ($dom.Contains('Giriş Yap') -and $dom.Contains('İçeride neler var')) 'tanıtım sayfası çizildi'
  $hata = @(Get-Content $gunluk -Encoding UTF8 | Where-Object { $_ -match 'Uncaught' })
  Write-Sonuc ($hata.Count -eq 0) 'JavaScript hatası yok'
  $hata | Select-Object -First 5 | ForEach-Object { Write-Host "       $_" }
  for ($i = 0; $i -lt 10 -and (Test-Path $gecici); $i++) {
    Start-Sleep -Milliseconds 500
    try { Remove-Item $gecici -Recurse -Force -ErrorAction Stop } catch { }
  }
}
if ($sorun) { Write-Host "`n$sorun sorun var. Yayımlamadan önce düzelt." -ForegroundColor Red; exit 1 }
Write-Host "`nHer şey yolunda."
