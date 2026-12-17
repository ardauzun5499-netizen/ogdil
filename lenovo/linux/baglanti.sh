#!/bin/bash
# Wi-Fi ve Bluetooth'u açar, eksik sürücüyü USB'den kurar. İnternet gerekmez.
#   sudo bash baglanti.sh
# gorunum.sh bunu kendiliğinden çalıştırır. Wi-Fi şifresi istemez ve saklamaz:
# ağı ve şifreyi kullanıcı masaüstündeki ağ simgesinden girer.
set -uo pipefail

burasi="$(cd "$(dirname "$0")" && pwd)"
[ "$(id -u)" -eq 0 ] || { echo "DURDU: Başına sudo yaz: sudo bash baglanti.sh" >&2; exit 1; }

wifi_var() { compgen -G "/sys/class/net/*/wireless" >/dev/null; }
bt_var() { compgen -G "/sys/class/bluetooth/hci*" >/dev/null; }
bekle() { for _ in $(seq 10); do "$1" && return 0; sleep 1; done; return 1; }

rfkill unblock wifi 2>/dev/null || true
rfkill unblock bluetooth 2>/dev/null || true

# --- Wi-Fi ---
if ! wifi_var && lspci -n | grep -i ' 14e4:' >/dev/null; then
  bash "$burasi/wifi.sh" || true
  bekle wifi_var || true
fi
if wifi_var; then
  nmcli radio wifi on 2>/dev/null || true
  wifi="AÇIK. Sağ alttaki ağ simgesine tıkla, ağını seç, şifresini yaz. Sonra kendiliğinden bağlanır."
else
  wifi="BULUNAMADI. Bilgisayarı yeniden başlat, yine yoksa: sudo bash wifi.sh"
fi

# --- Bluetooth ---
# Broadcom kartın üretici dosyası Windows'tan alınıp hazırlandıysa bu klasörde durur.
if compgen -G "$burasi/dosyalar/bluetooth/*.hcd" >/dev/null; then
  mkdir -p /lib/firmware/brcm
  install -m 644 "$burasi"/dosyalar/bluetooth/*.hcd /lib/firmware/brcm/
  modprobe -r btusb 2>/dev/null || true
fi
modprobe btusb 2>/dev/null || true
systemctl enable --now bluetooth.service 2>/dev/null || true
if bekle bt_var; then
  bluetoothctl power on >/dev/null 2>&1 </dev/null || true
  if dmesg | grep -iE 'bluetooth.*(firmware|patch).*not found' >/dev/null; then
    bt="AÇIK, ama kartın üretici dosyası eksik. Aygıtlar bağlanmayabilir."
  else
    bt="AÇIK. Sağ alttaki Bluetooth simgesinden aygıtını eşleştir."
  fi
else
  bt="BULUNAMADI. Bu bilgisayarda Bluetooth olmayabilir."
fi

echo
echo "Wi-Fi     : $wifi"
echo "Bluetooth : $bt"
echo "Sorun varsa bu ekranın fotoğrafını çek:"
lspci -nn | grep -iE 'network|wireless' || true
lsusb | grep -iE 'bluetooth|broadcom|foxconn|lite-on' || true
dmesg | grep -iE 'bluetooth: hci|BCM43142' | tail -n 6 || true
