package com.ogdil.app;

import android.content.res.AssetManager;
import android.media.AudioFormat;
import android.os.Build;
import android.speech.tts.SynthesisCallback;
import android.speech.tts.SynthesisRequest;
import android.speech.tts.TextToSpeech;
import android.speech.tts.TextToSpeechService;
import android.util.Log;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "Ögdil Sesi": the Turkish Piper voice (DFKI, CC BY-NC-SA 4.0) as an Android text-to-speech engine,
 * run offline with sherpa-onnx. Ögdil, ÖGDİL Klavye and the welcome greeting all ask for this engine,
 * so the app speaks with the same voice as the DVD videos. It runs in its own process (":ses").
 * It also shows up in the phone's TTS settings, but the phone's default engine is not changed.
 */
public class OgdilSesServisi extends TextToSpeechService {
    /** Off until the voice library runs on the phone: then the app uses the phone's own engines, as in 1.28. */
    static final boolean ETKIN = true;
    /** The engine to ask for: Ögdil Sesi when it is on, otherwise null (the phone's default engine). */
    static final String MOTOR = ETKIN ? "com.ogdil.app" : null;
    /** If Ögdil Sesi has not answered in this time, the caller switches to the phone's engines. */
    static final long BEKLEME_MS = 8000;
    private static final String TAG = "OgdilSes";
    private static final String MODEL_KLASORU = "piper-tr";
    /** Bump when the bundled espeak-ng-data changes, so it is copied out again. */
    private static final String VERI_SURUMU = "dfki-1.13.8-1";

    private OfflineTts tts;
    private volatile boolean dur;

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            File veri = espeakVerisi();
            OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig();
            vits.setModel(MODEL_KLASORU + "/model.onnx");
            vits.setTokens(MODEL_KLASORU + "/tokens.txt");
            vits.setDataDir(veri.getAbsolutePath());
            vits.setNoiseScale(0.5f);
            vits.setNoiseScaleW(0.333f);
            vits.setLengthScale(1.0f);
            OfflineTtsModelConfig model = new OfflineTtsModelConfig();
            model.setVits(vits);
            model.setNumThreads(2);
            model.setProvider("cpu");
            OfflineTtsConfig cfg = new OfflineTtsConfig();
            cfg.setModel(model);
            cfg.setMaxNumSentences(1);
            tts = new OfflineTts(getAssets(), cfg);
            Log.i(TAG, "Ögdil Sesi hazır, " + tts.sampleRate() + " Hz");
        } catch (Throwable t) {
            Log.e(TAG, "Ögdil Sesi açılamadı", t);
            tts = null;
        }
    }

    /** espeak-ng needs real files: copy them out of the APK once (and again after an update of the data). */
    private File espeakVerisi() throws Exception {
        File kok = new File(getFilesDir(), "espeak-ng-data");
        File isaret = new File(kok, ".surum");
        if (isaret.exists() && VERI_SURUMU.equals(oku(isaret))) return kok;
        sil(kok);
        kopyala(getAssets(), MODEL_KLASORU + "/espeak-ng-data", kok);
        try (OutputStream o = new FileOutputStream(isaret)) { o.write(VERI_SURUMU.getBytes("UTF-8")); }
        return kok;
    }

    private static void kopyala(AssetManager am, String yol, File hedef) throws Exception {
        String[] alt = am.list(yol);
        if (alt != null && alt.length > 0) {
            hedef.mkdirs();
            for (String a : alt) kopyala(am, yol + "/" + a, new File(hedef, a));
            return;
        }
        hedef.getParentFile().mkdirs();
        try (InputStream i = am.open(yol); OutputStream o = new FileOutputStream(hedef)) {
            byte[] b = new byte[16384];
            int n;
            while ((n = i.read(b)) > 0) o.write(b, 0, n);
        }
    }

    private static void sil(File f) {
        File[] c = f.listFiles();
        if (c != null) for (File x : c) sil(x);
        f.delete();
    }

    private static String oku(File f) {
        try (InputStream i = new java.io.FileInputStream(f)) {
            byte[] b = new byte[64];
            int n = i.read(b);
            return n > 0 ? new String(b, 0, n, "UTF-8").trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    // ------------------------------------------------------------ TextToSpeechService

    private static boolean turkce(String dil) {
        return dil != null && (dil.equalsIgnoreCase("tur") || dil.equalsIgnoreCase("tr"));
    }

    @Override
    protected int onIsLanguageAvailable(String lang, String country, String variant) {
        if (!turkce(lang)) return TextToSpeech.LANG_NOT_SUPPORTED;
        return country == null || country.isEmpty() ? TextToSpeech.LANG_AVAILABLE : TextToSpeech.LANG_COUNTRY_AVAILABLE;
    }

    @Override
    protected String[] onGetLanguage() { return new String[]{"tur", "TUR", ""}; }

    @Override
    protected int onLoadLanguage(String lang, String country, String variant) {
        return onIsLanguageAvailable(lang, country, variant);
    }

    @Override
    protected void onStop() { dur = true; }

    private static final Pattern CUMLE = Pattern.compile("[^.!?…;:\\n]+[.!?…;:\\n]*");
    private static final Pattern KELIME = Pattern.compile("\\S+");

    @Override
    protected synchronized void onSynthesizeText(SynthesisRequest req, SynthesisCallback cb) {
        dur = false;
        String metin = req.getCharSequenceText() == null ? req.getText() : req.getCharSequenceText().toString();
        if (tts == null || metin == null || !turkce(req.getLanguage())) {
            cb.error();
            return;
        }
        float hiz = Math.max(0.5f, Math.min(2f, req.getSpeechRate() / 100f));
        int sr = tts.sampleRate();
        if (cb.start(sr, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return;
        int kare = 0;
        Matcher m = CUMLE.matcher(metin);
        boolean bos = true;
        while (m.find()) {
            if (dur) { cb.done(); return; }
            String cumle = m.group();
            if (cumle.trim().isEmpty()) continue;
            GeneratedAudio ses;
            try {
                long t0 = System.currentTimeMillis();
                ses = tts.generate(cumle, 0, hiz);
                Log.i(TAG, "cümle " + cumle.length() + " harf, " + (ses == null || ses.getSamples() == null ? 0 : ses.getSamples().length) + " örnek, " + (System.currentTimeMillis() - t0) + " ms");
            } catch (Throwable t) {
                Log.e(TAG, "üretilemedi", t);
                continue;
            }
            float[] s = ses == null ? null : ses.getSamples();
            if (s == null || s.length == 0) continue;
            bos = false;
            // Word positions for the page's karaoke: spread the sentence's audio over its words by length.
            if (Build.VERSION.SDK_INT >= 26) {
                List<int[]> kel = new ArrayList<>();
                Matcher w = KELIME.matcher(cumle);
                int toplam = 0;
                while (w.find()) { kel.add(new int[]{w.start(), w.end()}); toplam += w.end() - w.start() + 1; }
                int birikim = 0;
                for (int[] k : kel) {
                    int frame = kare + (int) ((long) s.length * birikim / Math.max(1, toplam));
                    cb.rangeStart(frame, m.start() + k[0], m.start() + k[1]);
                    birikim += k[1] - k[0] + 1;
                }
            }
            byte[] pcm = new byte[s.length * 2];
            for (int i = 0; i < s.length; i++) {
                int v = (int) (Math.max(-1f, Math.min(1f, s[i])) * 32767f);
                pcm[2 * i] = (byte) v;
                pcm[2 * i + 1] = (byte) (v >> 8);
            }
            int max = cb.getMaxBufferSize();
            for (int o = 0; o < pcm.length; o += max) {
                if (dur) { cb.done(); return; }
                int n = Math.min(max, pcm.length - o);
                if (cb.audioAvailable(pcm, o, n) != TextToSpeech.SUCCESS) return;
            }
            kare += s.length;
        }
        // Nothing could be voiced: report an error, so the caller does not wait on silence.
        if (bos && !dur) { cb.error(); return; }
        cb.done();
    }

    @Override
    public void onDestroy() {
        if (tts != null) { try { tts.release(); } catch (Throwable ignored) { } tts = null; }
        super.onDestroy();
    }
}
