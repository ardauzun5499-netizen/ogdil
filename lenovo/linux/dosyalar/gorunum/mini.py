#!/usr/bin/python3
"""Ögdil OS mini araç: masaüstünde saat, takvim ve not kutusu.

Ögdil uygulamasından ayrıdır, onun dosyalarına ve kayıtlarına dokunmaz.
Not, kullanıcının ~/.local/share/ogdil-os/not.txt dosyasında durur.
"""
import os
from datetime import datetime

import gi

gi.require_version("Gtk", "3.0")
from gi.repository import Gdk, Gio, GLib, Gtk  # noqa: E402

AYLAR = ("Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz",
         "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık")
GUNLER = ("Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi", "Pazar")
NOT = os.path.join(GLib.get_user_data_dir(), "ogdil-os", "not.txt")

STIL = b"""
window.mini { background-color: #13337a; }
.mini label { color: #ffffff; }
.mini .saat { font-size: 40px; font-weight: bold; }
.mini .tarih { color: #f5b51f; font-size: 15px; font-weight: bold; }
.mini calendar { background-color: #173e90; color: #ffffff; border: none; padding: 4px; }
.mini calendar.header { background-color: #173e90; color: #ffffff; border: none; }
.mini calendar:selected { background-color: #f5b51f; color: #13337a; }
.mini calendar:indeterminate { color: #6f93dc; }
.mini textview, .mini textview text { background-color: #ffffff; color: #13337a; }
.mini button.kapat { background: none; border: none; box-shadow: none; color: #ffffff; padding: 2px 8px; }
"""


class Pencere(Gtk.ApplicationWindow):
    def __init__(self, uygulama):
        super().__init__(application=uygulama, title="Ögdil OS mini araç")
        self.get_style_context().add_class("mini")
        self.set_decorated(False)
        self.set_resizable(False)
        self.set_skip_taskbar_hint(True)
        self.set_skip_pager_hint(True)
        self.set_keep_below(True)      # açık pencerelerin arkasında, masaüstünün önünde durur
        self.set_focus_on_map(False)
        self.stick()

        kutu = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8, margin=14)
        self.add(kutu)

        ust = Gtk.Box(spacing=8)
        self.saat = Gtk.Label(xalign=0)
        self.saat.get_style_context().add_class("saat")
        ust.pack_start(self.saat, True, True, 0)
        kapat = Gtk.Button(label="×", valign=Gtk.Align.START)
        kapat.get_style_context().add_class("kapat")
        kapat.set_tooltip_text("Kapat (menüden yeniden açılır)")
        kapat.connect("clicked", lambda _d: self.close())
        ust.pack_end(kapat, False, False, 0)
        kutu.pack_start(ust, False, False, 0)

        self.tarih = Gtk.Label(xalign=0)
        self.tarih.get_style_context().add_class("tarih")
        kutu.pack_start(self.tarih, False, False, 0)

        self.takvim = Gtk.Calendar()
        kutu.pack_start(self.takvim, False, False, 0)

        kutu.pack_start(Gtk.Label(label="Notlarım", xalign=0), False, False, 0)
        self.yazi = Gtk.TextView(wrap_mode=Gtk.WrapMode.WORD_CHAR, left_margin=6,
                                 right_margin=6, top_margin=6, bottom_margin=6)
        self.yazi.set_accepts_tab(False)
        kaydir = Gtk.ScrolledWindow(hscrollbar_policy=Gtk.PolicyType.NEVER)
        kaydir.set_size_request(260, 96)
        kaydir.add(self.yazi)
        kutu.pack_start(kaydir, False, False, 0)

        self.bekleyen = 0
        self.yazilabilir = True
        self.notu_oku()
        self.yazi.get_buffer().connect("changed", self.degisti)
        self.connect("delete-event", self.kapaniyor)

        self.gun = None
        self.yenile()
        GLib.timeout_add_seconds(1, self.yenile)

    def yenile(self):
        simdi = datetime.now()
        self.saat.set_text(simdi.strftime("%H:%M"))
        if simdi.date() != self.gun:   # gün değişince takvim de bugüne gelir
            self.gun = simdi.date()
            self.tarih.set_text(f"{simdi.day} {AYLAR[simdi.month - 1]} {simdi.year}, {GUNLER[simdi.weekday()]}")
            self.takvim.select_month(simdi.month - 1, simdi.year)
            self.takvim.select_day(simdi.day)
        return True

    def notu_oku(self):
        try:
            with open(NOT, encoding="utf-8") as f:
                self.yazi.get_buffer().set_text(f.read())
        except FileNotFoundError:
            pass
        except (OSError, UnicodeDecodeError):
            # Okunamayan notun üstüne boş yazmamak için kutu kilitlenir.
            self.yazilabilir = False
            self.yazi.set_editable(False)
            self.yazi.get_buffer().set_text("Not dosyası okunamadı.")

    def degisti(self, _tampon):
        if self.bekleyen:
            GLib.source_remove(self.bekleyen)
        self.bekleyen = GLib.timeout_add(800, self.notu_yaz)

    def notu_yaz(self):
        self.bekleyen = 0
        if self.yazilabilir:
            t = self.yazi.get_buffer()
            metin = t.get_text(t.get_start_iter(), t.get_end_iter(), True)
            try:
                os.makedirs(os.path.dirname(NOT), exist_ok=True)
                with open(NOT + ".yeni", "w", encoding="utf-8") as f:
                    f.write(metin)
                os.replace(NOT + ".yeni", NOT)
            except OSError as hata:
                print("Not kaydedilemedi:", hata)
        return False

    def kapaniyor(self, *_):
        if self.bekleyen:
            GLib.source_remove(self.bekleyen)
            self.notu_yaz()
        return False

    def yerlestir(self):
        # Solda simgeler, sağda duvar kâğıdındaki logo var: araç ikisinin arasında durur.
        ekran = Gdk.Display.get_default()
        monitor = ekran.get_primary_monitor() or ekran.get_monitor(0)
        alan = monitor.get_workarea()
        en = self.get_preferred_size()[1].width
        self.move(alan.x + max(0, int(alan.width * 0.62) - en), alan.y + 24)


class Mini(Gtk.Application):
    def __init__(self):
        super().__init__(application_id="org.ogdil.Mini", flags=Gio.ApplicationFlags.FLAGS_NONE)

    def do_activate(self):
        if self.get_active_window():   # zaten açıksa ikincisi açılmaz
            return
        stil = Gtk.CssProvider()
        stil.load_from_data(STIL)
        Gtk.StyleContext.add_provider_for_screen(
            Gdk.Screen.get_default(), stil, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)
        pencere = Pencere(self)
        pencere.get_child().show_all()
        pencere.yerlestir()
        pencere.show()


if __name__ == "__main__":
    Mini().run(None)
