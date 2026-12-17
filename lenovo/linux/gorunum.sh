#!/bin/bash
# Linux Mint Xfce'ye Ögdil OS görünümünü verir.
#   sudo bash gorunum.sh           duvar kâğıdı, menü, mini araç, giriş ekranı, açılış ekranı, sistem adı
#   sudo bash gorunum.sh geri-al   Mint'in kendi görünümüne döner
# USB'den denerken (kurulu değilken) yalnızca duvar kâğıdı, menü, mini araç ve Ögdil simgesi gelir.
# Wi-Fi ve Bluetooth'u da açar (baglanti.sh); geri-al bunları kapatmaz.
# Ögdil uygulamasının dosyalarına ve kayıtlarına dokunmaz.
# Altyapı Linux Mint olarak kalır, güncellemeler etkilenmez. İnternet gerekmez.
set -euo pipefail

burasi="$(cd "$(dirname "$0")" && pwd)"
kaynak="$burasi/dosyalar/gorunum"
resim=/usr/share/backgrounds/ogdil-os
eski=/var/lib/ogdil-os                     # değişmeden önceki ayarlar burada saklanır
tema=/usr/share/plymouth/themes/ogdil-os
giris=/etc/lightdm/slick-greeter.conf
araclar=/usr/share/ogdil-os
mini_menu=/usr/share/applications/ogdil-mini.desktop
mini_oto=/etc/xdg/autostart/ogdil-mini.desktop
kisi="${SUDO_USER:-}"

dur() { echo "DURDU: $1" >&2; exit 1; }

[ "$(id -u)" -eq 0 ] || dur "Başına sudo yaz: sudo bash gorunum.sh"
case "${1:-}" in ""|geri-al) ;; *) dur "Bilinmeyen seçenek: $1" ;; esac
if [ -z "$kisi" ] || [ "$kisi" = root ]; then dur "Kendi kullanıcınla aç ve sudo ile çalıştır."; fi

# Masaüstü ayarları kullanıcının kendi oturumunda değişir.
kisi_ile() {
  sudo -H -u "$kisi" DISPLAY="${DISPLAY:-:0}" \
    DBUS_SESSION_BUS_ADDRESS="unix:path=/run/user/$(id -u "$kisi")/bus" "$@" </dev/null
}

# ayarla KANAL ÖZELLİK TÜR DEĞER: eski değeri bir kez saklar, yenisini yazar.
ayarla() {
  local onceki
  if ! grep -qsF "$1"$'\t'"$2"$'\t' "$eski/masaustu.txt"; then
    onceki="$(kisi_ile xfconf-query -c "$1" -p "$2" 2>/dev/null)" || onceki=YOK
    printf '%s\t%s\t%s\t%s\n' "$1" "$2" "$3" "$onceki" >> "$eski/masaustu.txt"
  fi
  kisi_ile xfconf-query -c "$1" -p "$2" -n -t "$3" -s "$4"
}

if [ "${1:-}" = "geri-al" ]; then
  if [ -f "$eski/masaustu.txt" ]; then
    while IFS=$'\t' read -r kanal ozellik tur deger; do
      if [ "$deger" = YOK ]; then
        kisi_ile xfconf-query -c "$kanal" -p "$ozellik" -r || true
      else
        kisi_ile xfconf-query -c "$kanal" -p "$ozellik" -n -t "$tur" -s "$deger" || true
      fi
    done < "$eski/masaustu.txt"
  fi
  if [ -f "$eski/slick-greeter.conf" ]; then
    cp -a "$eski/slick-greeter.conf" "$giris"
  elif [ -f "$eski/giris-yoktu" ]; then
    rm -f "$giris"
  fi
  if [ -e "$eski/os-release" ] || [ -L "$eski/os-release" ]; then
    cp -a --remove-destination "$eski/os-release" /etc/os-release
  fi
  if [ -d "$tema" ]; then
    update-alternatives --remove default.plymouth "$tema/ogdil-os.plymouth"
    rm -rf "$tema"
    update-initramfs -u
  fi
  # Mini araç kalkar, yazdığın not (~/.local/share/ogdil-os/not.txt) silinmez.
  rm -f "$mini_menu" "$mini_oto"
  rm -rf "$eski" "$resim" "$araclar"
  echo "Tamam. Mint'in kendi görünümü geri geldi. Yeniden başlat."
  exit 0
fi

# --- Kontroller: buraya kadar hiçbir şey değişmez ---
for d in duvar simge zemin acilis dolu yolcu selam veda; do
  [ -f "$kaynak/$d.png" ] || dur "dosyalar/gorunum/$d.png eksik. Paketin tamamını kopyala."
done
[ -f "$kaynak/acilis.script" ] || dur "dosyalar/gorunum/acilis.script eksik. Paketin tamamını kopyala."
[ -f "$kaynak/mini.py" ] || dur "dosyalar/gorunum/mini.py eksik. Paketin tamamını kopyala."
[ -f "$burasi/baglanti.sh" ] || dur "baglanti.sh eksik. Paketin tamamını kopyala."
command -v xfconf-query >/dev/null || dur "Bu paket Linux Mint Xfce için hazırlandı."
grep -qs '^ID=linuxmint' /usr/lib/os-release || dur "Bu sistem Linux Mint değil."
canli=""
if grep -q 'boot=casper' /proc/cmdline; then canli=evet; fi

echo "Bu bilgisayarın görünümü Ögdil OS olacak. Dosyalara ve programlara dokunulmaz."
echo "Wi-Fi ve Bluetooth açılacak, gerekirse Wi-Fi sürücüsü USB'den kurulacak."
read -r -p "Devam etmek için EVET yaz: " cevap
case "$cevap" in EVET|evet|Evet) ;; *) echo "Vazgeçildi, hiçbir şey değişmedi."; exit 0 ;; esac

mkdir -p "$eski" "$resim"
touch "$eski/masaustu.txt"
install -m 644 "$kaynak/duvar.png" "$kaynak/simge.png" "$resim/"
chmod 755 "$resim"

# --- Duvar kâğıdı: bağlı her ekran ve kayıtlı her çalışma alanı ---
yollar="$(
  kisi_ile xfconf-query -c xfce4-desktop -l 2>/dev/null | grep '/last-image$' | sed 's|/last-image$||' || true
  kisi_ile xrandr --listactivemonitors 2>/dev/null | awk 'NR>1 {print $NF}' | while read -r e; do
    for i in 0 1 2 3; do echo "/backdrop/screen0/monitor$e/workspace$i"; done
  done || true
)"
if [ -z "$yollar" ]; then
  echo "Not: ekran bulunamadı, duvar kâğıdını elle seç: $resim/duvar.png"
else
  while read -r y; do
    ayarla xfce4-desktop "$y/last-image" string "$resim/duvar.png"
    ayarla xfce4-desktop "$y/image-style" int 5
  done < <(sort -u <<< "$yollar")
fi

# --- Menü düğmesi ---
menuler="$(kisi_ile xfconf-query -c xfce4-panel -l -v 2>/dev/null | awk '$2 == "whiskermenu" {print $1}' || true)"
for m in $menuler; do
  ayarla xfce4-panel "$m/button-icon" string "$resim/simge.png"
  ayarla xfce4-panel "$m/button-title" string "Ögdil OS"
  ayarla xfce4-panel "$m/show-button-title" bool true
done

# --- Mini araç: saat, takvim, not kutusu. Ögdil'den ayrı bir programdır. ---
mkdir -p "$araclar"
install -m 644 "$kaynak/mini.py" "$araclar/mini.py"
chmod 755 "$araclar"
cat > "$mini_menu" <<EOF
[Desktop Entry]
Type=Application
Name=Mini araç
Comment=Saat, takvim ve not kutusu
Exec=/usr/bin/python3 $araclar/mini.py
Icon=$resim/simge.png
Terminal=false
Categories=Utility;
EOF
chmod 644 "$mini_menu"
mkdir -p "$(dirname "$mini_oto")"
install -m 644 "$mini_menu" "$mini_oto"
echo "OnlyShowIn=XFCE;" >> "$mini_oto"
kisi_ile setsid -f /usr/bin/python3 "$araclar/mini.py" >/dev/null 2>&1 \
  || echo "Not: mini araç şimdi açılmadı, oturumu yeniden açınca gelir."

# --- Wi-Fi ve Bluetooth: sorun çıkarsa görünüm yine tamamlanır ---
bash "$burasi/baglanti.sh" </dev/null || echo "Not: bağlantı adımı tamamlanmadı. Sonra dene: sudo bash baglanti.sh"

if [ -n "$canli" ]; then
  # Denemede Ögdil kurulu değildir: simge, hiçbir şey kurmayan dene.sh'yi açar.
  m="$(kisi_ile xdg-user-dir DESKTOP)" || m=""
  if [ -n "$m" ] && [ -d "$m" ]; then
    gecici="$(mktemp)"
    cat > "$gecici" <<EOF
[Desktop Entry]
Type=Application
Name=Ögdil
Comment=Türkçe öğrenme uygulaması (deneme)
Exec=bash "$burasi/dene.sh"
Icon=$burasi/dosyalar/ogdil.png
Terminal=false
EOF
    install -o "$kisi" -g "$(id -gn "$kisi")" -m 755 "$gecici" "$m/ogdil.desktop"
    rm -f "$gecici"
    kisi_ile gio set -t string "$m/ogdil.desktop" metadata::xfce-exe-checksum \
      "$(sha256sum "$m/ogdil.desktop" | cut -d' ' -f1)" 2>/dev/null || true
  fi
  echo
  echo "Deneme: duvar kâğıdı, menü, mini araç ve Ögdil simgesi geldi. Giriş ve açılış ekranı kurulumdan sonra gelir."
  exit 0
fi

# --- Giriş ekranı ---
if [ -f /usr/share/xgreeters/slick-greeter.desktop ]; then
  if [ ! -e "$eski/slick-greeter.conf" ] && [ ! -e "$eski/giris-yoktu" ]; then
    if [ -f "$giris" ]; then cp -a "$giris" "$eski/slick-greeter.conf"; else touch "$eski/giris-yoktu"; fi
  fi
  python3 - "$giris" "$resim/duvar.png" <<'PY'
import configparser, sys
dosya, duvar = sys.argv[1:]
c = configparser.ConfigParser(interpolation=None)
c.optionxform = str
c.read(dosya, encoding="utf-8")
if not c.has_section("Greeter"):
    c.add_section("Greeter")
c["Greeter"]["background"] = duvar
c["Greeter"]["draw-user-backgrounds"] = "false"
with open(dosya, "w", encoding="utf-8") as f:
    c.write(f, space_around_delimiters=False)
PY
  chmod 644 "$giris"
else
  echo "Not: giriş ekranı farklı bir programla geliyor, değiştirilmedi."
fi

# --- Sistem adı: yalnızca görünen ad. ID değişmez, yoksa güncellemeler bozulur. ---
if [ ! -e "$eski/os-release" ] && [ ! -L "$eski/os-release" ]; then
  cp -a /etc/os-release "$eski/os-release"
fi
yeni="$(mktemp)"
sed -E 's/^PRETTY_NAME="?([^"]*)"?$/PRETTY_NAME="Ögdil OS (\1)"/' /usr/lib/os-release > "$yeni"
grep -q '^PRETTY_NAME="Ögdil OS (' "$yeni" || dur "Sistem adı yazılamadı, eski ad duruyor."
chmod 644 "$yeni"
cp --remove-destination "$yeni" /etc/os-release
rm -f "$yeni"

# --- Açılış ekranı ---
if grep -qsE '^[[:space:]]*[^#[:space:]]' /etc/crypttab; then
  echo "Not: disk şifreli, açılışta şifre kutusu görünsün diye açılış ekranı değiştirilmedi."
elif [ -z "$(find /usr/lib -path '*plymouth/script.so' 2>/dev/null)" ]; then
  echo "Not: açılış ekranı parçası bulunamadı, Mint'in açılış ekranı kaldı."
else
  mkdir -p "$tema"
  install -m 644 "$kaynak/"{zemin,acilis,dolu,yolcu,selam,veda}.png "$tema/"
  cat > "$tema/ogdil-os.plymouth" <<EOF
[Plymouth Theme]
Name=Ogdil OS
Description=Ogdil OS acilis ekrani
ModuleName=script

[script]
ImageDir=$tema
ScriptFile=$tema/ogdil-os.script
EOF
  install -m 644 "$kaynak/acilis.script" "$tema/ogdil-os.script"
  update-alternatives --install /usr/share/plymouth/themes/default.plymouth default.plymouth "$tema/ogdil-os.plymouth" 50
  update-alternatives --set default.plymouth "$tema/ogdil-os.plymouth"
  update-initramfs -u
fi

echo
if [ ! -f /usr/share/applications/ogdil.desktop ]; then
  echo "Ögdil masaüstünde yok. Eklemek için: sudo bash kur.sh"
fi
echo "Tamam. Yeniden başlatınca Ögdil OS açılacak."
echo "Geri dönmek için: sudo bash gorunum.sh geri-al"
