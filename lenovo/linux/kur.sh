#!/bin/bash
# Linux Mint Xfce kurulu bilgisayara Ögdil'i yerleştirir.
#   sudo bash kur.sh           normal masaüstü kalır, Ögdil simge olarak eklenir
#   sudo bash kur.sh yalniz    bilgisayar açılınca masaüstü yerine yalnızca Ögdil gelir
#   sudo bash kur.sh geri-al   Ögdil'i kaldırır, normal Mint kalır (kayıtlar silinmez)
# İnternet gerekmez: her şey bu klasörden ve Mint'in içinden gelir.
set -euo pipefail

burasi="$(cd "$(dirname "$0")" && pwd)"
hedef=/opt/ogdil
giris=/etc/lightdm/lightdm.conf.d/90-ogdil.conf
servis=/etc/systemd/system/ogdil-sunucu.service
oturum=/usr/share/xsessions/ogdil.desktop
simge=/usr/share/applications/ogdil.desktop
kisi="${SUDO_USER:-}"

# Kurulumu yapan kişinin masaüstü klasörü (Türkçe Mint'te "Masaüstü").
masaustu() {
  [ -n "$kisi" ] && [ "$kisi" != root ] || return 1
  sudo -H -u "$kisi" xdg-user-dir DESKTOP
}

dur() { echo "DURDU: $1" >&2; exit 1; }

[ "$(id -u)" -eq 0 ] || dur "Başına sudo yaz: sudo bash kur.sh"

case "${1:-}" in ""|yalniz|geri-al) ;; *) dur "Bilinmeyen seçenek: $1" ;; esac

if [ "${1:-}" = "geri-al" ]; then
  rm -f "$giris" "$oturum" "$simge"
  if m="$(masaustu)"; then rm -f "$m/ogdil.desktop"; fi
  systemctl disable --now ogdil-sunucu.service 2>/dev/null || true
  echo "Tamam. Yeniden başlatınca normal Mint açılacak. Kayıtlar ogdil-profil klasöründe duruyor."
  exit 0
fi

# --- Kontroller: buraya kadar hiçbir şey değişmez ---
[ -d "$burasi/dosyalar/uygulama/ses" ] || dur "dosyalar klasörü eksik. Paketin tamamını kopyala."
[ -d /etc/lightdm ] || dur "Bu paket Linux Mint Xfce için hazırlandı (LightDM bulunamadı)."
command -v python3 >/dev/null || dur "python3 bulunamadı."
command -v zenity >/dev/null || dur "zenity bulunamadı. Önce: sudo apt install zenity"
if [ "${1:-}" = "yalniz" ] && grep -qs '^[[:space:]]*autologin-user=.' /etc/lightdm/lightdm.conf; then
  dur "Mint başka bir kullanıcıyla otomatik açılıyor. Önce Giriş Penceresi ayarından otomatik girişi kapat."
fi

if [ "${1:-}" = "yalniz" ]; then
  echo "Bu bilgisayar açılınca masaüstü yerine Ögdil gelecek."
else
  echo "Normal masaüstü kalacak, Ögdil simge olarak eklenecek."
fi
read -r -p "Devam etmek için EVET yaz: " cevap
case "$cevap" in EVET|evet|Evet) ;; *) echo "Vazgeçildi, hiçbir şey değişmedi."; exit 0 ;; esac

# --- Tarayıcı: Mint'te hazır gelen Firefox yeter, hiçbir şey indirilmez. Chrome kuruluysa o kullanılır. ---
# Kayıtlar tarayıcıya bağlıdır, ilk kurulumdaki seçim korunur.
bul() {
  local y
  for y in google-chrome-stable chromium firefox; do
    command -v "$y" && return 0
  done
  return 1
}
tarayici=""
[ -f "$hedef/tarayici.txt" ] && tarayici="$(cat "$hedef/tarayici.txt")"
if [ -z "$tarayici" ] || [ ! -x "$tarayici" ]; then
  tarayici="$(bul)" || dur "Tarayıcı bulunamadı."
fi
echo "Tarayıcı: $tarayici"

# --- Dosyalar ---
mkdir -p "$hedef"
cp -r "$burasi/dosyalar/uygulama" "$hedef/"
cp "$burasi/dosyalar/"{oturum.sh,ogdil.png,sunucu.py,firefox-ayar.js} "$hedef/"
echo "$tarayici" > "$hedef/tarayici.txt"
chown -R root:root "$hedef"
chmod -R u=rwX,go=rX "$hedef"
chmod 755 "$hedef/oturum.sh"


# --- Dosyaları yalnızca bu bilgisayara sunan sunucu ---
servis_yaz() {
  cat > "$servis" <<EOF
[Unit]
Description=Ogdil yerel sunucusu

[Service]
DynamicUser=yes
ExecStart=$1
Restart=always

[Install]
WantedBy=multi-user.target
EOF
  systemctl daemon-reload
  systemctl enable ogdil-sunucu.service
  systemctl reset-failed ogdil-sunucu.service 2>/dev/null || true
  systemctl restart ogdil-sunucu.service
}
sunucu_hazir() {
  for _ in $(seq 20); do
    (exec 3<>/dev/tcp/127.0.0.1/48765) 2>/dev/null && return 0
    sleep 0.5
  done
  return 1
}
py="$(command -v python3)"
servis_yaz "$py $hedef/sunucu.py $hedef/uygulama"
if ! sunucu_hazir; then
  # Yedek: Python'un kendi sunucusu. Ögdil çalışır, yalnızca telefonu arayamaz.
  echo "Not: telefonla bağlantı parçası açılmadı, Ögdil onsuz kuruluyor."
  servis_yaz "$py -m http.server 48765 --bind 127.0.0.1 --directory $hedef/uygulama"
  sunucu_hazir || dur "Ögdil'in sunucusu açılmadı."
fi

# --- Normal masaüstü: Ögdil menüde ve masaüstünde simge olur ---
if [ "${1:-}" != "yalniz" ]; then
  rm -f "$giris" "$oturum"
  cat > "$simge" <<EOF
[Desktop Entry]
Type=Application
Name=Ögdil
Comment=Türkçe öğrenme uygulaması
Exec=$hedef/oturum.sh simge
Icon=$hedef/ogdil.png
Terminal=false
Categories=Education;
EOF
  chmod 644 "$simge"
  if m="$(masaustu)" && [ -d "$m" ]; then
    install -o "$kisi" -g "$(id -gn "$kisi")" -m 755 "$simge" "$m/ogdil.desktop"
    # Xfce'nin "güvenilmeyen başlatıcı" sorusunu önler; olmazsa soru bir kez çıkar.
    sudo -H -u "$kisi" DBUS_SESSION_BUS_ADDRESS="unix:path=/run/user/$(id -u "$kisi")/bus" \
      gio set -t string "$m/ogdil.desktop" metadata::xfce-exe-checksum \
      "$(sha256sum "$m/ogdil.desktop" | cut -d' ' -f1)" 2>/dev/null || true
  fi
  echo
  echo "Tamam. Ögdil masaüstünde ve menüde. Kapatmak için Alt + F4."
  exit 0
fi

# --- Yetkisiz Ögdil kullanıcısı ---
if ! id ogdil >/dev/null 2>&1; then
  adduser --disabled-password --gecos "Ögdil" ogdil
fi

# --- Masaüstü yerine Ögdil oturumu ve otomatik giriş ---
cat > "$oturum" <<EOF
[Desktop Entry]
Name=Ogdil
Comment=Yalnizca Ogdil
Exec=$hedef/oturum.sh
Type=Application
EOF
mkdir -p "$(dirname "$giris")"
cat > "$giris" <<EOF
[Seat:*]
autologin-user=ogdil
autologin-user-timeout=0
autologin-session=ogdil
EOF

echo
echo "Tamam. Bilgisayarı yeniden başlat: Ögdil kendiliğinden açılacak."
