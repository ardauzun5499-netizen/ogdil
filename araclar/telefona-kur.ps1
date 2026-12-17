# Başka telefonlara Ögdil'i internetsiz kurar: pencerede karekod gösterir, telefon kamerayla okutup
# kurulum dosyasını (APK) aynı Wi-Fi üzerinden bu bilgisayardan indirir. Yalnızca Android.
# Yalnızca indirme sayfasını ve APK'yı sunar; öğrenci kayıtlarına ve başka dosyalara ulaşılamaz.
# Güvenlik duvarı: tek kapı (48780), yalnızca aynı ağdaki cihazlar, yalnızca pencere açıkken. Pencere kapanınca izin silinir.
# -Duvar <no>:   yönetici izniyle açılan yardımcı; izni ekler, <no> numaralı program kapanınca siler.
# -Deneme <png>: ağa açılmadan sınar (yalnızca localhost), karekodu dosyaya çizer, pencere açmaz.
param([int]$Duvar, [string]$Deneme)
$ErrorActionPreference = 'Stop'
$port = 48780
$kural = 'Ogdil-Telefon-Kurulumu'
$ps = "$env:SystemRoot\System32\WindowsPowerShell\v1.0\powershell.exe"

if ($Duvar) {
  Remove-NetFirewallRule -Name $kural -ErrorAction SilentlyContinue
  try {
    [void](New-NetFirewallRule -Name $kural -DisplayName 'Ögdil telefon kurulumu (geçici)' -Direction Inbound -Action Allow `
      -Protocol TCP -LocalPort $port -RemoteAddress LocalSubnet -Program $ps -Profile Any)
    Wait-Process -Id $Duvar -ErrorAction SilentlyContinue
  } finally { Remove-NetFirewallRule -Name $kural -ErrorAction SilentlyContinue }
  return
}

Add-Type -AssemblyName System.Windows.Forms, System.Drawing
function Show-Mesaj($m) { [void][System.Windows.Forms.MessageBox]::Show($m, 'Ögdil') }

Add-Type -ReferencedAssemblies System.Drawing -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;

/* Karekod: QR sürüm 3, düzey M, bayt kipi, maske 0. En çok 42 harf. */
public static class OgdilKarekod {
  const int N = 29, VERI = 44, EC = 26;
  static readonly int[] EX = new int[512], LG = new int[256];
  static OgdilKarekod() {
    for (int i = 0, x = 1; i < 255; i++) { EX[i] = x; LG[x] = i; x <<= 1; if (x > 255) x ^= 285; }
    for (int i = 255; i < 512; i++) EX[i] = EX[i - 255];
  }
  static int Carp(int a, int b) { return a != 0 && b != 0 ? EX[LG[a] + LG[b]] : 0; }
  static bool Ayrili(int x, int y) {
    return (x < 9 && y < 9) || (x >= N - 8 && y < 9) || (x < 9 && y >= N - 8) || x == 6 || y == 6
      || (x >= 20 && x <= 24 && y >= 20 && y <= 24);
  }
  public static bool[,] Yap(string metin) {
    byte[] g = Encoding.ASCII.GetBytes(metin);
    if (g.Length > 42) throw new Exception("Adres karekoda sığmıyor.");
    var b = new List<int>();
    Action<int, int> ek = (v, n) => { for (int i = n - 1; i >= 0; i--) b.Add(v >> i & 1); };
    ek(4, 4); ek(g.Length, 8); foreach (byte c in g) ek(c, 8);
    ek(0, Math.Min(4, VERI * 8 - b.Count)); while (b.Count % 8 != 0) b.Add(0);
    var kod = new int[VERI + EC]; int d = 0;
    for (; d < b.Count / 8; d++) for (int j = 0; j < 8; j++) kod[d] = kod[d] << 1 | b[d * 8 + j];
    for (int p = 0; d < VERI; d++, p ^= 1) kod[d] = p == 0 ? 236 : 17;
    int[] u = { 1 };
    for (int i = 0; i < EC; i++) { var h = new int[u.Length + 1]; for (int j = 0; j < u.Length; j++) { h[j] ^= u[j]; h[j + 1] ^= Carp(u[j], EX[i]); } u = h; }
    var r = (int[])kod.Clone();
    for (int i = 0; i < VERI; i++) { int c = r[i]; if (c != 0) for (int j = 0; j < u.Length; j++) r[i + j] ^= Carp(u[j], c); }
    Array.Copy(r, VERI, kod, VERI, EC);

    var m = new bool[N, N]; // [satır, sütun]
    foreach (var k in new[] { new[] { 0, 0 }, new[] { N - 7, 0 }, new[] { 0, N - 7 } })
      for (int y = 0; y < 7; y++) for (int x = 0; x < 7; x++) m[k[1] + y, k[0] + x] = Math.Max(Math.Abs(x - 3), Math.Abs(y - 3)) != 2;
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) m[22 + y, 22 + x] = Math.Max(Math.Abs(x), Math.Abs(y)) != 1;
    for (int i = 8; i < N - 8; i++) m[6, i] = m[i, 6] = i % 2 == 0;
    const int f = 0x5412; // düzey M, maske 0
    Func<int, bool> fb = i => (f >> i & 1) == 1;
    for (int i = 0; i < 6; i++) m[i, 8] = fb(i);
    m[7, 8] = fb(6); m[8, 8] = fb(7); m[8, 7] = fb(8);
    for (int i = 9; i < 15; i++) m[8, 14 - i] = fb(i);
    for (int i = 0; i < 8; i++) m[8, N - 1 - i] = fb(i);
    for (int i = 8; i < 15; i++) m[N - 15 + i, 8] = fb(i);
    m[N - 8, 8] = true;

    int o = 0; bool yukari = true;
    for (int s = N - 1; s > 0; s -= 2) {
      if (s == 6) s = 5;
      for (int i = 0; i < N; i++) { int y = yukari ? N - 1 - i : i;
        for (int x = s; x >= s - 1; x--) { if (Ayrili(x, y)) continue;
          bool v = o < kod.Length * 8 && (kod[o >> 3] >> (7 - o % 8) & 1) == 1; o++;
          m[y, x] = v ^ ((x + y) % 2 == 0); } }
      yukari = !yukari;
    }
    if (o != kod.Length * 8 + 7) throw new Exception("Karekod çizilemedi.");
    return m;
  }
  public static Bitmap Ciz(string metin, int kare) {
    var m = Yap(metin); var r = new Bitmap((N + 8) * kare, (N + 8) * kare);
    using (var g = Graphics.FromImage(r)) { g.Clear(Color.White);
      for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) if (m[y, x]) g.FillRectangle(Brushes.Black, (x + 4) * kare, (y + 4) * kare, kare, kare); }
    return r;
  }
}

/* Yalnızca üç şeyi sunar: indirme sayfası, logo, APK. */
public class OgdilIndirme {
  readonly TcpListener dinle; readonly string apk; readonly byte[] sayfa, logo;
  int bagli, inen, biten;
  public int Inen { get { return inen; } }
  public int Biten { get { return biten; } }
  public OgdilIndirme(IPAddress adres, int port, string apk, string sayfa, byte[] logo) {
    this.apk = apk; this.sayfa = Encoding.UTF8.GetBytes(sayfa); this.logo = logo;
    dinle = new TcpListener(adres, port); dinle.Start();
    var t = new Thread(Bekle); t.IsBackground = true; t.Start();
  }
  public void Kapat() { dinle.Stop(); }
  static bool Yerel(IPAddress a) {
    byte[] b = a.GetAddressBytes();
    return b.Length == 4 && (b[0] == 10 || b[0] == 127 || (b[0] == 192 && b[1] == 168) || (b[0] == 172 && b[1] >= 16 && b[1] <= 31));
  }
  void Bekle() {
    while (true) {
      TcpClient c; try { c = dinle.AcceptTcpClient(); } catch { return; }
      if (!Yerel(((IPEndPoint)c.Client.RemoteEndPoint).Address) || bagli >= 40) { c.Close(); continue; }
      Interlocked.Increment(ref bagli);
      var t = new Thread(() => { try { Karsila(c); } catch { } finally { c.Close(); Interlocked.Decrement(ref bagli); } });
      t.IsBackground = true; t.Start();
    }
  }
  static void Bas(Stream s, string durum, string tur, long boy, string ek) {
    byte[] b = Encoding.ASCII.GetBytes("HTTP/1.1 " + durum + "\r\nContent-Type: " + tur + "\r\nContent-Length: " + boy
      + "\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n" + ek + "\r\n");
    s.Write(b, 0, b.Length);
  }
  void Karsila(TcpClient c) {
    c.ReceiveTimeout = 8000; c.SendTimeout = 60000;
    Stream s = c.GetStream(); var h = new StringBuilder(); DateTime son = DateTime.UtcNow.AddSeconds(10);
    while (!h.ToString().EndsWith("\r\n\r\n")) {
      int x = s.ReadByte(); if (x < 0 || h.Length > 8192 || DateTime.UtcNow > son) return;
      h.Append((char)x); if (h.Length == 1 && x != 'G' && x != 'H') return; // https denemesi: hemen kapat, tarayıcı http'ye dönsün
    }
    string ist = h.ToString(); Match m = Regex.Match(ist, "^(GET|HEAD) ([^ ?]+)\\S* HTTP/1\\.[01]\r\n");
    if (!m.Success) { Bas(s, "400 Bad Request", "text/plain", 0, ""); return; }
    bool govde = m.Groups[1].Value == "GET"; string yol = m.Groups[2].Value;
    if (yol == "/") { Bas(s, "200 OK", "text/html; charset=utf-8", sayfa.Length, "Cache-Control: no-store\r\n"); if (govde) s.Write(sayfa, 0, sayfa.Length); }
    else if (yol == "/logo.webp") { Bas(s, "200 OK", "image/webp", logo.Length, ""); if (govde) s.Write(logo, 0, logo.Length); }
    else if (yol == "/Ogdil.apk") Yolla(s, ist, govde);
    else Bas(s, "404 Not Found", "text/plain", 0, "");
  }
  void Yolla(Stream s, string ist, bool govde) {
    using (var f = new FileStream(apk, FileMode.Open, FileAccess.Read, FileShare.Read)) {
      long bas = 0, son = f.Length - 1; string durum = "200 OK", ek = "Accept-Ranges: bytes\r\nContent-Disposition: attachment; filename=\"Ogdil.apk\"\r\n";
      Match r = Regex.Match(ist, "\r\nRange: *bytes=(\\d{1,15})-(\\d{0,15})\r\n", RegexOptions.IgnoreCase); // yarım kalan indirme sürsün
      if (r.Success) {
        bas = long.Parse(r.Groups[1].Value); if (r.Groups[2].Length > 0) son = Math.Min(son, long.Parse(r.Groups[2].Value));
        if (bas > son) { Bas(s, "416 Range Not Satisfiable", "text/plain", 0, "Content-Range: bytes */" + f.Length + "\r\n"); return; }
        durum = "206 Partial Content"; ek += "Content-Range: bytes " + bas + "-" + son + "/" + f.Length + "\r\n";
      }
      Bas(s, durum, "application/vnd.android.package-archive", son - bas + 1, ek);
      if (!govde) return;
      Interlocked.Increment(ref inen);
      try {
        f.Position = bas; long kalan = son - bas + 1; var t = new byte[65536];
        while (kalan > 0) { int n = f.Read(t, 0, (int)Math.Min(t.Length, kalan)); if (n <= 0) return; s.Write(t, 0, n); kalan -= n; }
        if (son == f.Length - 1) Interlocked.Increment(ref biten);
      } finally { Interlocked.Decrement(ref inen); }
    }
  }
}
'@

# Bu bilgisayarın ağdaki adresleri; ağ geçidi olan (gerçek Wi-Fi) önce gelir.
function Get-Adresler {
  $once = @(); $sonra = @()
  foreach ($n in [Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces()) {
    if ($n.OperationalStatus -ne 'Up' -or $n.NetworkInterfaceType -eq 'Loopback' -or "$($n.Name) $($n.Description)" -match 'vEthernet|VirtualBox|VMware|VPN|TAP-|WireGuard') { continue }
    $o = $n.GetIPProperties()
    foreach ($u in $o.UnicastAddresses) {
      $a = "$($u.Address)"
      if ($a -notmatch '^(10|192\.168|172\.(1[6-9]|2\d|3[01]))\.[\d.]+$') { continue }
      if (@($o.GatewayAddresses | Where-Object { "$($_.Address)" -match '^\d+(\.\d+){3}$' -and "$($_.Address)" -ne '0.0.0.0' }).Count) { $once += $a } else { $sonra += $a }
    }
  }
  return $once + $sonra
}

try {
  $kok = Split-Path $PSScriptRoot
  $apk = Get-ChildItem $kok -Filter 'Ogdil-*.apk' | Where-Object { $_.BaseName -match '^Ogdil-\d+(\.\d+)+$' } |
    Sort-Object { [version]($_.BaseName -replace '^Ogdil-') } | Select-Object -Last 1
  if (-not $apk) { throw "Telefon uygulaması bulunamadı.`n`nOgdil-1.53.apk gibi bir dosya bu klasörde olmalı:`n$kok" }
  $surum = $apk.BaseName -replace '^Ogdil-'
  $mb = [Math]::Round($apk.Length / 1MB)
  $logo = [IO.File]::ReadAllBytes((Join-Path $kok 'uygulama\logo.webp'))
  $sayfa = @"
<!DOCTYPE html><html lang="tr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Ögdil'i kur</title>
<style>body{margin:0;background:#f0f5ff;color:#14213d;font:18px/1.5 sans-serif}main{max-width:30em;margin:auto;padding:24px}img{display:block;width:100%;max-width:280px;margin:auto;border-radius:24px}h1{text-align:center;font-size:1.6em}a{display:block;background:#1f4fbf;color:#fff;text-align:center;text-decoration:none;font-weight:bold;font-size:1.15em;padding:18px;border-radius:40px}li{margin:.6em 0}.n{background:#fff;border-radius:16px;padding:14px 18px;font-size:.92em}</style></head>
<body><main><img src="/logo.webp" alt="Ögdil"><h1>Ögdil'i telefonuna kur</h1><a href="/Ogdil.apk">⬇️ Ögdil'i indir ($mb MB)</a>
<ol><li>Yukarıdaki düğmeye dokun. Tarayıcı uyarırsa indirmeye izin ver.</li><li>İnince <b>Ogdil.apk</b> dosyasını aç.</li><li>Telefon “bilinmeyen uygulama” için izin isterse izin ver, sonra <b>Yükle</b>'ye dokun.</li></ol>
<p class="n">İnternet harcamaz; dosya bu odadaki bilgisayardan gelir. İnene kadar Wi-Fi'den çıkma. Kurduktan sonra “bilinmeyen uygulama” iznini kapatabilirsin.<br><br>Sürüm $surum · Android 7 ve üstü. iPhone'da çalışmaz.</p></main></body></html>
"@

  if ($Deneme) {
    $sunucu = New-Object OgdilIndirme ([Net.IPAddress]::Loopback), $port, $apk.FullName, $sayfa, $logo
    $b = [OgdilKarekod]::Ciz('http://192.168.100.100:48780/', 10); $b.Save($Deneme); $b.Dispose()
    while ($true) { Start-Sleep 1 }
  }

  $adresler = @(Get-Adresler)
  if (-not $adresler.Count) { throw "Bu bilgisayar hiçbir ağda değil.`n`nİnternet gerekmez: bilgisayarı Wi-Fi'ye ya da bir telefonun mobil erişim noktasına bağla, sonra yeniden aç." }

  $izin = [System.Windows.Forms.MessageBox]::Show(@"
Telefonlar Ögdil'i bu bilgisayardan, aynı Wi-Fi üzerinden indirecek. İnternet gerekmez.

Windows şimdi izin soracak; Evet de. Bu izin:
• yalnızca bu pencere açıkken geçerlidir,
• yalnızca aynı ağdaki cihazlar içindir,
• yalnızca Ögdil'in kurulum dosyasını açar.

Güvendiğin bir ağda kullan (ev, kendi erişim noktan). Başlayalım mı?
"@, 'Ögdil', 'OKCancel', 'Information')
  if ($izin -ne 'OK') { return }
  try {
    $yardimci = Start-Process $ps -Verb RunAs -WindowStyle Hidden -PassThru -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`" -Duvar $PID"
  } catch { throw 'İzin verilmedi. Telefonlar bu bilgisayara ulaşamaz. Yeniden açıp Evet de.' }
  $son = (Get-Date).AddSeconds(30)
  while (-not (Get-NetFirewallRule -Name $kural -ErrorAction SilentlyContinue)) {
    if ($yardimci.HasExited -or (Get-Date) -gt $son) { throw 'Güvenlik duvarı izni eklenemedi. Pencereyi kapatıp yeniden dene.' }
    Start-Sleep -Milliseconds 400
  }
  try { $sunucu = New-Object OgdilIndirme ([Net.IPAddress]::Any), $port, $apk.FullName, $sayfa, $logo }
  catch { throw 'Bu pencere zaten açık görünüyor. Açık pencereye bak.' }

  $f = New-Object System.Windows.Forms.Form
  $f.Text = "Ögdil'i telefona kur ($surum)"; $f.ClientSize = New-Object Drawing.Size(560, 690)
  $f.StartPosition = 'CenterScreen'; $f.FormBorderStyle = 'FixedDialog'; $f.MaximizeBox = $false
  $f.BackColor = 'White'; $f.Font = New-Object Drawing.Font('Segoe UI', 12)
  $f.Icon = New-Object Drawing.Icon (Join-Path $PSScriptRoot 'ogdil.ico')
  $ust = New-Object System.Windows.Forms.Label
  $ust.SetBounds(20, 12, 520, 80); $ust.TextAlign = 'MiddleCenter'
  $ust.Text = "Telefonu bu bilgisayarla aynı Wi-Fi'ye bağla.`nTelefonun normal kamerasıyla karekodu okut."
  $kutu = New-Object System.Windows.Forms.PictureBox
  $kutu.SetBounds(58, 96, 444, 444); $kutu.SizeMode = 'CenterImage'
  $sec = New-Object System.Windows.Forms.ComboBox
  $sec.SetBounds(130, 548, 300, 32); $sec.DropDownStyle = 'DropDownList'
  foreach ($a in $adresler) { [void]$sec.Items.Add("http://${a}:$port/") }
  $alt = New-Object System.Windows.Forms.Label
  $alt.SetBounds(20, 588, 520, 90); $alt.TextAlign = 'MiddleCenter'
  $sec.Add_SelectedIndexChanged({ if ($kutu.Image) { $kutu.Image.Dispose() }; $kutu.Image = [OgdilKarekod]::Ciz("$($sec.SelectedItem)", 12) })
  $sec.SelectedIndex = 0
  $saat = New-Object System.Windows.Forms.Timer; $saat.Interval = 1000
  $yaz = { $alt.Text = "$($sec.SelectedItem)`nİndiren telefon: $($sunucu.Inen)     Biten indirme: $($sunucu.Biten)`nİş bitince bu pencereyi kapat; izin de kapanır." }
  $saat.Add_Tick($yaz); & $yaz; $saat.Start()
  $sec.Visible = $adresler.Count -gt 1   # birden çok ağ varsa seçtir
  $f.Controls.AddRange(@($ust, $kutu, $sec, $alt))
  [void]$f.ShowDialog()
  $saat.Stop(); $sunucu.Kapat()
} catch {
  if ($Deneme) { throw }
  Show-Mesaj $_.Exception.Message
}
