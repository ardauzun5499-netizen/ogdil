#!/bin/bash
# Mint'te Wi-Fi görünmüyorsa: Broadcom sürücüsünü internetsiz, bu USB'nin içinden kurar.
#   sudo bash wifi.sh
# USB takılı olmalı ve bu betik USB'deki klasörden çalıştırılmalı.
set -euo pipefail
dur() { echo "DURDU: $1" >&2; exit 1; }
[ "$(id -u)" -eq 0 ] || dur "Başına sudo yaz: sudo bash wifi.sh"
lspci -n | grep -i ' 14e4:' >/dev/null || dur "Bu bilgisayarda Broadcom Wi-Fi kartı yok, bu sürücü işe yaramaz."

burasi="$(cd "$(dirname "$0")" && pwd)"
paket=""
for y in "$burasi"/../pool /media/*/*/pool /media/*/pool /cdrom/pool; do
  [ -d "$y/main/b/broadcom-sta" ] || continue
  paket="$(find "$y/main/b/broadcom-sta" -name 'broadcom-sta-dkms_*.deb' | head -n 1)"
  [ -n "$paket" ] && break
done
[ -n "$paket" ] || dur "Sürücü bulunamadı. Mint USB'sini tak ve yeniden dene."

gecici="$(mktemp -d)"
trap 'rm -rf "$gecici"' EXIT
chmod 755 "$gecici"
cp "$paket" "$gecici/surucu.deb"
echo "Sürücü USB'den kuruluyor, birkaç dakika sürebilir..."
apt-get install -y --no-install-recommends "$gecici/surucu.deb" || dur "Sürücü kurulamadı. Yukarıdaki yazının fotoğrafını çek."

for m in b43 bcma ssb brcmsmac; do modprobe -r "$m" 2>/dev/null || true; done
if modprobe wl; then
  echo "Tamam. Wi-Fi listesi birazdan görünür; görünmezse bilgisayarı yeniden başlat."
else
  echo "Sürücü kuruldu ama açılmadı. Bilgisayarı yeniden başlat."
  echo "Yine olmazsa BIOS'ta Secure Boot açık olabilir."
fi
