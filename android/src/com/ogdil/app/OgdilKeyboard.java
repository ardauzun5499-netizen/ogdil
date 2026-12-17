package com.ogdil.app;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * ÖGDİL Klavye: a Turkish Q keyboard for the whole phone.
 * The strip above the keys shows the word being typed in the learner's language, from the
 * bundled ÖGDİL dictionary (assets/sozluk.tsv, works offline). 🔊 reads the word aloud in Turkish,
 * Çevir hands the whole text to the Google Translate app (any language).
 */
public class OgdilKeyboard extends InputMethodService {
    private static final Locale TR = new Locale("tr", "TR");
    private static final String[] LANG_LABEL = {"English", "العربية", "فارسی", "Русский", "Українська"};
    private static final String TRANSLATE_PKG = "com.google.android.apps.translate";
    private static final String GOOGLE_TTS = "com.google.android.tts";

    // Colours from the ÖGDİL app.
    private static final int BG = 0xFFE7ECF5, KEY = 0xFFFFFFFF, KEY_DOWN = 0xFFD3DCEE, SPECIAL = 0xFFC6D1E6,
            INK = 0xFF14213D, BLUE = 0xFF1F4FBF, RED = 0xFFD7261E, MUTED = 0xFF5A6785;

    private static final String[] LETTERS = {"qwertyuıopğü", "asdfghjklşi", "zxcvbnmöç"};
    private static final String[] SYMBOLS = {"1234567890", "-/:;()₺&@\"", "*%+=_?!'"};

    private final Map<String, String[]> dict = new HashMap<>();
    private final Map<String, String> reverse = new HashMap<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private int lang;
    private boolean shift, caps, symbols, privateField;
    private long lastShift;
    private float dp;

    private LinearLayout keys, strip;
    private TextView chip, shown;
    private String shownWord = "";

    private TextToSpeech tts;
    private boolean ttsReady, ttsTriedGoogle, ttsOgdilBirakildi;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("klavye", Context.MODE_PRIVATE);
        lang = Math.max(0, Math.min(LANG_LABEL.length - 1, prefs.getInt("dil", 0)));
        dp = getResources().getDisplayMetrics().density;
        loadDictionary();
        tts = new TextToSpeech(this, st -> ui.post(() -> onTts(st)), OgdilSesServisi.MOTOR);
        if (OgdilSesServisi.MOTOR == null) ttsOgdilBirakildi = true;
        else ui.postDelayed(() -> { if (!ttsReady && !ttsOgdilBirakildi) onTts(TextToSpeech.ERROR); }, OgdilSesServisi.BEKLEME_MS);
    }

    // ---------------------------------------------------------------- Dictionary

    private void loadDictionary() {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(getAssets().open("sozluk.tsv"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] c = line.split("\t");
                if (c.length < 2) continue;
                String[] tr = new String[LANG_LABEL.length];
                for (int i = 0; i < tr.length; i++) tr[i] = i + 1 < c.length ? c[i + 1].trim() : "";
                String key = c[0].trim().toLowerCase(TR);
                dict.put(key, tr);
                // Typing an English, Russian or Ukrainian word shows the Turkish one.
                for (int i : new int[]{0, 3, 4}) {
                    for (String w : tr[i].split("[,;/]")) {
                        String k = w.replaceAll("\\(.*?\\)", "").replaceFirst("^to ", "").trim().toLowerCase(Locale.ROOT);
                        if (k.length() > 1 && !reverse.containsKey(k)) reverse.put(k, key);
                    }
                }
            }
        } catch (Exception ignored) { }
    }

    /** Finds the dictionary entry for the end of the text: a two-word phrase, the word, or the word without its suffix. */
    private String lookup(String before) {
        String[] words = before.trim().split("\\s+");
        if (words.length == 0 || words[words.length - 1].isEmpty()) return null;
        String last = clean(words[words.length - 1]);
        if (last.isEmpty()) return null;
        if (words.length > 1) {
            String two = (clean(words[words.length - 2]) + " " + last).toLowerCase(TR);
            if (dict.containsKey(two)) return two;
        }
        String w = last.toLowerCase(TR);
        if (dict.containsKey(w)) return w;
        String r = reverse.get(last.toLowerCase(Locale.ROOT));
        if (r != null) return r;
        // kalemler -> kalem, kitabı -> kitap: drop letters from the end, undo consonant softening.
        for (int n = w.length() - 1; n >= 2; n--) {
            String s = w.substring(0, n);
            if (dict.containsKey(s)) return s;
            String hard = harden(s);
            if (hard != null && dict.containsKey(hard)) return hard;
        }
        return null;
    }

    private static String clean(String w) {
        return w.replaceAll("^[^\\p{L}]+|[^\\p{L}'’]+$", "").replaceAll("['’].*$", "");
    }

    private static String harden(String s) {
        char c = s.charAt(s.length() - 1);
        char h = c == 'b' ? 'p' : c == 'c' ? 'ç' : c == 'd' ? 't' : c == 'ğ' ? 'k' : 0;
        return h == 0 ? null : s.substring(0, s.length() - 1) + h;
    }

    // ---------------------------------------------------------------- Speech

    private void onTts(int status) {
        boolean ok = false;
        if (status == TextToSpeech.SUCCESS && tts != null) {
            int r = tts.setLanguage(TR);
            ok = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
        }
        // Ögdil Sesi could not start: fall back to the phone's engines as before.
        if (!ok && !ttsOgdilBirakildi) {
            ttsOgdilBirakildi = true;
            if (tts != null) tts.shutdown();
            tts = new TextToSpeech(this, st -> ui.post(() -> onTts(st)));
            return;
        }
        if (!ok && !ttsTriedGoogle && !GOOGLE_TTS.equals(tts == null ? null : tts.getDefaultEngine())) {
            ttsTriedGoogle = true;
            try {
                getPackageManager().getPackageInfo(GOOGLE_TTS, 0);
                if (tts != null) tts.shutdown();
                tts = new TextToSpeech(this, st -> ui.post(() -> onTts(st)), GOOGLE_TTS);
                return;
            } catch (PackageManager.NameNotFoundException ignored) { }
        }
        ttsReady = ok;
        if (ok) tts.setSpeechRate(0.85f);
    }

    private void speakWord() {
        if (shownWord.isEmpty()) { toast("Önce bir kelime yaz."); return; }
        if (!ttsReady) { toast("Telefonda Türkçe ses yüklü değil."); return; }
        tts.speak(shownWord, TextToSpeech.QUEUE_FLUSH, null, "kelime");
    }

    // ---------------------------------------------------------------- Views

    @Override
    public boolean onEvaluateFullscreenMode() { return false; }

    @Override
    public View onCreateInputView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(px(3), px(4), px(3), px(6));

        strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(px(3), 0, px(3), px(4));

        chip = pill(LANG_LABEL[lang], BLUE, Color.WHITE);
        chip.setOnClickListener(v -> {
            lang = (lang + 1) % LANG_LABEL.length;
            prefs.edit().putInt("dil", lang).apply();
            chip.setText(LANG_LABEL[lang]);
            tap(v);
            updateStrip();
        });
        strip.addView(chip, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(38)));

        shown = new TextView(this);
        shown.setTextColor(INK);
        shown.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        shown.setSingleLine(true);
        shown.setEllipsize(TextUtils.TruncateAt.END);
        shown.setGravity(Gravity.CENTER_VERTICAL);
        shown.setPadding(px(10), 0, px(6), 0);
        strip.addView(shown, new LinearLayout.LayoutParams(0, px(38), 1));

        TextView say = pill("🔊", KEY, INK);
        say.setOnClickListener(v -> { tap(v); speakWord(); });
        strip.addView(say, new LinearLayout.LayoutParams(px(46), px(38)));

        TextView translate = pill("Çevir", RED, Color.WHITE);
        translate.setOnClickListener(v -> { tap(v); openTranslate(); });
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(38));
        tl.leftMargin = px(6);
        strip.addView(translate, tl);
        root.addView(strip);

        keys = new LinearLayout(this);
        keys.setOrientation(LinearLayout.VERTICAL);
        root.addView(keys);
        buildKeys();
        return root;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        int v = info.inputType & InputType.TYPE_MASK_VARIATION;
        int cls = info.inputType & InputType.TYPE_MASK_CLASS;
        privateField = (cls == InputType.TYPE_CLASS_TEXT && (v == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
                || (cls == InputType.TYPE_CLASS_NUMBER && (info.inputType & InputType.TYPE_MASK_VARIATION) == InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        symbols = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME;
        caps = false;
        autoShift();
        if (strip != null) strip.setVisibility(privateField ? View.GONE : View.VISIBLE);
        buildKeys();
        updateStrip();
    }

    @Override
    public void onUpdateSelection(int os, int oe, int ns, int ne, int cs, int ce) {
        super.onUpdateSelection(os, oe, ns, ne, cs, ce);
        refreshSoon();
    }

    /** Text fields (web pages above all) apply typed text a moment later, so read it after a short pause. */
    private final Runnable refresh = this::updateStrip;

    private void refreshSoon() {
        ui.removeCallbacks(refresh);
        ui.postDelayed(refresh, 120);
    }

    private void updateStrip() {
        if (shown == null) return;
        InputConnection ic = getCurrentInputConnection();
        CharSequence before = ic == null || privateField ? null : ic.getTextBeforeCursor(80, 0);        String key = before == null ? null : lookup(before.toString());
        if (key != null) {
            String[] t = dict.get(key);
            String meaning = t == null ? "" : t[lang];
            if (meaning.isEmpty() && t != null) meaning = t[0];
            shownWord = key;
            shown.setTextColor(INK);
            shown.setText(key + "  →  " + meaning);
        } else {
            shownWord = before == null ? "" : clean(lastWord(before.toString()));
            shown.setTextColor(MUTED);
            shown.setText(shownWord.isEmpty() ? "Yaz, anlamı burada çıksın" : "Sözlükte yok · Çevir'e bas");
        }
    }

    private static String lastWord(String s) {
        String[] w = s.trim().split("\\s+");
        return w.length == 0 ? "" : w[w.length - 1];
    }

    private void buildKeys() {
        if (keys == null) return;
        keys.removeAllViews();
        String[] rows = symbols ? SYMBOLS : LETTERS;
        keys.addView(charRow(rows[0], 0));
        keys.addView(charRow(rows[1], symbols ? 0 : 0.5f));

        LinearLayout r3 = row();
        if (symbols) {
            addSpacer(r3, 1.5f);
        } else {
            TextView sh = key(caps ? "⇪" : "⇧", 1.5f, shift || caps ? BLUE : SPECIAL, shift || caps ? Color.WHITE : INK);
            sh.setOnClickListener(v -> {
                tap(v);
                long now = System.currentTimeMillis();
                if (caps) { caps = false; shift = false; }
                else if (shift && now - lastShift < 400) caps = true;
                else shift = !shift;
                lastShift = now;
                buildKeys();
            });
            r3.addView(sh);
        }
        for (char c : rows[2].toCharArray()) r3.addView(charKey(c, 1));
        TextView del = key("⌫", 1.5f, SPECIAL, INK);
        repeat(del, this::deleteOne);
        r3.addView(del);
        keys.addView(r3);

        LinearLayout r4 = row();
        TextView mode = key(symbols ? "ABC" : "?123", 1.5f, SPECIAL, INK);
        mode.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mode.setOnClickListener(v -> { tap(v); symbols = !symbols; buildKeys(); });
        r4.addView(mode);
        r4.addView(charKey(',', 1));
        TextView globe = key("🌐", 1, SPECIAL, INK);
        globe.setOnClickListener(v -> {
            tap(v);
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });
        r4.addView(globe);
        TextView space = key("ÖGDİL", 4, KEY, MUTED);
        space.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        space.setOnClickListener(v -> { tap(v); commit(" "); });
        r4.addView(space);
        r4.addView(charKey('.', 1));
        TextView enter = key("↵", 1.5f, BLUE, Color.WHITE);
        enter.setOnClickListener(v -> { tap(v); enter(); });
        r4.addView(enter);
        keys.addView(r4);
    }

    private LinearLayout charRow(String chars, float pad) {
        LinearLayout r = row();
        if (pad > 0) addSpacer(r, pad);
        for (char c : chars.toCharArray()) r.addView(charKey(c, 1));
        if (pad > 0) addSpacer(r, pad);
        return r;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(52)));
        return r;
    }

    private void addSpacer(LinearLayout r, float w) {
        View s = new View(this);
        r.addView(s, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, w));
    }

    private TextView charKey(char c, float w) {
        String s = String.valueOf(c);
        String label = !symbols && (shift || caps) ? s.toUpperCase(TR) : s;
        TextView k = key(label, w, KEY, INK);
        k.setOnClickListener(v -> { tap(v); commit(label); });
        return k;
    }

    private TextView key(String label, float w, int bg, int fg) {
        TextView k = new TextView(this);
        k.setText(label);
        k.setTextColor(fg);
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        k.setGravity(Gravity.CENTER);
        k.setIncludeFontPadding(false);
        k.setSoundEffectsEnabled(false);
        k.setBackground(keyBackground(bg));
        k.setElevation(px(1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, w);
        lp.setMargins(px(2.5f), px(3.5f), px(2.5f), px(3.5f));
        k.setLayoutParams(lp);
        return k;
    }

    private TextView pill(String label, int bg, int fg) {
        TextView p = new TextView(this);
        p.setText(label);
        p.setTextColor(fg);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        p.setGravity(Gravity.CENTER);
        p.setPadding(px(14), 0, px(14), 0);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(px(19));
        p.setBackground(g);
        return p;
    }

    private StateListDrawable keyBackground(int color) {
        GradientDrawable up = new GradientDrawable();
        up.setColor(color);
        up.setCornerRadius(px(8));
        GradientDrawable down = new GradientDrawable();
        down.setColor(color == KEY ? KEY_DOWN : darker(color));
        down.setCornerRadius(px(8));
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, down);
        s.addState(new int[0], up);
        return s;
    }

    private static int darker(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[2] *= 0.85f;
        return Color.HSVToColor(Color.alpha(c), hsv);
    }

    /** Backspace repeats while held. */
    private void repeat(View v, Runnable action) {
        Runnable[] loop = new Runnable[1];
        loop[0] = () -> { action.run(); ui.postDelayed(loop[0], 55); };
        v.setOnTouchListener((view, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                view.setPressed(true);
                tap(view);
                action.run();
                ui.postDelayed(loop[0], 420);
            } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                view.setPressed(false);
                ui.removeCallbacks(loop[0]);
            }
            return true;
        });
    }

    // ---------------------------------------------------------------- Typing

    private void commit(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ic.commitText(s, 1);
        if (shift && !caps) { shift = false; buildKeys(); }
        autoShift();
        refreshSoon();
    }

    private void deleteOne() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) ic.commitText("", 1);
        else sendDownUpKeyEvents(android.view.KeyEvent.KEYCODE_DEL);
        autoShift();
        refreshSoon();
    }

    private void enter() {
        InputConnection ic = getCurrentInputConnection();
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ic == null) return;
        int action = ei == null ? EditorInfo.IME_ACTION_NONE : ei.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean noAction = ei == null || (ei.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        if (!noAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) ic.performEditorAction(action);
        else sendKeyChar('\n');
    }

    /** Capital letter at the start of a sentence, when the text field asks for it. */
    private void autoShift() {
        if (caps || symbols) return;
        InputConnection ic = getCurrentInputConnection();
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ic == null || ei == null || ei.inputType == InputType.TYPE_NULL) return;
        boolean want = ic.getCursorCapsMode(ei.inputType) != 0;
        if (want != shift) { shift = want; buildKeys(); }
    }

    // ---------------------------------------------------------------- Google Translate

    private void openTranslate() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || privateField) return;
        CharSequence text = ic.getSelectedText(0);
        if (text == null || text.length() == 0) {
            ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
            text = et != null ? et.text : null;
        }
        if (text == null || text.length() == 0) {
            CharSequence a = ic.getTextBeforeCursor(1000, 0), b = ic.getTextAfterCursor(1000, 0);
            text = (a == null ? "" : a.toString()) + (b == null ? "" : b.toString());
        }
        String s = text.toString().trim();
        if (s.isEmpty()) { toast("Çevirmek için önce bir şey yaz."); return; }
        if (s.length() > 2000) s = s.substring(0, 2000);

        Intent pt = new Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").setPackage(TRANSLATE_PKG)
                .putExtra(Intent.EXTRA_PROCESS_TEXT, s).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(TRANSLATE_PKG)
                .putExtra(Intent.EXTRA_TEXT, s).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(pt);
        } catch (ActivityNotFoundException | SecurityException e) {
            try {
                startActivity(send);
            } catch (ActivityNotFoundException | SecurityException e2) {
                toast("Google Çeviri yüklü değil. Sözlükteki kelimeler yine de üstte görünür.");
            }
        }
    }

    // ---------------------------------------------------------------- Helpers

    private void tap(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void toast(String m) {
        Toast.makeText(this, m, Toast.LENGTH_SHORT).show();
    }

    private int px(float d) {
        return Math.round(d * dp);
    }

    @Override
    public void onDestroy() {
        if (tts != null) { tts.shutdown(); tts = null; }
        super.onDestroy();
    }
}
