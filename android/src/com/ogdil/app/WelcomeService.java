package com.ogdil.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/**
 * Says "Ögdil'e hoş geldiniz" each time the screen is turned on with the power button,
 * and "Güle güle" when it goes dark.
 * Android only reports the screen turning on to a running app, so this stays running
 * (as a quiet foreground service) and is started again after the phone restarts.
 */
public class WelcomeService extends Service {

    static final String EXTRA_GREET_NOW = "greet_now";
    private static final String TEXT = "Ögdil'e hoş geldiniz";
    private static final String BYE = "Güle güle";
    private static final String CHANNEL = "karsilama";
    private static final String GOOGLE_TTS = "com.google.android.tts";
    private static final Locale TR = new Locale("tr", "TR");
    /** Ignore screen-ons closer together than this, so quick on/off presses don't repeat it. */
    private static final long MIN_GAP_MS = 5000;
    private static final long BOOT_GAP_MS = 60_000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private boolean ttsReady, ogdilBirakildi;
    private boolean triedGoogle;
    private String pending;
    private long lastGreeting;
    private long lastFarewell;
    private static final Object SAY_TOKEN = new Object();
    private long waitedMs;
    private boolean micWasBusy;

    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            greet();
        }
    };

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            farewell();
        }
    };

    /** Starts the service; greetNow also speaks once right away (used after the phone boots). */
    static void start(Context c, boolean greetNow) {
        Intent i = new Intent(c, WelcomeService.class).putExtra(EXTRA_GREET_NOW, greetNow);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (RuntimeException ignored) {
            // Android 12+ may refuse a start from the background; the next app launch or boot retries.
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(7, buildNotification());
        registerReceiver(screenOn, new IntentFilter(Intent.ACTION_SCREEN_ON));
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        tts = new TextToSpeech(this, st -> ui.post(() -> onTts(st)), OgdilSesServisi.MOTOR);
        if (OgdilSesServisi.MOTOR == null) ogdilBirakildi = true;
        else ui.postDelayed(() -> { if (!ttsReady && !ogdilBirakildi) onTts(TextToSpeech.ERROR); }, OgdilSesServisi.BEKLEME_MS);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Samsung sends "boot completed" a minute or two after the phone is on, so greet then
        // only if the screen is on and nobody was greeted in the meantime.
        if (intent != null && intent.getBooleanExtra(EXTRA_GREET_NOW, false)) {
            PowerManager pm = getSystemService(PowerManager.class);
            boolean screenOn = pm == null || pm.isInteractive();
            long since = SystemClock.elapsedRealtime() - lastGreeting;
            if (screenOn && (lastGreeting == 0 || since > BOOT_GAP_MS)) greet();
        }
        return START_STICKY;
    }

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Hoş geldin sesi",
                    NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return b.setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Ögdil")
                .setContentText("Ekran açılınca “hoş geldiniz”, kapanınca “güle güle” der.")
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }

    private void onTts(int status) {
        boolean ok = false;
        if (status == TextToSpeech.SUCCESS) {
            int r = tts.setLanguage(TR);
            ok = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
        }
        // Ögdil Sesi could not start: fall back to the phone's engines as before.
        if (!ok && !ogdilBirakildi) {
            ogdilBirakildi = true;
            tts.shutdown();
            tts = new TextToSpeech(this, st -> ui.post(() -> onTts(st)));
            return;
        }
        // The phone's own engine may have no Turkish voice; Google's does.
        if (!ok && !triedGoogle && !GOOGLE_TTS.equals(tts.getDefaultEngine())) {
            triedGoogle = true;
            tts.shutdown();
            tts = new TextToSpeech(this, st -> ui.post(() -> onTts(st)), GOOGLE_TTS);
            return;
        }
        ttsReady = ok;
        if (ok) tts.setSpeechRate(0.95f);
        if (ok && pending != null) {
            speak(pending);
            pending = null;
        }
    }

    private void greet() {
        long now = SystemClock.elapsedRealtime();
        if (lastGreeting != 0 && now - lastGreeting < MIN_GAP_MS) return;
        if (!quietTime()) return;
        lastGreeting = now;
        say(TEXT);
    }

    private void farewell() {
        long now = SystemClock.elapsedRealtime();
        if (lastFarewell != 0 && now - lastFarewell < MIN_GAP_MS) return;
        if (!quietTime()) return;
        lastFarewell = now;
        say(BYE);
    }

    /** False during a phone call or while it rings (the screen also goes dark at the ear). */
    private boolean quietTime() {
        AudioManager am = getSystemService(AudioManager.class);
        int mode = am == null ? AudioManager.MODE_NORMAL : am.getMode();
        return mode != AudioManager.MODE_IN_CALL && mode != AudioManager.MODE_IN_COMMUNICATION
                && mode != AudioManager.MODE_RINGTONE;
    }

    private void say(String text) {
        waitedMs = 0;
        ui.removeCallbacksAndMessages(SAY_TOKEN);
        sayWhenMicFree(text);
    }

    /**
     * "Hey Google" turns the screen on while the Assistant is still listening; speaking then
     * would talk over the user. Wait (up to 15 s) until no app is recording, then speak.
     */
    private void sayWhenMicFree(String text) {
        AudioManager am = getSystemService(AudioManager.class);
        boolean micBusy = am != null && !am.getActiveRecordingConfigurations().isEmpty();
        if (micBusy && waitedMs < 15_000) {
            waitedMs += 300;
            micWasBusy = true;
            ui.postAtTime(() -> sayWhenMicFree(text), SAY_TOKEN, SystemClock.uptimeMillis() + 300);
            return;
        }
        if (micWasBusy) {
            // Let the Assistant finish its own reply first.
            micWasBusy = false;
            ui.postAtTime(() -> sayNow(text), SAY_TOKEN, SystemClock.uptimeMillis() + 1200);
            return;
        }
        sayNow(text);
    }

    private void sayNow(String text) {
        if (ttsReady) speak(text);
        else pending = text;
    }

    private void speak(String text) {
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "karsilama");
    }

    @Override
    public void onDestroy() {
        try {
            unregisterReceiver(screenOn);
            unregisterReceiver(screenOff);
        } catch (IllegalArgumentException ignored) {
        }
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** Restarts the service after the phone boots or ÖGDİL is updated. */
    public static class Starter extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            KlavyeSabit.uygula(c); // after an update Android puts the phone's own keyboard back
            start(c, Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()));
        }
    }
}
