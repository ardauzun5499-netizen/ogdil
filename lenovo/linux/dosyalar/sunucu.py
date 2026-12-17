#!/usr/bin/env python3
# Ögdil'i yalnızca bu bilgisayara (127.0.0.1:48765) sunar. İnternet gerekmez, ağa açılmaz.
#   python3 sunucu.py UYGULAMA_KLASORU
# /esit-bul: aynı ağda Ögdil'i açık olan telefonun yerini bulur (karekodla eşleşme ve kumanda için).
import concurrent.futures
import fcntl
import http.server
import json
import re
import socket
import struct
import sys

KAPI = 48765        # değişirse eski kayıtlar görünmez
TELEFON = 48766
YEREL = re.compile(r"^(10|192\.168|172\.(1[6-9]|2\d|3[01]))\.[\d.]+$")


def ag_gecitleri():
    # Telefonun kendi ağında (erişim noktası) ağ geçidi telefonun kendisidir.
    sonuc = []
    with open("/proc/net/route") as f:
        for satir in f.readlines()[1:]:
            p = satir.split()
            if len(p) > 2 and p[1] == "00000000":
                sonuc.append(socket.inet_ntoa(struct.pack("<L", int(p[2], 16))))
    return sonuc


def kendi_adresleri():
    sonuc = []
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
        for _, ad in socket.if_nameindex():
            try:
                y = fcntl.ioctl(s.fileno(), 0x8915, struct.pack("256s", ad.encode()[:15]))  # SIOCGIFADDR
                sonuc.append(socket.inet_ntoa(y[20:24]))
            except OSError:
                pass
    return sonuc


def acik_mi(adres):
    try:
        with socket.create_connection((adres, TELEFON), timeout=1.2):
            return adres
    except OSError:
        return None


def telefon_bul(hepsi):
    aday = [a for a in ag_gecitleri() if YEREL.match(a)]
    if hepsi:
        for a in kendi_adresleri():
            if YEREL.match(a):
                bas = a.rsplit(".", 1)[0]
                aday += ["%s.%d" % (bas, i) for i in range(1, 255) if "%s.%d" % (bas, i) != a]
    aday = list(dict.fromkeys(aday))[:800]
    if not aday:
        return []
    with concurrent.futures.ThreadPoolExecutor(min(128, len(aday))) as h:
        return [a for a in h.map(acik_mi, aday) if a]


class Ogdil(http.server.SimpleHTTPRequestHandler):
    def do_GET(self):
        yol, _, soru = self.path.partition("?")
        if yol != "/esit-bul":
            return super().do_GET()
        # Bu başlığı yalnızca Ögdil'in kendi sayfası gönderebilir; başka bir site adresleri öğrenemez.
        if self.headers.get("X-Ogdil") != "1":
            return self.send_error(403)
        try:
            bulunan = telefon_bul(soru == "hepsi")
        except Exception:
            bulunan = []
        govde = json.dumps(bulunan).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(govde)))
        self.end_headers()
        self.wfile.write(govde)

    def list_directory(self, path):
        self.send_error(404)

    def end_headers(self):
        self.send_header("Cache-Control", "no-cache")
        super().end_headers()

    def log_message(self, *a):
        pass


if __name__ == "__main__":
    klasor = sys.argv[1]
    http.server.ThreadingHTTPServer(
        ("127.0.0.1", KAPI), lambda *a: Ogdil(*a, directory=klasor)
    ).serve_forever()
