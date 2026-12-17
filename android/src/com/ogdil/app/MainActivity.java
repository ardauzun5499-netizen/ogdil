package com.ogdil.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Base64;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Ögdil: the web app in assets/ shown in a WebView.
 * Android's WebView has no Web Speech API, so this activity gives the page
 * native text-to-speech, speech recognition and file saving through the
 * "OgdilAndroid" JavaScript interface (see assets/android-bridge.js).
 */
public class MainActivity extends Activity {
    private static final String START_URL = "file:///android_asset/index.html";
    private static final int REQ_MIC = 1;
    private static final int REQ_STORAGE = 2;
    private static final int REQ_KAMERA = 3;
    /** The page's camera request (karekod) while Android asks the user. */
    private PermissionRequest kameraIstek;
    private static final int REQ_DOSYA = 4;
    /** The page's file request (yedek) while the phone's file picker is open. */
    private ValueCallback<Uri[]> dosyaIstek;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebView web;

    // Text-to-speech
    private TextToSpeech tts;
    private boolean ttsInit;
    private boolean ttsTurkish;
    private final List<Object[]> ttsWaiting = new ArrayList<>();

    // Speech recognition
    private SpeechRecognizer rec;
    private boolean recStarted;
    private boolean recDone;
    private String recPartial = "";
    /** The sentence the page expects the student to say ("" if unknown). */
    private String recHint = "";
    /** Vosk: listening without internet. */
    private OfflineDinleme offline;
    /** Büyüteç: touch and hold to magnify (görme desteği). */
    private Buyutec buyutec;
    /** Akıllı saat: saatin mikrofonu ve saate giden bildirimler. */
    private Saat saat;
    /** Lenovo–telefon eşitlemesi: the local server and the answers it is waiting for from the page. */
    private final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ArrayBlockingQueue<String>> esitBekleyen =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger esitSira = new java.util.concurrent.atomic.AtomicInteger();
    private final EsitSunucu esit = new EsitSunucu(this::esitIsle);
    /** The last listening went through the watch, so its result goes to the watch too. */
    private boolean sonSaat;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        KlavyeSabit.uygula(this);
        web = new WebView(this);
        // The WebView sends its accessibility events (TalkBack focus) up through this parent:
        // the büyüteç follows TalkBack's focus from here.
        FrameLayout kap = new FrameLayout(this) {
            @Override
            public boolean onRequestSendAccessibilityEvent(View child, AccessibilityEvent event) {
                if (buyutec != null) buyutec.erisimOlayi(event);
                return super.onRequestSendAccessibilityEvent(child, event);
            }
        };
        kap.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(kap);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        // Only bundled files are loaded here; links to the web open in the browser.
        s.setAllowFileAccessFromFileURLs(true);
        s.setAllowUniversalAccessFromFileURLs(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        // Low vision: the app follows the phone's font size (Settings > Display > Font size), up to 200%.
        s.setTextZoom(Math.max(100, Math.min(200, Math.round(getResources().getConfiguration().fontScale * 100))));
        // Two-finger pinch zoom; when zoomed, one finger pans the page in every direction. No on-screen +/- buttons.
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return openOutside(r.getUrl());
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return openOutside(Uri.parse(url));
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            /** Camera only, for the pairing QR code; every other request stays refused. */
            @Override
            public void onPermissionRequest(PermissionRequest r) {
                String[] k = r.getResources();
                if (k.length != 1 || !PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(k[0])) { r.deny(); return; }
                if (Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { r.grant(k); return; }
                if (kameraIstek != null) kameraIstek.deny();
                kameraIstek = r;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_KAMERA);
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest r) { if (kameraIstek == r) kameraIstek = null; }

            /** "Yedekten geri yükle": the page asks for a file, the phone's own file picker opens. */
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (dosyaIstek != null) dosyaIstek.onReceiveValue(null);
                dosyaIstek = cb;
                // Any type: many file managers do not know .json, so a JSON filter would hide the backup.
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try {
                    startActivityForResult(Intent.createChooser(i, "Yedek dosyasını seç"), REQ_DOSYA);
                } catch (ActivityNotFoundException e) {
                    dosyaIstek = null;
                    toast("Dosya seçecek uygulama bulunamadı.");
                    return false;
                }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "OgdilAndroid");
        buyutec = new Buyutec(web);
        web.setOnTouchListener(buyutec);

        // Ögdil Sesi (the bundled Piper voice) first; the phone's own engines if it cannot start.
        tts = new TextToSpeech(this, status -> ui.post(() -> onTtsReady(status)), OgdilSesServisi.MOTOR);
        if (OgdilSesServisi.MOTOR == null) ttsOgdilBirakildi = true;
        // Ögdil Sesi did not answer (it crashed or is slow): use the phone's engines instead of staying silent.
        else ui.postDelayed(() -> { if (!ttsInit && !ttsOgdilBirakildi) onTtsReady(TextToSpeech.ERROR); }, OgdilSesServisi.BEKLEME_MS);
        WelcomeService.start(this, false);
        // Load the offline Turkish model in the background, so it is ready when the internet is not.
        offline = new OfflineDinleme(this, (ev, arg) -> emit(ev, "", arg));
        offline.hazirla();
        saat = new Saat(this);

        // Tell the page when TalkBack is turned on or off, so it can switch its "görme desteği" mode.
        AccessibilityManager am = getSystemService(AccessibilityManager.class);
        if (am != null) am.addTouchExplorationStateChangeListener(on -> emit("a11y", "", on ? "1" : "0"));

        if (state != null) web.restoreState(state);
        if (web.getUrl() == null) web.loadUrl(START_URL);
    }

    /** Web links (TDK sözlük and others) open in the phone's browser; app pages stay here. */
    private boolean openOutside(Uri u) {
        String sc = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
        if (sc.equals("file") || sc.equals("about") || sc.equals("data") || sc.equals("blob") || sc.equals("javascript")) {
            return false;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException e) {
            toast("Bu bağlantıyı açacak uygulama bulunamadı.");
        }
        return true;
    }

    // ---------------------------------------------------------------- JS events

    /** Calls window.__ogdil(event, id, arg) in the page. arg is a String or a Number. */
    private void emit(String ev, String id, Object arg) {
        String a = arg instanceof String ? JSONObject.quote((String) arg) : String.valueOf(arg);
        String js = "window.__ogdil&&window.__ogdil(" + JSONObject.quote(ev) + "," + JSONObject.quote(id) + "," + a + ")";
        ui.post(() -> {
            if (web != null) web.evaluateJavascript(js, null);
            // Listening is over: give the sound back to the phone (its speaker reads the next sentence).
            if ((ev.equals("lfinal") || ev.equals("lerr")) && saat != null) {
                saat.kapat();
                if (ev.equals("lerr") && sonSaat) saat.sonuc("", -1, "");
            }
        });
    }

    // ---------------------------------------------------------------- Text-to-speech

    private static final String GOOGLE_TTS = "com.google.android.tts";
    private boolean ttsTriedGoogle;
    /** Ögdil Sesi could not start: use the phone's engines (default, then Google) as before. */
    private boolean ttsOgdilBirakildi;

    private void onTtsReady(int status) {
        boolean ok = false;
        if (status == TextToSpeech.SUCCESS && tts != null) {
            int r = tts.setLanguage(new Locale("tr", "TR"));
            ok = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
        }
        if (!ok && !ttsOgdilBirakildi) {
            ttsOgdilBirakildi = true;
            if (tts != null) tts.shutdown();
            tts = new TextToSpeech(this, st -> ui.post(() -> onTtsReady(st)));
            return;
        }
        // The phone's default engine has no Turkish voice on the device: try Google's engine, which stores voices offline.
        if (!ok && !ttsTriedGoogle && !GOOGLE_TTS.equals(tts == null ? null : tts.getDefaultEngine())) {
            ttsTriedGoogle = true;
            try {
                getPackageManager().getPackageInfo(GOOGLE_TTS, 0);
                if (tts != null) tts.shutdown();
                tts = new TextToSpeech(this, st -> ui.post(() -> onTtsReady(st)), GOOGLE_TTS);
                return;
            } catch (PackageManager.NameNotFoundException ignored) { }
        }
        ttsInit = true;
        ttsTurkish = ok;
        if (ok) {
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { emit("done", id, 0); }
                @SuppressWarnings("deprecation")
                @Override public void onError(String id) { emit("done", id, 0); }
                @Override public void onError(String id, int code) { emit("done", id, 0); }
                @Override public void onStop(String id, boolean interrupted) { emit("done", id, 0); }
                @Override public void onRangeStart(String id, int start, int end, int frame) { emit("pos", id, start); }
            });
        }
        for (Object[] w : ttsWaiting) speakNow((String) w[0], (String) w[1], (Float) w[2]);
        ttsWaiting.clear();
    }

    private void speakNow(String id, String text, float rate) {
        if (!ttsInit) {
            ttsWaiting.add(new Object[]{id, text, rate});
            return;
        }
        if (!ttsTurkish || tts == null) {
            emit("done", id, 0);
            return;
        }
        tts.setSpeechRate(Math.max(0.3f, Math.min(2f, rate)));
        Bundle p = new Bundle();
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, p, id);
    }

    // ---------------------------------------------------------------- Speech recognition

    /** True when the phone has a working internet connection. */
    private boolean online() {
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            Network n = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities c = n == null ? null : cm.getNetworkCapabilities(n);
            return c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (Exception e) {
            return false;
        }
    }

    /** Google's errors that mean "no internet": then Vosk listens instead. */
    private static boolean netError(int e) {
        return e == SpeechRecognizer.ERROR_NETWORK || e == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                || e == SpeechRecognizer.ERROR_SERVER || e == 11 /* SERVER_DISCONNECTED */
                || e == 12 /* LANGUAGE_NOT_SUPPORTED */ || e == 13 /* LANGUAGE_UNAVAILABLE */;
    }

    private void startOffline() {
        if (rec != null) { rec.destroy(); rec = null; }
        offline.basla(recHint);
    }

    private void startListening() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        // A watch with Bluetooth calling is connected: listen through its microphone.
        saat.ac(() -> {
            // Notifications go to the watch/band: through its own mic, or (a band with no mic) the student speaks to the phone.
            sonSaat = saat.dinliyor() || saat.bantUygulamasi();
            if (sonSaat) saat.soyle(recHint);
            dinlemeyeBasla();
        });
    }

    private void dinlemeyeBasla() {
        // No internet (or no Google recognizer): this phone has no offline Turkish pack, so use Vosk.
        if (!online() || !SpeechRecognizer.isRecognitionAvailable(this)) {
            startOffline();
            return;
        }
        if (rec != null) rec.destroy();
        rec = SpeechRecognizer.createSpeechRecognizer(this);
        recStarted = false;
        recDone = false;
        recPartial = "";
        rec.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle b) {
                if (!recStarted) { recStarted = true; emit("lstart", "", 0); }
            }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float db) { }
            @Override public void onBufferReceived(byte[] buf) { }
            @Override public void onEndOfSpeech() { }
            @Override public void onEvent(int type, Bundle b) { }
            @Override public void onPartialResults(Bundle b) {
                String t = firstResult(b);
                if (!recDone && t != null && !t.isEmpty()) { recPartial = t; emit("lpart", "", t); }
            }
            @Override public void onResults(Bundle b) {
                if (recDone) return;
                recDone = true;
                String t = firstResult(b);
                emit("lfinal", "", t != null && !t.isEmpty() ? t : recPartial);
            }
            @Override public void onError(int e) {
                android.util.Log.w("OgdilSes", "google recognizer error " + e + (recStarted ? " (after start)" : " (before start)"));
                if (recDone) return;
                recDone = true;
                // Google could not even start (busy, client error, its app changed…): listen with the
                // offline model instead of leaving the microphone dead. Not for a refused permission.
                if (!recStarted && e != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    ui.post(MainActivity.this::startOffline);
                    return;
                }
                if (netError(e) && recPartial.isEmpty()) {
                    // The connection dropped: listen again with the offline model.
                    ui.post(MainActivity.this::startOffline);
                    return;
                }
                if (!recStarted) {
                    recStarted = true;
                    String code = e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ? "not_granted"
                            : (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) ? "no-speech" : "hata";
                    emit("lerr", "", code);
                } else {
                    emit("lfinal", "", recPartial);
                }
            }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        // No EXTRA_PREFER_OFFLINE: the Google app now rejects it ("deprecated"), and without
        // internet the bundled Vosk model listens instead (see startOffline).
        rec.startListening(i);
    }

    private static String firstResult(Bundle b) {
        if (b == null) return null;
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return r == null || r.isEmpty() ? null : r.get(0);
    }

    private void stopListening() {
        if (rec != null) rec.stopListening();
        if (offline != null) offline.dur();
    }

    // ---------------------------------------------------------------- Saving files

    private boolean saveToDownloads(String name, String mime, String b64) {
        try {
            byte[] data = Base64.decode(b64, Base64.DEFAULT);
            name = name.replaceAll("[\\\\/:*?\"<>|]", "-");
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) throw new Exception("insert");
                try (OutputStream o = getContentResolver().openOutputStream(u)) {
                    if (o == null) throw new Exception("open");
                    o.write(data);
                }
            } else {
                if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    ui.post(() -> requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE));
                    toast("Dosyayı kaydetmek için izin ver, sonra tekrar dene.");
                    return false;
                }
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, name);
                int dot = name.lastIndexOf('.');
                for (int n = 1; f.exists(); n++) {
                    f = new File(dir, dot > 0 ? name.substring(0, dot) + " (" + n + ")" + name.substring(dot) : name + " (" + n + ")");
                }
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
            }
            toast("İndirilenler klasörüne kaydedildi: " + name);
            return true;
        } catch (Exception e) {
            toast("Dosya kaydedilemedi.");
            return false;
        }
    }

    private void toast(String msg) {
        ui.post(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
    }

    // ---------------------------------------------------------------- Lenovo–telefon eşitlemesi

    /** Runs on a server thread: hands the encrypted message to the page and waits for its encrypted answer. */
    private String esitIsle(String govde) {
        String id = "e" + esitSira.incrementAndGet();
        java.util.concurrent.ArrayBlockingQueue<String> q = new java.util.concurrent.ArrayBlockingQueue<>(1);
        esitBekleyen.put(id, q);
        try {
            emit("esit", id, govde);
            String y = q.poll(7, java.util.concurrent.TimeUnit.SECONDS);
            return y == null ? "" : y;
        } catch (InterruptedException e) {
            return "";
        } finally {
            esitBekleyen.remove(id);
        }
    }

    // ---------------------------------------------------------------- Bridge

    private class Bridge {
        @JavascriptInterface public void speak(String id, String text, float rate) { ui.post(() -> speakNow(id, text, rate)); }
        @JavascriptInterface public void stopSpeak() { ui.post(() -> { if (tts != null) tts.stop(); }); }
        @JavascriptInterface public void startListen() { startListen(""); }
        @JavascriptInterface public void startListen(String hint) {
            ui.post(() -> { recHint = hint == null ? "" : hint; startListening(); });
        }
        @JavascriptInterface public void stopListen() { ui.post(MainActivity.this::stopListening); }
        @JavascriptInterface public boolean save(String name, String mime, String b64) { return saveToDownloads(name, mime, b64); }
        /** Büyüteç on or off (the page turns it on with görme desteği). */
        @JavascriptInterface public void buyutec(boolean on) { ui.post(() -> buyutec.ayarla(on)); }
        @JavascriptInterface public boolean buyutecVar() { return Buyutec.destekli(); }
        /** True when the phone has working internet (a validated network). */
        @JavascriptInterface public boolean cevrimici() { return online(); }
        /** Is a watch (or headset) with a microphone connected over Bluetooth? */
        @JavascriptInterface public boolean saatBagli() { return saat != null && saat.bagli(); }
        @JavascriptInterface public String saatAdi() { return saat == null ? "" : saat.ad(); }
        /** The page's own score for what was heard (sim(), 0..1); shown on the watch if it listened. */
        @JavascriptInterface public void saatSonuc(String duyulan, double puan, String beklenen) {
            ui.post(() -> { if (sonSaat && saat != null) saat.sonuc(duyulan, puan, beklenen); });
        }
        /** Eşitleme: turn the local server on or off; the addresses the Lenovo can use; the page's answer. */
        @JavascriptInterface public boolean esitAc() { return esit.ac(); }
        @JavascriptInterface public void esitKapat() { esit.kapat(); }
        @JavascriptInterface public String esitAdres() { return android.text.TextUtils.join(",", EsitSunucu.adresler()); }
        /** Opens the phone's hotspot page (the user turns it on); the general network page if this phone has no such page. */
        @JavascriptInterface public void agAyari() {
            ui.post(() -> {
                Intent[] sira = {
                        new Intent().setClassName("com.android.settings", "com.android.settings.Settings$TetherSettingsActivity"),
                        new Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"),
                        new Intent("android.settings.TETHER_SETTINGS"),
                        new Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)};
                for (Intent i : sira) {
                    try { startActivity(i); return; } catch (ActivityNotFoundException | SecurityException ignored) { }
                }
            });
        }
        @JavascriptInterface public void esitYanit(String id, String yanit) {
            java.util.concurrent.ArrayBlockingQueue<String> q = esitBekleyen.get(id);
            if (q != null) q.offer(yanit == null ? "" : yanit);
        }
        /** True when a screen reader that explores by touch (TalkBack) is on. */
        @JavascriptInterface public boolean ekranOkuyucu() {
            AccessibilityManager am = getSystemService(AccessibilityManager.class);
            return am != null && am.isEnabled() && am.isTouchExplorationEnabled();
        }
    }

    // ---------------------------------------------------------------- Lifecycle

    @Override
    protected void onActivityResult(int req, int sonuc, Intent veri) {
        if (req != REQ_DOSYA) { super.onActivityResult(req, sonuc, veri); return; }
        // Always answer, also when the user cancels: otherwise the page's button stays dead.
        if (dosyaIstek != null) dosyaIstek.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(sonuc, veri));
        dosyaIstek = null;
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (req == REQ_MIC) {
            if (ok) startListening();
            else emit("lerr", "", "not_granted");
        }
        if (req == REQ_KAMERA && kameraIstek != null) {
            if (ok) kameraIstek.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
            else kameraIstek.deny();
            kameraIstek = null;
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) web.saveState(out);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (tts != null) tts.stop();
        if (rec != null) rec.cancel();
        if (offline != null) offline.dur();
        if (saat != null) saat.kapat();
    }

    @Override
    protected void onDestroy() {
        esit.kapat();
        if (saat != null) saat.kapat();
        if (tts != null) { tts.shutdown(); tts = null; }
        if (rec != null) { rec.destroy(); rec = null; }
        if (offline != null) offline.kapat();
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
