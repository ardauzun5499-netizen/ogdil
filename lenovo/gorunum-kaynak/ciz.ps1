# cizim.html'den Ogdil OS resimlerini uretir, Linux paketine yazar.
$ErrorActionPreference='Stop'
$cikti=(Join-Path (Split-Path $PSScriptRoot) 'linux\dosyalar\gorunum')
New-Item -ItemType Directory -Force $cikti | Out-Null
$chrome="$env:ProgramFiles\Google\Chrome\Application\chrome.exe"
$profil=Join-Path $env:TEMP ('ogdil-ciz-'+[guid]::NewGuid().ToString('N'))
$sayfa='file:///'+("$PSScriptRoot\cizim.html" -replace '\\','/')
foreach($x in @(@('duvar',1920,1080),@('zemin',1920,1080),@('acilis',520,520),@('simge',256,256),@('dolu',44,44),@('yolcu',96,112),@('selam',800,90),@('veda',800,90))){
  $h="$cikti\$($x[0]).png"
  if(Test-Path $h){ Remove-Item $h }
  $a=@('--headless=new','--disable-gpu','--hide-scrollbars','--force-device-scale-factor=1','--default-background-color=00000000','--allow-file-access-from-files','--virtual-time-budget=4000',"--user-data-dir=`"$profil`"","--window-size=$($x[1]),$($x[2])","--screenshot=`"$h`"","`"$sayfa#$($x[0])`"")
  Start-Process $chrome -ArgumentList $a -Wait -WindowStyle Hidden
  if(-not (Test-Path $h)){ throw "$($x[0]) cizilemedi" }
}
Remove-Item $profil -Recurse -Force -ErrorAction SilentlyContinue
Add-Type -AssemblyName System.Drawing
Get-ChildItem $cikti -Filter *.png | ForEach-Object { $i=[Drawing.Image]::FromFile($_.FullName); "$($_.Name): $($i.Width)x$($i.Height), $($_.Length) bayt"; $i.Dispose() }
