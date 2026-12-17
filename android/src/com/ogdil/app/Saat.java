package com.ogdil.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Akıllı saat desteği (Redmi Watch / Band gibi Bluetooth ile arama yapabilen saatler).
 * Saat telefona Bluetooth kulaklık (HFP) olarak bağlıysa:
 *  - ÖGDİL dinlerken telefonun mikrofonu yerine saatin mikrofonunu kullanır (Bluetooth SCO);
 *    hem Google'ın tanıyıcısı hem de çevrimdışı Vosk bu sesi duyar.
 *  - "Söyle: …" ve "Doğru / Tekrar dene" bildirimleri gönderir. Saatin uygulaması
 *    (Mi Fitness) telefon bildirimlerini saate aktardığı için bunlar saatte de görünür.
 * Saat bağlı değilse hiçbir şey değişmez: telefonun kendi mikrofonu kullanılır.
 */
final class Saat {
    private static final String TAG = "OgdilSaat";
    private static final String KANAL = "saat";
    private static final int BILDIRIM = 7301;
    /** Saatin mikrofonu bu kadar sürede bağlanmazsa telefonun mikrofonuyla devam edilir. */
    private static final long BEKLEME_MS = 4000;

    private final Context ctx;
    private final AudioManager am;
    private final NotificationManager nm;
    private final Handler ui = new Handler(Looper.getMainLooper());

    /** Saatin mikrofonu açık (bu dinleme saatten yapılıyor). */
    private boolean acik;
    /** SCO (or the communication device) was asked for, so kapat() must undo it. */
    private boolean scoIstendi;
    private int eskiMod = AudioManager.MODE_NORMAL;
    private BroadcastReceiver alici;
    private Runnable bekleyen;
    private final Runnable zamanAsimi = () -> {
        Log.w(TAG, "SCO did not connect, using the phone's microphone");
        Runnable r = bekleyen;
        kapat();
        if (r != null) r.run();
    };

    Saat(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        am = (AudioManager) this.ctx.getSystemService(Context.AUDIO_SERVICE);
        nm = (NotificationManager) this.ctx.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    /** Bluetooth ile konuşulabilen bir saat (ya da kulaklık) bağlı mı? */
    boolean bagli() {
        return scoAygiti() != null;
    }

    /** Bağlı saatin adı (ör. "Redmi Watch 5"), yoksa "". */
    String ad() {
        AudioDeviceInfo d = scoAygiti();
        CharSequence n = d == null ? null : d.getProductName();
        return n == null ? "" : n.toString();
    }

    /**
     * Telefonda bir saat/bant uygulaması (Mi Fitness, Zepp Life) var mı? Varsa mikrofonsuz
     * bantlara da (ör. Smart Band 8 Active) bildirim gider; öğrenci telefona konuşur.
     * Kapatmak için: Ayarlar → Uygulamalar → Ögdil → Bildirimler → "Akıllı saat".
     */
    boolean bantUygulamasi() {
        for (String p : new String[]{"com.xiaomi.wearable", "com.mi.health", "com.xiaomi.hm.health"}) {
            try {
                ctx.getPackageManager().getPackageInfo(p, 0);
                return true;
            } catch (Exception ignored) { }
        }
        return false;
    }

    /** Bu dinleme saatin mikrofonuyla mı yapılıyor? */
    boolean dinliyor() {
        return acik;
    }

    private AudioDeviceInfo scoAygiti() {
        if (am == null) return null;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return d;
        }
        return null;
    }

    /**
     * Saat bağlıysa onun mikrofonunu açar, sonra r'yi çalıştırır.
     * Saat yoksa ya da mikrofonu açılamazsa r hemen (telefonun mikrofonuyla) çalışır.
     */
    void ac(Runnable r) {
        ui.removeCallbacks(zamanAsimi);
        bekleyen = null;
        if (am == null || !bagli()) {
            // No watch with a microphone: leave the phone's audio routing alone.
            if (acik || alici != null) kapat();
            r.run();
            return;
        }
        if (acik) {
            r.run();
            return;
        }
        try {
            scoIstendi = true;
            eskiMod = am.getMode();
            am.setMode(AudioManager.MODE_IN_COMMUNICATION);
            if (Build.VERSION.SDK_INT >= 31) {
                AudioDeviceInfo hedef = null;
                for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                    if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) { hedef = d; break; }
                }
                if (hedef == null || !am.setCommunicationDevice(hedef)) throw new IllegalStateException("no SCO device");
                acik = true;
                // The route takes a moment to switch to the watch.
                ui.postDelayed(r, 700);
                return;
            }
            bekleyen = r;
            alici = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    if (isInitialStickyBroadcast()) return;
                    int s = i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1);
                    if (s == AudioManager.SCO_AUDIO_STATE_CONNECTED && bekleyen != null) {
                        ui.removeCallbacks(zamanAsimi);
                        Runnable x = bekleyen;
                        bekleyen = null;
                        acik = true;
                        Log.i(TAG, "listening through the watch: " + ad());
                        x.run();
                    }
                }
            };
            ctx.registerReceiver(alici, new IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED));
            startSco();
            ui.postDelayed(zamanAsimi, BEKLEME_MS);
        } catch (Throwable t) {
            Log.e(TAG, "watch microphone failed", t);
            Runnable x = bekleyen != null ? bekleyen : r;
            kapat();
            x.run();
        }
    }

    @SuppressWarnings("deprecation")
    private void startSco() {
        am.startBluetoothSco();
        am.setBluetoothScoOn(true);
    }

    /** Saatin mikrofonunu kapatır; ses yeniden telefona döner. */
    @SuppressWarnings("deprecation")
    void kapat() {
        ui.removeCallbacks(zamanAsimi);
        bekleyen = null;
        if (alici != null) {
            try { ctx.unregisterReceiver(alici); } catch (Throwable ignored) { }
            alici = null;
        }
        boolean vardi = acik;
        acik = false;
        // Nothing was turned on: do not touch the audio routing (it disturbed the phone's own mic).
        if (am == null || !(vardi || scoIstendi)) return;
        scoIstendi = false;
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                am.clearCommunicationDevice();
            } else {
                am.setBluetoothScoOn(false);
                am.stopBluetoothSco();
            }
            if (vardi || am.getMode() == AudioManager.MODE_IN_COMMUNICATION) am.setMode(eskiMod);
        } catch (Throwable t) {
            Log.e(TAG, "closing the watch microphone failed", t);
        }
    }

    // ---------------------------------------------------------------- Bildirimler (saatte görünür)

    /** Konuşulacak yer: saatin mikrofonu açıksa "saate", değilse (mikrofonsuz bant) "telefona". */
    private String yer = "telefona";

    /**
     * Bir dinleme başlıyor. Mikrofonlu saat: saate "⌚ Saate söyle: elma" gider.
     * Mikrofonsuz bant (Smart Band 8 Active): öğrenci telefona konuşur, banta şimdi bir şey gitmez;
     * yalnızca yanlış söylerse bildirim gider ve bant titrer (sonuc()).
     */
    void soyle(String cumle) {
        boolean saatMik = acik;
        yer = saatMik ? "saate" : "telefona";
        // Bant: the last "yanlış" stays until it times out; cancelling it here pulled it off the band
        // a second later, before the student could read it.
        if (!saatMik) return;
        if (cumle == null || cumle.trim().isEmpty()) bildir("⌚ Dinliyorum", "Şimdi saate söyle.");
        else bildir("⌚ Saate söyle:", cumle.trim());
    }

    /**
     * Sonuç, sayfanın kendi puanıyla (sim; ≥ .8 doğru). Bantta (öğrenci telefona konuştu) yalnızca
     * yanlış söyleyince bildirim gider ve bant titrer; doğru ya da duyulamadıysa bant sessiz kalır.
     * Mikrofonlu saatte her sonuç gösterilir.
     */
    void sonuc(String duyulan, double puan, String beklenen) {
        boolean bant = !"saate".equals(yer);
        String d = duyulan == null ? "" : duyulan.trim();
        String b = beklenen == null ? "" : beklenen.trim();
        if (d.isEmpty()) {
            if (!bant) bildir("🔇 Sesini duyamadım", "Tekrar dene: saate biraz daha yakından ve yüksek sesle söyle.");
            return;
        }
        if (b.isEmpty() || puan < 0) {
            if (!bant) bildir("👂 Duyduğum", d);
            return;
        }
        // 6. sınıf dönütü: sayfadaki konuşma dönütüyle aynı, cesaret veren dil (micRun: Harika telaffuz /
        // Çok yaklaştın / Önce dinle, sonra yavaşça söyle). Davranış aynı: bantta yalnızca doğru olmayan
        // söyleyişte bildirim gider ve bant titrer.
        if (puan >= .8) {
            if (bant) temizle(); else bildir("⭐ Harika telaffuz!", d);
            return;
        }
        if (puan >= .55) bildir("🟡 Çok yaklaştın!", "Bir kez daha söyle: " + b + "\nDuyduğum: " + d);
        else bildir("🔁 Bir daha deneyelim", "Önce dinle, sonra yavaşça söyle: " + b + "\nDuyduğum: " + d);
    }

    /** Each notification gets a new id: the band vibrates for a new one, but an update of the same id may stay silent. */
    private int sira;
    private int sonId = -1;

    void temizle() {
        if (nm != null && sonId >= 0) nm.cancel(sonId);
        sonId = -1;
    }

    private void bildir(String baslik, String metin) {
        if (nm == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(KANAL) == null) {
                NotificationChannel ch = new NotificationChannel(KANAL, "Akıllı saat", NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("Konuşma alıştırmalarında saate giden “Söyle” ve “Doğru / Tekrar dene” bildirimleri.");
                ch.setSound(null, null);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            Intent ac = new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, 0, ac,
                    PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            @SuppressWarnings("deprecation")
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, KANAL) : new Notification.Builder(ctx);
            b.setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(baslik)
                    .setContentText(metin)
                    .setStyle(new Notification.BigTextStyle().bigText(metin))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .setCategory(Notification.CATEGORY_MESSAGE)
                    .setShowWhen(true)
                    .setWhen(System.currentTimeMillis());
            if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(60_000);
            int id = BILDIRIM + (sira++ % 20);
            nm.notify(id, b.build());
            // Only the newest stays (on the phone and the band).
            if (sonId >= 0 && sonId != id) nm.cancel(sonId);
            sonId = id;
        } catch (Throwable t) {
            Log.e(TAG, "notification failed", t);
        }
    }
}
