# Ögdil uygulama simgesini maskot resminden üretir (papağanın başı, sarı çerçeveli beyaz daire).
param(
    # Default: the mascot PNG on the Desktop (matched by wildcard: Windows PowerShell 5.1 reads this file as ANSI)
    [string]$Source = (Get-ChildItem "$env:USERPROFILE\Desktop" -Filter "*Maskotu (3).png" | Select-Object -First 1).FullName,
    # Maskot resmindeki papağan başını içeren kare: sol, üst, kenar (piksel)
    [int]$X = 335, [int]$Y = 8, [int]$Size = 560
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$root = $PSScriptRoot
$src = [System.Drawing.Image]::FromFile($Source)
try {
    $sizes = [ordered]@{ 'mipmap-mdpi' = 48; 'mipmap-hdpi' = 72; 'mipmap-xhdpi' = 96; 'mipmap-xxhdpi' = 144; 'mipmap-xxxhdpi' = 192 }
    foreach ($d in $sizes.Keys) {
        $n = $sizes[$d]
        $bmp = New-Object System.Drawing.Bitmap $n, $n, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
        $g = [System.Drawing.Graphics]::FromImage($bmp)
        $g.SmoothingMode = 'AntiAlias'; $g.InterpolationMode = 'HighQualityBicubic'; $g.PixelOffsetMode = 'HighQuality'
        $g.Clear([System.Drawing.Color]::Transparent)
        $m = [math]::Max(1, [math]::Round($n * 0.02))        # kenar boşluğu
        $bw = [math]::Max(2, [math]::Round($n * 0.055))      # sarı çerçeve kalınlığı
        $outer = New-Object System.Drawing.RectangleF $m, $m, ($n - 2 * $m), ($n - 2 * $m)
        $g.FillEllipse((New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(255, 245, 181, 31))), $outer)
        $inner = New-Object System.Drawing.RectangleF ($m + $bw), ($m + $bw), ($n - 2 * ($m + $bw)), ($n - 2 * ($m + $bw))
        $g.FillEllipse([System.Drawing.Brushes]::White, $inner)
        $path = New-Object System.Drawing.Drawing2D.GraphicsPath
        $path.AddEllipse($inner)
        $g.SetClip($path)
        $g.DrawImage($src, $inner, (New-Object System.Drawing.RectangleF $X, $Y, $Size, $Size), [System.Drawing.GraphicsUnit]::Pixel)
        $g.Dispose()
        $dir = Join-Path $root "res\$d"
        New-Item -ItemType Directory -Force $dir | Out-Null
        $bmp.Save((Join-Path $dir 'ic_launcher.png'), [System.Drawing.Imaging.ImageFormat]::Png)
        $bmp.Dispose()
        "$d -> ${n}x${n}"
    }
} finally { $src.Dispose() }
