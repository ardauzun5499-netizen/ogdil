package com.ogdil.app;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lenovo–telefon eşitlemesi: a tiny HTTP server for POST /esit, only while the teacher has turned it on.
 * It never reads the content: the page encrypts and checks every message with the pairing code
 * (AES-GCM, see "LENOVO–TELEFON EŞİTLEME" in index.html). Only devices on the same local network are answered,
 * so it works on the phone's own hotspot without internet. No Android classes here, so it can be tested on a PC.
 */
final class EsitSunucu {
    static final int PORT = 48766;
    private static final int EN_BUYUK = 8 * 1024 * 1024;

    /** Gives the body to the page and waits for its answer; "" if the code is wrong or the page did not answer. */
    interface Isleyici { String isle(String govde); }

    private final Isleyici isleyici;
    private ServerSocket soket;
    private ExecutorService havuz;

    EsitSunucu(Isleyici isleyici) { this.isleyici = isleyici; }

    synchronized boolean ac() {
        if (soket != null) return true;
        try {
            ServerSocket s = new ServerSocket();
            s.setReuseAddress(true);
            s.bind(new java.net.InetSocketAddress(PORT), 8);
            ExecutorService h = Executors.newFixedThreadPool(6);
            soket = s;
            havuz = h;
            Thread t = new Thread(() -> dinle(s, h), "ogdil-esit");
            t.setDaemon(true);
            t.start();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    synchronized void kapat() {
        if (soket != null) try { soket.close(); } catch (IOException ignored) { }
        if (havuz != null) havuz.shutdownNow();
        soket = null;
        havuz = null;
    }

    private void dinle(ServerSocket s, ExecutorService h) {
        while (!s.isClosed()) {
            try {
                Socket c = s.accept();
                if (!yerel(c.getInetAddress())) { c.close(); continue; }
                h.execute(() -> karsila(c));
            } catch (Exception e) {
                if (s.isClosed()) return;
            }
        }
    }

    /** The same Wi-Fi or hotspot only, never the mobile network. */
    private static boolean yerel(InetAddress a) {
        return a.isSiteLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress();
    }

    private void karsila(Socket c) {
        try (Socket s = c) {
            s.setSoTimeout(8000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String ilk = satir(in);
            int boy = 0;
            String kaynak = "";
            for (int n = 0; n < 60; n++) {
                String b = satir(in);
                if (b.isEmpty()) break;
                int iki = b.indexOf(':');
                if (iki < 0) continue;
                String ad = b.substring(0, iki).trim().toLowerCase(Locale.ROOT), deger = b.substring(iki + 1).trim();
                if (ad.equals("content-length")) try { boy = Integer.parseInt(deger); } catch (NumberFormatException e) { boy = -1; }
                if (ad.equals("origin")) kaynak = deger;
            }
            OutputStream out = s.getOutputStream();
            // Only Ögdil on a computer (http://localhost:…) may read the answer.
            boolean izinli = kaynak.matches("http://(localhost|127\\.0\\.0\\.1):\\d{2,5}");
            if (!ilk.startsWith("POST /esit ")) { yaz(out, "404 Not Found", "", kaynak, izinli); return; }
            if (!izinli) { yaz(out, "403 Forbidden", "", kaynak, false); return; }
            if (boy <= 0 || boy > EN_BUYUK) { yaz(out, "413 Payload Too Large", "", kaynak, true); return; }
            byte[] g = new byte[boy];
            int o = 0;
            while (o < boy) {
                int r = in.read(g, o, boy - o);
                if (r < 0) return;
                o += r;
            }
            String yanit = isleyici.isle(new String(g, StandardCharsets.US_ASCII));
            if (yanit == null || yanit.isEmpty()) {
                Thread.sleep(700); // slows down guessing the code
                yaz(out, "403 Forbidden", "", kaynak, true);
            } else {
                yaz(out, "200 OK", yanit, kaynak, true);
            }
        } catch (Exception ignored) { }
    }

    private static String satir(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0 && c != '\n') {
            if (c != '\r') b.write(c);
            if (b.size() > 8192) throw new IOException("uzun satir");
        }
        return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static void yaz(OutputStream out, String durum, String govde, String kaynak, boolean izinli) throws IOException {
        byte[] g = govde.getBytes(StandardCharsets.US_ASCII);
        String bas = "HTTP/1.1 " + durum + "\r\nContent-Type: text/plain\r\nContent-Length: " + g.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n"
                + (izinli ? "Access-Control-Allow-Origin: " + kaynak + "\r\nVary: Origin\r\n" : "") + "\r\n";
        out.write(bas.getBytes(StandardCharsets.US_ASCII));
        out.write(g);
        out.flush();
    }

    /** "interface|address" of every local network the phone is on, its own hotspot first. */
    static List<String> adresler() {
        List<String> once = new ArrayList<>(), sonra = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                String ad = n.getName();
                if (ad.startsWith("rmnet") || ad.startsWith("ccmni") || ad.startsWith("tun")) continue; // mobile data, VPN
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    (ad.startsWith("wlan0") ? sonra : once).add(ad + "|" + a.getHostAddress());
                }
            }
        } catch (Exception ignored) { }
        once.addAll(sonra);
        return once;
    }
}
