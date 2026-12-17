package com.ogdil.app;

import android.annotation.SuppressLint;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Magnifier;

/**
 * Büyüteç (magnifier) for students with low vision. Uses Android's own Magnifier (Android 9+).
 *
 * Two ways, both on while the page's görme desteği has the büyüteç turned on:
 *  - Touch: touch and hold the screen, a lens opens above the finger and follows it while it slides.
 *    A quick swipe still scrolls, a tap still presses. (With TalkBack on, touches go to TalkBack instead.)
 *  - Gezinerek büyütme: with TalkBack, every item TalkBack moves to (swipe right/left, touch to explore)
 *    is shown enlarged in a lens on the other half of the screen. The lens follows TalkBack's focus,
 *    also when the page scrolls, and closes when the focus leaves the app.
 */
final class Buyutec implements View.OnTouchListener {
    private static final String TAG = "OgdilBuyutec";
    private static final long BEKLE_MS = 300;   // hold this long to open the touch lens
    private static final float ZOOM = 2.5f;     // touch lens
    private static final float ZOOM_ODAK = 2.2f; // focus lens

    private final View view;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final int slop;
    private final float dp;

    private boolean acik;
    // touch lens
    private boolean mercek;
    private Magnifier m;
    private float x0, y0, x, y;
    private long down;
    private final Runnable basla = this::mercegiAc;
    // focus lens
    private Magnifier mo;
    private AccessibilityNodeInfo odak;
    private final Rect r = new Rect();
    private final int[] konum = new int[2];
    private final Runnable odakKapa = this::odakKapat;
    private final Runnable odakYenile = this::odakGoster;

    Buyutec(View view) {
        this.view = view;
        this.slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
        this.dp = view.getResources().getDisplayMetrics().density;
    }

    static boolean destekli() {
        return Build.VERSION.SDK_INT >= 28;
    }

    void ayarla(boolean on) {
        acik = on && destekli();
        if (!acik) { kapat(); odakKapat(); }
    }

    // ---------- touch: hold and slide ----------

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View v, MotionEvent e) {
        if (!acik) return false;
        if (e.getPointerCount() > 1) { kapat(); return false; }
        x = e.getX();
        y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                x0 = x;
                y0 = y;
                down = e.getDownTime();
                ui.postDelayed(basla, BEKLE_MS);
                return false;
            case MotionEvent.ACTION_MOVE:
                if (mercek) { goster(); return true; }
                if (Math.hypot(x - x0, y - y0) > slop) ui.removeCallbacks(basla); // a swipe: let the page scroll
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                ui.removeCallbacks(basla);
                if (mercek) { kapat(); return true; }
                return false;
            default:
                return mercek;
        }
    }

    private void mercegiAc() {
        if (!acik || mercek) return;
        // The page must not take this hold as a press or a long press (text selection).
        MotionEvent c = MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, x, y, 0);
        acik = false; // don't handle our own cancel
        view.dispatchTouchEvent(c);
        acik = true;
        c.recycle();
        if (m == null) m = yeni(ZOOM, 150);
        odakKapat();
        mercek = true;
        goster();
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    /** The lens sits above the finger (below it near the top of the screen), so the finger does not hide it. */
    private void goster() {
        if (m == null) return;
        if (Build.VERSION.SDK_INT >= 29) {
            float yukari = 130 * dp;
            float my = y - yukari < 80 * dp ? y + yukari : y - yukari;
            m.show(x, y, view.getWidth() / 2f, my);
        } else {
            m.show(x, y);
        }
    }

    void kapat() {
        ui.removeCallbacks(basla);
        mercek = false;
        if (m != null) m.dismiss();
    }

    // ---------- gezinerek büyütme: follow TalkBack's focus ----------

    /** Accessibility events the WebView sends up to its parent (see MainActivity). */
    void erisimOlayi(AccessibilityEvent e) {
        if (!acik || Build.VERSION.SDK_INT < 29) return;
        switch (e.getEventType()) {
            case AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED: {
                AccessibilityNodeInfo n = e.getSource();
                if (n == null) return;
                ui.removeCallbacks(odakKapa);
                odak = n;
                kapat();
                odakGoster();
                break;
            }
            case AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED:
                // Moving to the next item clears the old one first: close only if no new focus follows.
                ui.removeCallbacks(odakKapa);
                ui.postDelayed(odakKapa, 400);
                break;
            case AccessibilityEvent.TYPE_VIEW_SCROLLED:
            case AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED:
                if (odak != null) {
                    ui.removeCallbacks(odakYenile);
                    ui.postDelayed(odakYenile, 60);
                }
                break;
            default:
                break;
        }
    }

    private void odakGoster() {
        if (!acik || odak == null || Build.VERSION.SDK_INT < 29) return;
        if (!odak.refresh() || !odak.isVisibleToUser()) { odakKapat(); return; }
        odak.getBoundsInScreen(r);
        view.getLocationOnScreen(konum);
        r.offset(-konum[0], -konum[1]);
        int w = view.getWidth(), h = view.getHeight();
        if (r.isEmpty() || w == 0 || h == 0) { odakKapat(); return; }
        if (mo == null) mo = yeni(ZOOM_ODAK, 170);
        float kaynakW = mo.getWidth() / ZOOM_ODAK, kaynakH = mo.getHeight() / ZOOM_ODAK;
        // Show the start of the item: its left edge, and its first line if it is tall.
        float sx = r.width() <= kaynakW ? r.exactCenterX() : r.left + kaynakW / 2f;
        float sy = r.height() <= kaynakH ? r.exactCenterY() : r.top + kaynakH / 2f;
        sx = Math.max(0, Math.min(w, sx));
        sy = Math.max(0, Math.min(h, sy));
        // The lens goes on the other half of the screen, so it never covers the item itself.
        float ly = r.exactCenterY() < h / 2f ? h * 0.74f : h * 0.26f;
        mo.show(sx, sy, w / 2f, ly);
        Log.d(TAG, "odak " + r.toShortString());
    }

    private void odakKapat() {
        ui.removeCallbacks(odakKapa);
        ui.removeCallbacks(odakYenile);
        odak = null;
        if (mo != null) mo.dismiss();
    }

    // ---------- shared ----------

    private Magnifier yeni(float zoom, int yukseklikDp) {
        if (Build.VERSION.SDK_INT >= 29) {
            int w = Math.min(view.getWidth() - (int) (16 * dp), (int) (380 * dp));
            return new Magnifier.Builder(view)
                    .setSize(w, (int) (yukseklikDp * dp))
                    .setInitialZoom(zoom)
                    .setCornerRadius(20 * dp)
                    .setElevation(8 * dp)
                    .build();
        }
        return new Magnifier(view);
    }
}
