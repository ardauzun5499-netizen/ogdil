#!/bin/bash
# Ögdil'i açar.
#   oturum.sh simge   normal masaüstünden bir kez açar, kapanınca masaüstüne döner
#   oturum.sh         masaüstü yerine yalnızca Ögdil; kapanınca menü gösterir
adres="http://localhost:48765/"          # değişirse eski kayıtlar görünmez
profil="$HOME/ogdil-profil"              # öğrenci kayıtları burada durur, silinmemeli
tarayici="$(cat /opt/ogdil/tarayici.txt)"

mkdir -p "$profil"

ogdil_ac() {
  # Sunucu hazır olana kadar en çok 30 saniye bekle.
  for _ in $(seq 60); do
    (exec 3<>/dev/tcp/127.0.0.1/48765) 2>/dev/null && break
    sleep 0.5
  done
  case "$tarayici" in
    *firefox*)
      cp /opt/ogdil/firefox-ayar.js "$profil/user.js"
      "$tarayici" --no-remote --profile "$profil" --kiosk "$adres" ;;
    *)
      "$tarayici" --kiosk --autoplay-policy=no-user-gesture-required --user-data-dir="$profil" --password-store=basic \
        --no-first-run --no-default-browser-check --disable-session-crashed-bubble "$adres" ;;
  esac
}

if [ "${1:-}" = "simge" ]; then
  ogdil_ac
  exit 0
fi

xset s off -dpms 2>/dev/null
xsetroot -solid '#1f55c4' 2>/dev/null
command -v xfwm4 >/dev/null && xfwm4 --compositor=off &

while true; do
  ogdil_ac
  secim=$(zenity --list --title="Ögdil" --text="Ne yapmak istersin?" --hide-header \
    --width=420 --height=300 --column="Seçim" \
    "Ögdil'i aç" "Bilgisayarı kapat" "Yönetici girişi")
  case "$secim" in
    "Bilgisayarı kapat") systemctl poweroff; sleep 60 ;;
    "Yönetici girişi") exit 0 ;;         # oturum biter, giriş ekranı gelir
    *) sleep 1 ;;
  esac
done
