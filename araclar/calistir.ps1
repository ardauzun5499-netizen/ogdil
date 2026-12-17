# Ögdil'i bu bilgisayarda internetsiz, pencerede açar. Claude ya da başka bir hesap gerekmez.
# Dosyaları yalnızca bu bilgisayara (localhost) sunan küçük bir sunucu çalıştırır; ağa açılmaz.
# -SadeceSunucu: tarayıcı açmaz, yalnızca http://localhost:48770 adresini sunar (geliştirirken işe yarar).
param([switch]$SadeceSunucu)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms, System.Drawing

$kok = Join-Path (Split-Path $PSScriptRoot) 'uygulama'
# Öğrenci kayıtları proje klasörünün DIŞINDA durur; GitHub'a yanlışlıkla yüklenmesin. Silinmemeli.
$profil = Join-Path $env:USERPROFILE 'Ogdil-Kayitlar'
$port = 48770                                # değişirse eski kayıtlar görünmez
$adres = "http://localhost:$port/"

function Show-Mesaj($m) { [void][System.Windows.Forms.MessageBox]::Show($m, 'Ögdil') }


$turler = @{ '.html' = 'text/html; charset=utf-8'; '.css' = 'text/css; charset=utf-8'; '.js' = 'text/javascript; charset=utf-8'
  '.json' = 'application/json; charset=utf-8'; '.webp' = 'image/webp'; '.woff2' = 'font/woff2' }

# Eşitleme: aynı ağda Ögdil'i açık olan telefonun adresini bulur (kapı 48766). Önce ağ geçidi (telefonun kendi ağı),
# -Hepsi ile bütün yerel ağ. İçerik okumaz; telefon yalnızca eşleştirme kodunu bilene cevap verir.
function Find-Telefon([switch]$Hepsi) {
  $aday = New-Object System.Collections.Generic.List[string]
  foreach ($n in [Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces()) {
    if ($n.OperationalStatus -ne 'Up' -or $n.NetworkInterfaceType -eq 'Loopback') { continue }
    $o = $n.GetIPProperties()
    foreach ($g in $o.GatewayAddresses) { $a = "$($g.Address)"; if ($a -match '^(10|192\.168|172\.(1[6-9]|2\d|3[01]))\.' -and -not $aday.Contains($a)) { $aday.Insert(0, $a) } }
    if (-not $Hepsi) { continue }
    foreach ($u in $o.UnicastAddresses) {
      $a = "$($u.Address)"
      if ($a -notmatch '^(10|192\.168|172\.(1[6-9]|2\d|3[01]))\.[\d.]+$' -or $aday.Count -gt 800) { continue }
      $bas = $a.Substring(0, $a.LastIndexOf('.') + 1)
      foreach ($i in 1..254) { $x = "$bas$i"; if ($x -ne $a -and -not $aday.Contains($x)) { $aday.Add($x) } }
    }
  }
  $acik = New-Object System.Collections.Generic.List[string]
  $denen = @(foreach ($a in $aday) { $c = New-Object Net.Sockets.TcpClient; try { @{ a = $a; c = $c; t = $c.ConnectAsync($a, 48766) } } catch { $c.Close() } })
  $son = (Get-Date).AddMilliseconds(1300)
  while ((Get-Date) -lt $son -and @($denen | Where-Object { -not $_.t.IsCompleted }).Count) { Start-Sleep -Milliseconds 60 }
  foreach ($d in $denen) { if ($d.t.Status -eq 'RanToCompletion') { $acik.Add($d.a) }; $d.c.Close() }
  return '[' + (@($acik | ForEach-Object { "`"$_`"" }) -join ',') + ']'
}

function Send-Dosya($ctx) {
  $r = $ctx.Response
  try {
    $yol = [Uri]::UnescapeDataString($ctx.Request.Url.AbsolutePath).TrimStart('/')
    if ($yol -eq 'esit-bul') {
      # Bu başlığı yalnızca Ögdil'in kendi sayfası gönderebilir; başka bir site adresleri öğrenemez.
      if ($ctx.Request.Headers['X-Ogdil'] -ne '1') { $r.StatusCode = 403; return }
      $b = [Text.Encoding]::ASCII.GetBytes((Find-Telefon -Hepsi:($ctx.Request.Url.Query -eq '?hepsi')))
      $r.ContentType = 'application/json'; $r.Headers['Cache-Control'] = 'no-store'
      $r.ContentLength64 = $b.Length; $r.OutputStream.Write($b, 0, $b.Length)
      return
    }
    if (-not $yol) { $yol = 'index.html' }
    $tam = [IO.Path]::GetFullPath((Join-Path $kok $yol))
    if ($tam.StartsWith($kok + '\') -and [IO.File]::Exists($tam)) {
      $b = [IO.File]::ReadAllBytes($tam)
      $t = $turler[[IO.Path]::GetExtension($tam).ToLower()]
      if (-not $t) { $t = 'application/octet-stream' }
      $r.ContentType = $t
      $r.Headers['Cache-Control'] = 'no-cache'
      $r.ContentLength64 = $b.Length
      if ($ctx.Request.HttpMethod -ne 'HEAD') { $r.OutputStream.Write($b, 0, $b.Length) }
    } else { $r.StatusCode = 404 }
  } catch { } finally { try { $r.Close() } catch { } }
}

function Invoke-Sunucu {
  if ($script:bekle.Wait(200)) {
    $ctx = $script:bekle.Result
    $script:bekle = $dinle.GetContextAsync()
    Send-Dosya $ctx
  }
}

function Get-Tarayici {
  $chrome = "$env:ProgramFiles\Google\Chrome\Application\chrome.exe",
            "${env:ProgramFiles(x86)}\Google\Chrome\Application\chrome.exe"
  $edge = "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe",
          "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe"
  # Kurulumda seçilen tarayıcı önce gelir: kayıtlar tarayıcıya bağlıdır, sonradan değişmemeli.
  $not = Join-Path $PSScriptRoot 'tarayici.txt'
  $secili = @(if (Test-Path $not) { (Get-Content $not -TotalCount 1).Trim() })
  foreach ($y in $secili + $chrome + $edge) {
    if ($y -and (Test-Path $y)) {
      # Edge'in kiosk modu kayıtları kapanışta siler; bu yüzden uygulama penceresi tam ekran açılır.
      $ekran = "--app=$adres --start-maximized"
      return @{ yol = $y; ekran = $ekran }
    }
  }
  return $null
}

# Ögdil'i açar ve kapanana kadar bekler.
function Start-Ogdil {
  $script:dinle = New-Object System.Net.HttpListener
  $dinle.Prefixes.Add($adres)
  try { $dinle.Start() } catch { throw 'Ögdil zaten açık görünüyor. Açık pencereye bak.' }
  try {
    $script:bekle = $dinle.GetContextAsync()
    if ($SadeceSunucu) { while ($true) { Invoke-Sunucu } }
    $t = Get-Tarayici
    if (-not $t) { throw 'Chrome ya da Edge bulunamadı. Birini kurup yeniden dene.' }
    $arg = "--user-data-dir=`"$profil`" --no-first-run --no-default-browser-check --disable-session-crashed-bubble --autoplay-policy=no-user-gesture-required $($t.ekran)"
    $p = Start-Process -FilePath $t.yol -ArgumentList $arg -PassThru
    while (-not $p.HasExited) {
      Invoke-Sunucu
    }
  } finally { $dinle.Stop() }
}

if ($SadeceSunucu) { Start-Ogdil } else { try { Start-Ogdil } catch { Show-Mesaj $_.Exception.Message } }
