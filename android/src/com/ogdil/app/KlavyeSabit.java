package com.ogdil.app;

import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.Log;

/**
 * Keeps ÖGDİL Klavye as the phone's keyboard.
 * Android switches back to the phone's own keyboard whenever the app is updated, so this runs
 * after every update (MY_PACKAGE_REPLACED), at boot, and when the app opens.
 * It needs WRITE_SECURE_SETTINGS, which only adb can grant, once:
 *   adb shell pm grant com.ogdil.app android.permission.WRITE_SECURE_SETTINGS
 * Without it, it does nothing.
 */
final class KlavyeSabit {
    private static final String TAG = "OgdilKlavye";

    private KlavyeSabit() { }

    static void uygula(Context c) {
        if (c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) {
            Log.i(TAG, "WRITE_SECURE_SETTINGS yok; klavye sabitlenemedi");
            return;
        }
        String id = c.getPackageName() + "/.OgdilKeyboard";
        try {
            android.content.ContentResolver r = c.getContentResolver();
            String acik = Settings.Secure.getString(r, Settings.Secure.ENABLED_INPUT_METHODS);
            if (acik == null) acik = "";
            boolean var = false;
            for (String s : acik.split(":")) if (s.split(";")[0].equals(id)) var = true;
            if (!var) Settings.Secure.putString(r, Settings.Secure.ENABLED_INPUT_METHODS, acik.isEmpty() ? id : acik + ":" + id);
            if (!id.equals(Settings.Secure.getString(r, Settings.Secure.DEFAULT_INPUT_METHOD))) {
                Settings.Secure.putString(r, Settings.Secure.DEFAULT_INPUT_METHOD, id);
                Log.i(TAG, "klavye ÖGDİL yapıldı");
            }
        } catch (Exception e) {
            Log.w(TAG, "klavye sabitlenemedi", e);
        }
    }
}
