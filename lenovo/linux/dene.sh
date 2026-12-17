#!/bin/bash
# Ögdil'i kurmadan ve internetsiz dener. Bilgisayarda hiçbir şeyi değiştirmez; kayıtlar saklanmaz.
#   bash dene.sh
cd "$(dirname "$0")/dosyalar" || exit 1
hazir() { (exec 3<>/dev/tcp/127.0.0.1/48765) 2>/dev/null; }
bekle() { for _ in $(seq 20); do hazir && return 0; sleep 0.5; done; return 1; }

sunucu=""
trap '[ -n "$sunucu" ] && kill "$sunucu" 2>/dev/null' EXIT
if ! hazir; then
  python3 sunucu.py uygulama >/dev/null 2>&1 &
  sunucu=$!
  if ! bekle; then
    # Yedek: telefonu arayamaz ama Ögdil açılır.
    echo "Not: telefonla bağlantı bu denemede çalışmayacak."
    kill "$sunucu" 2>/dev/null
    python3 -m http.server 48765 --bind 127.0.0.1 --directory uygulama >/dev/null 2>&1 &
    sunucu=$!
    bekle || { echo "DURDU: Ögdil'in sunucusu açılmadı."; exit 1; }
  fi
fi

profil="$(mktemp -d)"
cp firefox-ayar.js "$profil/user.js"
echo "Ögdil açılıyor (internetsiz). Kapatmak için Alt + F4."
firefox --new-instance --profile "$profil" --kiosk http://localhost:48765/
