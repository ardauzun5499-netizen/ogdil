package com.ogdil.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;
import org.vosk.android.StorageService;

import java.util.Locale;

/**
 * Speech recognition without internet: Vosk with the small Turkish model in assets/vosk-tr.
 * The first time, the model is copied out of the APK into the app's storage (about 60 MB).
 * When the page knows the sentence the student should say (a "hint"), the recognizer only
 * listens for that sentence's words; this makes the small model much more accurate.
 * Events go to the page as lstart / lpart / lfinal / lerr, like Google's recognizer.
 */
final class OfflineDinleme {

    interface Olay { void olay(String ev, String arg); }

    private static final float HZ = 16000f;
    private static final Locale TR = new Locale("tr", "TR");

    private final Context ctx;
    private final Olay out;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private Model model;
    private boolean yukleniyor;
    private boolean hata;
    private Runnable bekleyen;

    private SpeechService svc;
    private Recognizer rec;
    private boolean bitti;
    private String son = "";
    /** Vosk heard speech that was not a word of the sentence ([unk]). */
    private boolean bilinmeyen;

    OfflineDinleme(Context ctx, Olay out) {
        this.ctx = ctx.getApplicationContext();
        this.out = out;
    }

    /** Copies the model out of the APK (first run only) and loads it, in the background. */
    void hazirla() {
        if (model != null || yukleniyor) return;
        yukleniyor = true;
        hata = false;
        final long t0 = System.currentTimeMillis();
        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            StorageService.unpack(ctx, "vosk-tr", "vosk-tr", m -> {
                Log.i(TAG, "model ready in " + (System.currentTimeMillis() - t0) + " ms");
                model = m;
                yukleniyor = false;
                Runnable r = bekleyen;
                bekleyen = null;
                if (r != null) r.run();
            }, e -> { Log.e(TAG, "model failed", e); modelYok(); });
        } catch (Throwable t) {
            Log.e(TAG, "vosk failed", t);
            modelYok();
        }
    }

    private static final String TAG = "OgdilSes";

    private void modelYok() {
        yukleniyor = false;
        hata = true;
        if (bekleyen != null) {
            bekleyen = null;
            out.olay("lerr", "hata");
        }
    }

    /** Starts listening. hint: the sentence the student should say, or "" for free speech. */
    void basla(String hint) {
        bekleyen = null;
        temizle();
        if (model == null) {
            if (hata) { out.olay("lerr", "hata"); return; }
            bekleyen = () -> basla(hint);
            hazirla();
            return;
        }
        try {
            String g = gramer(hint);
            rec = g == null ? new Recognizer(model, HZ) : new Recognizer(model, HZ, g);
            svc = new SpeechService(rec, HZ);
            bitti = false;
            son = "";
            bilinmeyen = false;
            if (!svc.startListening(new Dinleyici(++oturum), 8000)) throw new IllegalStateException("mikrofon");
            out.olay("lstart", "");
        } catch (Throwable t) {
            Log.e(TAG, "listen failed", t);
            temizle();
            out.olay("lerr", "hata");
        }
    }

    /** Stops listening; the page then gets what was heard so far. */
    void dur() {
        bekleyen = null;
        if (svc != null) {
            try { svc.stop(); } catch (Throwable ignored) { }
        }
    }

    void kapat() {
        bekleyen = null;
        temizle();
    }

    /**
     * Frees the recognizer. The microphone thread must be stopped (stop() waits for it) before
     * the native recognizer is closed: if the thread feeds sound to a closed recognizer, Vosk
     * aborts and the whole app closes.
     */
    private void temizle() {
        oturum++;
        SpeechService s = svc;
        Recognizer r = rec;
        svc = null;
        rec = null;
        if (s != null) {
            try { s.stop(); } catch (Throwable ignored) { }
            try { s.shutdown(); } catch (Throwable ignored) { }
        }
        if (r != null) { try { r.close(); } catch (Throwable ignored) { } }
    }

    /** Each listening gets a number, so late callbacks from an old one are ignored. */
    private int oturum;

    /** Vosk grammar: the hint sentence's words (in any order, so a partly right answer still shows), plus [unk]. */
    private static String gramer(String hint) {
        if (hint == null) return null;
        String s = hint.toLowerCase(TR).replaceAll("[^\\p{L}\\s]", " ").replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return null;
        JSONArray a = new JSONArray();
        a.put(s);
        for (String w : s.split(" ")) a.put(w);
        a.put("[unk]");
        return a.toString();
    }

    /**
     * Shown when the student said something, but none of it was a word of the expected sentence
     * (Vosk only knows those words, so the rest comes back as [unk]). It is a wrong answer, not
     * silence: the page scores it as wrong and the band vibrates, instead of "Sesini duyamadım".
     */
    static final String ANLASILMADI = "(başka bir şey söyledin)";

    private static String metin(String json, String key) {
        try {
            String ham = new JSONObject(json).optString(key, "");
            String t = ham.replace("[unk]", " ").replaceAll("\\s+", " ").trim();
            if (t.isEmpty() && "text".equals(key) && ham.contains("[unk]")) return ANLASILMADI;
            return t;
        } catch (Exception e) {
            return "";
        }
    }

    private void bitir(String t) {
        if (bitti) return;
        bitti = true;
        String s = t == null || t.isEmpty() ? son : t;
        // Something was said, but no word of the sentence: a wrong answer, not silence.
        if ((s == null || s.isEmpty()) && bilinmeyen) s = ANLASILMADI;
        out.olay("lfinal", s);
        final int o = oturum;
        ui.post(() -> { if (o == oturum) temizle(); });
    }

    /** Vosk calls these on the main thread. */
    private final class Dinleyici implements RecognitionListener {
        private final int no;
        Dinleyici(int no) { this.no = no; }
        private boolean eski() { return no != oturum; }

        @Override public void onPartialResult(String h) {
            if (eski() || bitti) return;
            String t = metin(h, "partial");
            if (!t.isEmpty() && !t.equals(son)) { son = t; out.olay("lpart", t); }
        }
        @Override public void onResult(String h) {
            if (eski()) return;
            String t = metin(h, "text");
            // Only unknown words so far ("eee…", or a wrong word): keep listening, the right sentence may still come.
            if (ANLASILMADI.equals(t)) { bilinmeyen = true; return; }
            if (!t.isEmpty()) bitir(t);
        }
        @Override public void onFinalResult(String h) { if (!eski()) bitir(metin(h, "text")); }
        @Override public void onError(Exception e) {
            Log.e(TAG, "recognizer error", e);
            if (eski() || bitti) return;
            bitti = true;
            out.olay("lerr", "hata");
            ui.post(() -> { if (no == oturum) temizle(); });
        }
        @Override public void onTimeout() { if (!eski()) bitir(son); }
    }
}
