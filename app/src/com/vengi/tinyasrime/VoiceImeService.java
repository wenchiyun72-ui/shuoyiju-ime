package com.vengi.tinyasrime;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.inputmethodservice.InputMethodService;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioManager;
import android.media.AudioAttributes;
import android.media.MediaRecorder;
import android.media.SoundPool;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.KeyEvent;
import android.view.Gravity;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.View;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.text.TextUtils;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class VoiceImeService extends InputMethodService {
    private static final long LONG_PRESS_MS = 350;

    // v5 view modes. Voice is Chinese-only (user rarely dictates pure
    // English; the zh model handles English words inside Chinese speech),
    // so there is no zh/en switch key any more.
    private static final int MODE_MINIMAL = 0; // mic button only, far right
    private static final int MODE_VOICE = 1;   // mic row + bottom key row
    private static final int MODE_KEYS = 2;    // built-in full keyboard
    private static final int MODE_SYMBOLS = 3; // symbol panel

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, Long> models = new HashMap<>();
    // v16: language follows the model selected in settings (default zh).
    private String lang() { return ModelManager.currentEntry(this).id; }
    private String packKey() { return ModelManager.currentEntry(this).pack; }
    private volatile boolean recording = false;
    private volatile boolean loading = false;
    /** True while the space key is held past the long-press threshold. */
    private volatile boolean spaceHeld = false;
    /** True when the current recording was started by holding space. */
    private volatile boolean spaceInitiated = false;
    /** User intent: recording should be on (mic tap toggle or space held). */
    private volatile boolean wantRecording = false;
    private int viewMode = MODE_MINIMAL;
    private volatile boolean micLongPressed = false;
    private volatile boolean keyboardLongPressed = false;
    // v7 shift three-state (standard): 0 = lowercase (hollow arrow),
    // 1 = one-shot uppercase (filled arrow; next letter uppercase, then
    // auto back to lowercase), 2 = caps lock (whole key dark-filled;
    // double-tap shift to enter, tap again to release).
    private static final int SHIFT_LOWER = 0;
    private static final int SHIFT_ONCE = 1;
    private static final int SHIFT_LOCK = 2;
    private static final long DOUBLE_TAP_MS = 300;
    private int shiftState = SHIFT_LOWER;
    private long lastShiftTapMs = 0;
    private boolean caps() { return shiftState != SHIFT_LOWER; }
    private Thread recordThread;
    private AudioRecord recorder;
    private long session = 0;
    private final StringBuilder committed = new StringBuilder();
    private String partial = "";

    private Button spaceButton;
    private Button micButton;

    // v6: key-press preview bubble + distinct delete/space key sounds.
    private final List<Button> charKeys = new ArrayList<>();
    private final Map<Button, String> charKeyText = new HashMap<>();
    private Button previewKey;
    private PopupWindow previewPopup;
    private TextView previewText;

    // v9: letter keys carry a corner hint symbol (as in the reference
    // keyboard the user approved); long-pressing a letter pops up a
    // slide-to-select strip of related symbols, corner hint first.
    private static final Map<Character, String[]> LONG_PRESS_SYMBOLS = new HashMap<>();
    static {
        LONG_PRESS_SYMBOLS.put('q', new String[]{"1", "!", "\u00A1"});
        LONG_PRESS_SYMBOLS.put('w', new String[]{"2", "@"});
        LONG_PRESS_SYMBOLS.put('e', new String[]{"3", "\u20AC", "\u00A3", "\u00A5", "%"});
        LONG_PRESS_SYMBOLS.put('r', new String[]{"4", "$", "\u20BD"});
        LONG_PRESS_SYMBOLS.put('t', new String[]{"5", "%", "\u2030"});
        LONG_PRESS_SYMBOLS.put('y', new String[]{"6", "^", "\u00B0"});
        LONG_PRESS_SYMBOLS.put('u', new String[]{"7", "&", "*"});
        LONG_PRESS_SYMBOLS.put('i', new String[]{"8", "*", "\u221E"});
        LONG_PRESS_SYMBOLS.put('o', new String[]{"9", "(", "["});
        LONG_PRESS_SYMBOLS.put('p', new String[]{"0", ")", "]"});
        LONG_PRESS_SYMBOLS.put('a', new String[]{"-", "\u2013", "\u2014"});
        LONG_PRESS_SYMBOLS.put('s', new String[]{"/", "\\", "|"});
        LONG_PRESS_SYMBOLS.put('d', new String[]{":", ";"});
        LONG_PRESS_SYMBOLS.put('f', new String[]{";", ":"});
        LONG_PRESS_SYMBOLS.put('g', new String[]{"(", "[", "{"});
        LONG_PRESS_SYMBOLS.put('h', new String[]{")", "]", "}"});
        LONG_PRESS_SYMBOLS.put('j', new String[]{"~", "`"});
        LONG_PRESS_SYMBOLS.put('k', new String[]{"'", "\u2018", "\u2019"});
        LONG_PRESS_SYMBOLS.put('l', new String[]{"\"", "\u201C", "\u201D"});
        LONG_PRESS_SYMBOLS.put('z', new String[]{"@", "\u00A4"});
        LONG_PRESS_SYMBOLS.put('x', new String[]{"_", "-"});
        LONG_PRESS_SYMBOLS.put('c', new String[]{"#", "\uFF03"});
        LONG_PRESS_SYMBOLS.put('v', new String[]{"&", "\u00A7"});
        LONG_PRESS_SYMBOLS.put('b', new String[]{"?", "\uFF1F"});
        LONG_PRESS_SYMBOLS.put('n', new String[]{"!", "\uFF01"});
        LONG_PRESS_SYMBOLS.put('m', new String[]{"\u2026", ".", "\u00B7"});
    }
    private final Map<Button, String[]> charKeyCandidates = new HashMap<>();
    private boolean candidateActive = false;
    private String[] candidateList;
    private int candidateIndex = 0;
    private float pressDownRawX = 0;
    private PopupWindow candidatePopup;
    private final List<TextView> candidateCells = new ArrayList<>();
    // v10 symbol panel categories: 0=123 (nine-grid numpad), 1=引号,
    // 2=常用 (favourites; 货币 removed at user request), 3=粘贴
    // (clipboard history; 数学 replaced, renamed 历史->粘贴 in v11).
    private int symbolPage = 1; // v13: 符号 entry defaults to 引号 symbol page, not 123 numpad
    // v10: long-press symbol strip delay. v9's 325ms stole the preview
    // before the user could read it; 550ms lets the magnified preview
    // stay up while held, then swaps to the strip.
    private static final long CANDIDATE_LONG_PRESS_MS = 550;

    // v10 clipboard: latest copied text shown as a strip atop the full
    // keyboard (tap = paste all); history kept locally for the 粘贴 page.
    private static final String CLIP_PREFS = "clipboard_history";
    private static final String CLIP_KEY = "items";
    // v18: hash of the clipboard text last pasted via the top strip.
    // That same content is not offered again; a new copy (different
    // content) shows the strip again. History （粘贴 page) unaffected.
    private static final String CLIP_STRIP_DISMISSED_KEY = "strip_dismissed_hash";
    private static final String FAV_KEY = "favorites";
    private static final int CLIP_MAX_ITEMS = 50;
    private static final int CLIP_MAX_CHARS = 10000;
    private ClipboardManager clipboardManager;
    private final ClipboardManager.OnPrimaryClipChangedListener clipListener =
            this::captureClipboard;
    // v11: scroll offset to restore after a 常用 drag-reorder rebuild,
    // so the list does not jump back to the top on drop.
    private int favScrollRestore = -1;

    // v10 key sounds via SoundPool on the system's own keypress files.
    private SoundPool keySoundPool;
    private int sndDelete = 0, sndSpace = 0, sndReturn = 0;
    private volatile boolean keySoundsLoaded = false;

    @Override
    public void onCreate() {
        super.onCreate();
        // Default IME may read the clipboard; no extra permission needed.
        try {
            clipboardManager =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboardManager != null) {
                clipboardManager.addPrimaryClipChangedListener(clipListener);
            }
        } catch (Exception ignored) {}
        captureClipboard();
        initKeySounds();
    }

    @Override
    public View onCreateInputView() {
        return buildInputView();
    }

    private View buildInputView() {
        preloadModel();
        switch (viewMode) {
            case MODE_VOICE: return buildVoiceView();
            case MODE_KEYS: return buildKeyboardView(false);
            case MODE_SYMBOLS: return buildKeyboardView(true);
            default: return buildMinimalView();
        }
    }

    private void showMode(int mode) {
        viewMode = mode;
        setInputView(buildInputView());
    }

    /** v3 minimal default: only a mic button at the far right, rest transparent. */
    private View buildMinimalView() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setPadding(dp(8), dp(8), dp(8), dp(10));
        micButton = createMicButton();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(64), dp(64));
        lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        root.addView(micButton, lp);
        spaceButton = null;
        return root;
    }

    /** Expanded voice view: mic row above a single bottom row (56dp, v1 height). */
    private View buildVoiceView() {
        LinearLayout root = panelRoot();

        LinearLayout micRow = new LinearLayout(this);
        micRow.setOrientation(LinearLayout.HORIZONTAL);
        micRow.setGravity(Gravity.END);
        micButton = createMicButton();
        micRow.addView(micButton, new LinearLayout.LayoutParams(dp(64), dp(52)));
        root.addView(micRow, new LinearLayout.LayoutParams(-1, dp(52)));

        // Bottom row, left to right (v5, zh/en key removed):
        // ⌨ keyboard (tap = built-in full keyboard, long-press = system
        // IME picker) / 空格 / ⏎ enter / ⌫ delete. Space stays the longest.
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(keyboardKey(MODE_KEYS), weightLp(1.3f));

        spaceButton = new Button(this);
        spaceButton.setAllCaps(false);
        spaceButton.setText(recording && spaceInitiated ? "松手结束" : "空格");
        spaceButton.setTextSize(15);
        spaceButton.setTextColor(Color.WHITE);
        spaceButton.setBackground(keyBackground(recording && spaceInitiated));
        spaceButton.setOnTouchListener(this::onSpaceTouch);
        row.addView(spaceButton, weightLp(3.6f));

        row.addView(keyButton("\u23CE", "回车", 20, v -> sendKey(KeyEvent.KEYCODE_ENTER)), weightLp(1.1f));
        row.addView(deleteButton(20, false), weightLp(1.1f));

        root.addView(row, new LinearLayout.LayoutParams(-1, dp(56)));
        return root;
    }

    // ---- Built-in full keyboard (letters/digits/punctuation + symbols) ----

    private View buildKeyboardView(boolean symbols) {
        charKeys.clear();
        charKeyText.clear();
        charKeyCandidates.clear();
        dismissPreview();
        dismissCandidates();
        micButton = null;
        spaceButton = null;
        LinearLayout root = panelRoot();
        root.setPadding(dp(6), dp(6), dp(6), dp(8));

        // v10 clipboard strip on top of the full keyboard (letters and
        // symbol pages alike): latest copied text, tap to paste it all.
        captureClipboard();
        View clipStrip = clipboardStrip();
        if (clipStrip != null) {
            root.addView(clipStrip, new LinearLayout.LayoutParams(-1, dp(42)));
        }

        if (symbols) {
            if (symbolPage == 0) {
                // v10: 123 category is a nine-grid numpad (reference
                // screenshot). Its bottom-row 符号 key jumps to the
                // category pages (引号 first), whose bottom row switches
                // between 123/引号/常用/粘贴, so navigation is closed-loop.
                buildNumpad(root);
                return root;
            }
            if (symbolPage == 2 || symbolPage == 3) {
                buildListPage(root, symbolPage == 2);
            } else {
                // Category symbol panel: three symbol rows.
                for (String[] r : symbolRows(symbolPage)) {
                    LinearLayout row = keyRow();
                    for (final String sym : r) {
                        row.addView(charKey(sym, 17), weightLp(1f));
                    }
                    root.addView(row, new LinearLayout.LayoutParams(-1, dp(52)));
                }
            }
            LinearLayout bottom = keyRow();
            bottom.addView(keyButton("ABC", "返回字母键盘", 15,
                    v -> showMode(MODE_KEYS)), weightLp(1.35f));
            String[] cats = {"123", "\u5F15\u53F7", "\u5E38\u7528", "\u7C98\u8D34"};
            float[] catWeights = {1.1f, 1.35f, 1.35f, 1.35f};
            for (int i = 0; i < cats.length; i++) {
                final int page = i;
                Button cat = keyButton(cats[i], cats[i], 15,
                        v -> { symbolPage = page; showMode(MODE_SYMBOLS); });
                if (page == symbolPage) cat.setBackground(highlightBackground());
                bottom.addView(cat, weightLp(catWeights[i]));
            }
            bottom.addView(deleteButton(20, true), weightLp(1.9f));
            root.addView(bottom, new LinearLayout.LayoutParams(-1, dp(56)));
            return root;
        }

        // v9 letters: no number row (digits live on corner hints /
        // long-press and the 123 symbol page), three letter rows as in
        // the approved mockup.
        addLetterRow(root, "qwertyuiop", 0f);
        addLetterRow(root, "asdfghjkl", 0.5f);

        // Shift / zxcvbnm / delete (delete on this second-from-bottom
        // row, wide, same width as shift).
        LinearLayout row = keyRow();
        row.addView(shiftButton(), weightLp(1.45f));
        for (final char c : "zxcvbnm".toCharArray()) {
            row.addView(letterKey(c), weightLp(1f));
        }
        row.addView(deleteButton(18, true), weightLp(1.45f));
        root.addView(row, new LinearLayout.LayoutParams(-1, dp(52)));

        // Bottom row: \u7B26\u53F7 / \u2328 (tap = back to voice, long-press =
        // system IME picker) / \u7A7A\u683C / \u6362\u884C. No delete and no
        // separate enter key here; \u6362\u884C is the enter key.
        LinearLayout bottom = keyRow();
        bottom.addView(keyButton("\u7B26\u53F7", "\u7B26\u53F7\u9762\u677F", 15,
                v -> { symbolPage = 1; showMode(MODE_SYMBOLS); }), weightLp(1.3f));
        bottom.addView(keyboardKey(MODE_VOICE), weightLp(1.3f));
        // Typing space is half-width (English words/URLs); the voice-view
        // space key stays full-width as before.
        bottom.addView(keyButton("\u7A7A\u683C", "\u7A7A\u683C", 15,
                v -> { playSpaceSound(); commitRaw(" "); }), weightLp(3.2f));
        bottom.addView(keyButton("\u6362\u884C", "\u6362\u884C", 16,
                v -> { playEnterSound(); sendKey(KeyEvent.KEYCODE_ENTER); }), weightLp(1.7f));
        root.addView(bottom, new LinearLayout.LayoutParams(-1, dp(56)));
        return root;
    }

    /** Symbol rows for the 引号 page (10 per row, three rows). */
    private String[][] symbolRows(int page) {
        switch (page) {
            case 1: // \u5F15\u53F7: quotes, brackets, Chinese punctuation
                return new String[][]{
                    {"\u201C", "\u201D", "\u2018", "\u2019", "\u300C", "\u300D", "\u300E", "\u300F", "\u300A", "\u300B"},
                    {"\uFF08", "\uFF09", "\u3010", "\u3011", "\u3014", "\u3015", "\u3008", "\u3009", "\u00AB", "\u00BB"},
                    {"\uFF0C", "\u3002", "\uFF01", "\uFF1F", "\u3001", "\uFF1A", "\uFF1B", "\u2026", "\u2014", "\u00B7"},
                };
            default: // 123 is the numpad, 2 is favourites, 3 is clipboard
                     // history; none of them uses symbol rows (v10).
                return new String[0][0];
        }
    }


    // ---- v10 clipboard strip + history ----

    private String readClipboardText() {
        try {
            if (clipboardManager == null) {
                clipboardManager =
                    (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            }
            if (clipboardManager == null || !clipboardManager.hasPrimaryClip()) return null;
            ClipData clip = clipboardManager.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return null;
            CharSequence cs = clip.getItemAt(0).coerceToText(this);
            if (cs == null) return null;
            String t = cs.toString();
            return t.trim().isEmpty() ? null : t;
        } catch (Exception e) {
            return null;
        }
    }

    /** Record the current clipboard text into local history (dedup, newest first). */
    private void captureClipboard() {
        String t = readClipboardText();
        if (t == null) return;
        if (t.length() > CLIP_MAX_CHARS) t = t.substring(0, CLIP_MAX_CHARS);
        List<String> items = loadClipHistory();
        if (!items.isEmpty() && items.get(0).equals(t)) return;
        items.remove(t);
        items.add(0, t);
        while (items.size() > CLIP_MAX_ITEMS) items.remove(items.size() - 1);
        saveClipHistory(items);
    }

    private List<String> loadClipHistory() { return loadStringList(CLIP_KEY); }
    private void saveClipHistory(List<String> items) { saveStringList(CLIP_KEY, items); }
    private List<String> loadFavorites() { return loadStringList(FAV_KEY); }
    private void saveFavorites(List<String> items) { saveStringList(FAV_KEY, items); }

    /** Add text to 常用 favourites (dedup, newest first, capped). */
    private void addToFavorites(String text) {
        if (text == null || text.trim().isEmpty()) return;
        String t = text.length() > CLIP_MAX_CHARS
                ? text.substring(0, CLIP_MAX_CHARS) : text;
        List<String> cur = loadFavorites();
        cur.remove(t);
        cur.add(0, t);
        while (cur.size() > CLIP_MAX_ITEMS) cur.remove(cur.size() - 1);
        saveFavorites(cur);
    }

    private List<String> loadStringList(String key) {
        List<String> items = new ArrayList<>();
        try {
            SharedPreferences sp = getSharedPreferences(CLIP_PREFS, MODE_PRIVATE);
            JSONArray arr = new JSONArray(sp.getString(key, "[]"));
            for (int i = 0; i < arr.length(); i++) items.add(arr.optString(i));
        } catch (Exception ignored) {}
        return items;
    }

    private void saveStringList(String key, List<String> items) {
        try {
            JSONArray arr = new JSONArray();
            for (String t : items) arr.put(t);
            getSharedPreferences(CLIP_PREFS, MODE_PRIVATE).edit()
                    .putString(key, arr.toString()).apply();
        } catch (Exception ignored) {}
    }

    /** SHA-256 hex of clipboard text, for the v18 strip-dismissed mark. */
    private String clipTextHash(String text) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(text.hashCode());
        }
    }

    /**
     * Top strip of the full keyboard: the just-copied content previewed
     * across the whole bar; one tap pastes the full text. Hidden when
     * the clipboard is empty (no placeholder, keyboard keeps its height).
     * v18: also hidden once this exact content has been pasted via the
     * strip, so one copy is only offered once; copying something new
     * (different content) brings the strip back.
     */
    private View clipboardStrip() {
        final String text = readClipboardText();
        if (text == null) return null;
        final String hash = clipTextHash(text);
        String dismissed = getSharedPreferences(CLIP_PREFS, MODE_PRIVATE)
                .getString(CLIP_STRIP_DISMISSED_KEY, null);
        if (hash.equals(dismissed)) return null;
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText("\uD83D\uDCCB " + text.replace('\n', ' '));
        b.setTextSize(14);
        b.setTextColor(Color.rgb(200, 220, 255));
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setContentDescription("剪贴板：点按粘贴全部内容，长按收藏到常用");
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        bg.setColor(Color.rgb(45, 52, 66));
        bg.setStroke(dp(1), Color.rgb(90, 130, 200));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -1);
        lp.leftMargin = dp(3); lp.rightMargin = dp(3);
        lp.topMargin = dp(2); lp.bottomMargin = dp(2);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            vibrate(15);
            // v18: remember this content as already pasted and hide the
            // strip right away; it only returns for a new copy.
            getSharedPreferences(CLIP_PREFS, MODE_PRIVATE).edit()
                    .putString(CLIP_STRIP_DISMISSED_KEY, hash).apply();
            v.setVisibility(View.GONE);
            commitRaw(text);
        });
        // Long-press the strip: save current copied content into 常用.
        // (v18: long-press neither pastes nor hides the strip.)
        b.setOnLongClickListener(v -> {
            vibrate(25);
            addToFavorites(text);
            return true;
        });
        return b;
    }

    /**
     * 常用 (favourites) and 粘贴 (clipboard history) list pages.
     * Tap an entry to paste it. 常用 long-press deletes the entry;
     * 粘贴 long-press saves the entry into 常用. 粘贴 entries also
     * carry a ☆ button (★ when saved; tap toggles). 常用 page has an
     * add-entry at the top that saves the current clipboard in one tap,
     * the top clipboard strip long-press also saves into 常用, and
     * the "+" button opens an editor page for manual entries.
     * v11: each 常用 entry carries a ≡ drag handle at its far right;
     * holding the handle and dragging up/down reorders the entries
     * (most-used on top), and the new order is saved on drop.
     */
    private void buildListPage(LinearLayout root, final boolean favorites) {
        final List<String> items = favorites ? loadFavorites() : loadClipHistory();
        final List<String> favs = loadFavorites();
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        if (favorites) {
            // Add entry inside 常用: one tap saves the current clipboard.
            final String clip = readClipboardText();
            Button add = new Button(this);
            add.setAllCaps(false);
            add.setText(clip == null
                    ? "＋ 剪贴板是空的，复制内容后可一键加入常用"
                    : "＋ 把当前剪贴板加入常用：" + clip.replace('\n', ' '));
            add.setTextSize(15);
            add.setTextColor(Color.rgb(200, 220, 255));
            add.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            add.setSingleLine(true);
            add.setEllipsize(TextUtils.TruncateAt.END);
            add.setPadding(dp(12), 0, dp(12), 0);
            add.setBackground(highlightBackground());
            add.setContentDescription("把当前剪贴板内容加入常用");
            if (clip != null) {
                add.setOnClickListener(v -> {
                    vibrate(15);
                    addToFavorites(clip);
                    showMode(MODE_SYMBOLS);
                });
            }
            LinearLayout addRow = new LinearLayout(this);
            addRow.setOrientation(LinearLayout.HORIZONTAL);
            addRow.addView(add, weightLp(1f));
            // "+" manual add: opens a simple editor page to type any
            // text (e.g. a home address) and save it as a favourite.
            Button plus = new Button(this);
            plus.setAllCaps(false);
            plus.setText("\uFF0B");
            plus.setTextSize(22);
            plus.setTextColor(Color.WHITE);
            plus.setBackground(highlightBackground());
            plus.setContentDescription("手动添加常用");
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(52), -1);
            plp.leftMargin = dp(3); plp.rightMargin = dp(3);
            plus.setOnClickListener(v -> {
                vibrate(15);
                try {
                    Intent i = new Intent(this, FavoriteEditActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception ignored) {}
            });
            addRow.addView(plus, plp);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, dp(48));
            alp.topMargin = dp(2); alp.bottomMargin = dp(2);
            list.addView(addRow, alp);
        }
        if (items.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(favorites
                    ? "常用是空的：点上面一键加入，或去「粘贴」页长按条目收藏"
                    : "暂无可粘贴内容，复制一段文字后会出现在这里");
            empty.setTextSize(15);
            empty.setTextColor(Color.rgb(170, 170, 175));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(12), 0, dp(12), 0);
            list.addView(empty, new LinearLayout.LayoutParams(-1, dp(52)));
        }
        // v11: entry rows kept for drag-reorder (常用 only); the dragged
        // row follows the finger via translationY while siblings shift
        // aside, and the reorder is committed + saved on drop.
        final List<View> entryRows = new ArrayList<>();
        list.setClipChildren(false);
        list.setClipToPadding(false);
        for (int idx = 0; idx < items.size(); idx++) {
            final String item = items.get(idx);
            final int entryIndex = idx;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setText(item.replace('\n', ' '));
            b.setTextSize(15);
            b.setTextColor(Color.WHITE);
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            b.setSingleLine(true);
            b.setEllipsize(TextUtils.TruncateAt.END);
            b.setPadding(dp(12), 0, dp(12), 0);
            b.setBackground(keyBackground(false));
            b.setContentDescription("粘贴：" + item);
            b.setOnClickListener(v -> { vibrate(15); commitRaw(item); });
            b.setOnLongClickListener(v -> {
                vibrate(25);
                if (favorites) {
                    // 常用 entry long-press: delete it.
                    List<String> cur = loadFavorites();
                    cur.remove(item);
                    saveFavorites(cur);
                } else {
                    // 粘贴 entry long-press: save it into 常用.
                    addToFavorites(item);
                }
                showMode(MODE_SYMBOLS);
                return true;
            });
            row.addView(b, weightLp(1f));
            if (!favorites) {
                final boolean saved = favs.contains(item);
                Button star = new Button(this);
                star.setAllCaps(false);
                star.setText(saved ? "\u2605" : "\u2606");
                star.setTextSize(20);
                star.setTextColor(saved ? Color.rgb(255, 193, 7) : Color.WHITE);
                star.setBackground(keyBackground(false));
                star.setContentDescription(saved ? "取消收藏" : "收藏到常用");
                LinearLayout.LayoutParams slp =
                        new LinearLayout.LayoutParams(dp(52), -1);
                slp.leftMargin = dp(3); slp.rightMargin = dp(3);
                star.setOnClickListener(v -> {
                    vibrate(15);
                    List<String> cur = loadFavorites();
                    if (cur.contains(item)) cur.remove(item);
                    else { cur.add(0, item); }
                    while (cur.size() > CLIP_MAX_ITEMS) cur.remove(cur.size() - 1);
                    saveFavorites(cur);
                    showMode(MODE_SYMBOLS);
                });
                row.addView(star, slp);
            }
            if (favorites) {
                // v11 drag handle at the far right of each 常用 entry:
                // hold ≡ and drag up/down to reorder. It is a separate
                // view from the entry button, so tap-to-paste and
                // long-press-to-delete on the entry itself are untouched.
                TextView handle = new TextView(this);
                handle.setText("\u2261");
                handle.setTextSize(22);
                handle.setTextColor(Color.rgb(200, 200, 205));
                handle.setGravity(Gravity.CENTER);
                handle.setBackground(keyBackground(false));
                handle.setContentDescription("拖动排序：按住上下拖动调整顺序");
                LinearLayout.LayoutParams hlp =
                        new LinearLayout.LayoutParams(dp(52), -1);
                hlp.leftMargin = dp(3); hlp.rightMargin = dp(3);
                row.addView(handle, hlp);
                attachDragHandle(handle, row, b, entryIndex, entryRows,
                        items, scroll);
            }
            entryRows.add(row);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
            lp.topMargin = dp(2); lp.bottomMargin = dp(2);
            list.addView(row, lp);
        }
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, dp(156)));
        if (favorites && favScrollRestore >= 0) {
            final int y = favScrollRestore;
            favScrollRestore = -1;
            scroll.post(() -> scroll.scrollTo(0, y));
        }
    }

    /**
     * v11 drag-reorder for 常用 entries. Holding the ≡ handle grabs the
     * row: it highlights, lifts (elevation) and follows the finger via
     * translationY while the rows it passes shift aside to open a gap.
     * On drop the new order is written back to local storage (same
     * SharedPreferences list, so it survives reopening) and the page is
     * rebuilt in the new order with the scroll offset restored. Views
     * are never removed mid-drag (that would cancel the touch stream);
     * only translations move until the drop commits.
     */
    private void attachDragHandle(final View handle, final View row,
            final Button entryButton, final int index,
            final List<View> entryRows, final List<String> items,
            final ScrollView scroll) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float startRawY = 0;
            private float step = 0;
            private int target = index;
            private boolean dragging = false;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: {
                        if (items.size() < 2) return true;
                        dragging = true;
                        target = index;
                        startRawY = e.getRawY();
                        step = row.getHeight() + dp(4); // row + margins
                        if (step <= 0) step = dp(52);
                        // Keep the ScrollView from stealing the drag.
                        scroll.requestDisallowInterceptTouchEvent(true);
                        vibrate(15);
                        entryButton.setBackground(highlightBackground());
                        handle.setBackground(highlightBackground());
                        row.setElevation(dp(6));
                        row.setAlpha(0.92f);
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE: {
                        if (!dragging) return true;
                        float dy = e.getRawY() - startRawY;
                        float minDy = -index * step;
                        float maxDy = (items.size() - 1 - index) * step;
                        dy = Math.max(minDy, Math.min(maxDy, dy));
                        row.setTranslationY(dy);
                        int newTarget = index + Math.round(dy / step);
                        newTarget = Math.max(0,
                                Math.min(items.size() - 1, newTarget));
                        if (newTarget != target) {
                            target = newTarget;
                            vibrate(10);
                            for (int i = 0; i < entryRows.size(); i++) {
                                if (i == index) continue;
                                float shift = 0;
                                if (index < i && i <= target) shift = -step;
                                else if (target <= i && i < index) shift = step;
                                entryRows.get(i).animate()
                                        .translationY(shift).setDuration(120)
                                        .start();
                            }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        if (!dragging) return true;
                        dragging = false;
                        scroll.requestDisallowInterceptTouchEvent(false);
                        boolean commit = e.getActionMasked()
                                == MotionEvent.ACTION_UP && target != index;
                        if (commit) {
                            List<String> reordered = new ArrayList<>(items);
                            String moved = reordered.remove(index);
                            reordered.add(target, moved);
                            saveFavorites(reordered);
                            favScrollRestore = scroll.getScrollY();
                            vibrate(25);
                            showMode(MODE_SYMBOLS);
                        } else {
                            // No move (or cancelled): settle back in place.
                            row.animate().translationY(0).setDuration(120)
                                    .start();
                            for (int i = 0; i < entryRows.size(); i++) {
                                if (i == index) continue;
                                entryRows.get(i).animate().translationY(0)
                                        .setDuration(120).start();
                            }
                            entryButton.setBackground(keyBackground(false));
                            handle.setBackground(keyBackground(false));
                            row.setElevation(0);
                            row.setAlpha(1f);
                        }
                        return true;
                    }
                    default:
                        return true;
                }
            }
        });
    }

    /**
     * v10 nine-grid numpad (123 category), after the user's reference:
     * left column @ % - + (four small keys spanning the digit rows),
     * 1-9 big keys, right column delete/space/comma, bottom row
     * back-to-letters / 符号 (to category pages) / 0 / . / 换行.
     */
    private void buildNumpad(LinearLayout root) {
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        for (String sym : new String[]{"@", "%", "-", "+"}) {
            leftCol.addView(charKey(sym, 18), vWeightLp(1f));
        }
        main.addView(leftCol, weightLp(0.85f));

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        String[][] digits = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}};
        for (int r = 0; r < 3; r++) {
            LinearLayout row = keyRow();
            for (String d : digits[r]) row.addView(charKey(d, 26), weightLp(1.35f));
            if (r == 0) {
                row.addView(deleteButton(20, true), weightLp(1.15f));
            } else if (r == 1) {
                row.addView(keyButton("\u7A7A\u683C", "\u7A7A\u683C", 15,
                        v -> { playSpaceSound(); commitRaw(" "); }), weightLp(1.15f));
            } else {
                // Reference shows an emoji key here; we have no emoji
                // panel, so it is the common comma instead.
                row.addView(charKey(",", 22), weightLp(1.15f));
            }
            center.addView(row, vWeightLp(1f));
        }
        main.addView(center, weightLp(0.85f + 1.35f * 3 + 1.15f));
        root.addView(main, new LinearLayout.LayoutParams(-1, dp(156)));

        LinearLayout bottom = keyRow();
        bottom.addView(keyButton("\u2190", "返回字母键盘", 20,
                v -> showMode(MODE_KEYS)), weightLp(0.85f));
        bottom.addView(keyButton("\u7B26\u53F7", "\u7B26\u53F7\u5206\u7C7B", 15,
                v -> { symbolPage = 1; showMode(MODE_SYMBOLS); }), weightLp(1.35f));
        bottom.addView(charKey("0", 26), weightLp(1.35f));
        bottom.addView(charKey(".", 26), weightLp(1.35f));
        bottom.addView(keyButton("\u6362\u884C", "\u6362\u884C", 16,
                v -> { playEnterSound(); sendKey(KeyEvent.KEYCODE_ENTER); }), weightLp(1.15f));
        root.addView(bottom, new LinearLayout.LayoutParams(-1, dp(56)));
    }

    /** Lighter key background marking the current symbol category. */
    private StateListDrawable highlightBackground() {
        GradientDrawable pressed = new GradientDrawable();
        pressed.setCornerRadius(dp(8));
        pressed.setColor(Color.rgb(140, 141, 146));
        GradientDrawable normal = new GradientDrawable();
        normal.setCornerRadius(dp(8));
        normal.setColor(Color.rgb(110, 111, 116));
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed}, pressed);
        d.addState(new int[]{}, normal);
        return d;
    }

    private void addLetterRow(LinearLayout root, String letters, float sideSpacer) {
        LinearLayout row = keyRow();
        if (sideSpacer > 0) row.addView(new View(this), weightLp(sideSpacer));
        for (final char c : letters.toCharArray()) {
            row.addView(letterKey(c), weightLp(1f));
        }
        if (sideSpacer > 0) row.addView(new View(this), weightLp(sideSpacer));
        root.addView(row, new LinearLayout.LayoutParams(-1, dp(52)));
    }

    /** Letter key with corner hint + long-press symbol strip (v9). */
    private Button letterKey(char c) {
        final String s = caps() ? String.valueOf(Character.toUpperCase(c)) : String.valueOf(c);
        return charKey(s, 18, LONG_PRESS_SYMBOLS.get(c));
    }

    private LinearLayout panelRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(32, 33, 36));
        root.setPadding(dp(8), dp(8), dp(8), dp(10));
        return root;
    }

    private LinearLayout keyRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(2), 0, dp(2));
        return row;
    }

    /**
     * The merged keyboard key: tap switches between the voice view and the
     * built-in full keyboard; long-press opens the system IME picker so
     * another input method can be chosen.
     */
    private Button keyboardKey(final int tapTargetMode) {
        Button b = keyButton("\u2328", "键盘：点按切换语音与全键盘，长按选择其他输入法", 20, null);
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    vibrate(15);
                    keyboardLongPressed = false;
                    ui.postDelayed(keyboardLongPressRunnable, LONG_PRESS_MS);
                    return true;
                case MotionEvent.ACTION_UP:
                    ui.removeCallbacks(keyboardLongPressRunnable);
                    if (!keyboardLongPressed) {
                        stopTalkingForSwitch();
                        showMode(tapTargetMode);
                    }
                    keyboardLongPressed = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    ui.removeCallbacks(keyboardLongPressRunnable);
                    keyboardLongPressed = false;
                    return true;
                default:
                    return true;
            }
        });
        return b;
    }

    private final Runnable keyboardLongPressRunnable = () -> {
        keyboardLongPressed = true;
        vibrate(25);
        stopTalkingForSwitch();
        InputMethodManager imm =
            (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showInputMethodPicker();
    };

    private void stopTalkingForSwitch() {
        if (wantRecording || recording || loading) {
            wantRecording = false;
            spaceInitiated = false;
            stopRecording(true);
        }
    }

    /**
     * Delete key with hold-to-repeat. Sound only in the full keyboard
     * (v8); in the voice view keys buzz but stay silent.
     */
    private Button deleteButton(int textSp, boolean sound) {
        Button b = keyButton("\u232B", "删除", textSp, null);
        final Runnable[] repeat = new Runnable[1];
        repeat[0] = () -> {
            vibrate(10);
            sendKey(KeyEvent.KEYCODE_DEL);
            ui.postDelayed(repeat[0], 60);
        };
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    vibrate(15);
                    if (sound) playDeleteSound();
                    sendKey(KeyEvent.KEYCODE_DEL);
                    ui.postDelayed(repeat[0], 400);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    ui.removeCallbacks(repeat[0]);
                    return true;
                default:
                    return true;
            }
        });
        return b;
    }

    // ---- Mic button: tap = start/stop talking, long-press = expand/collapse ----

    private Button createMicButton() {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText("\uD83C\uDFA4");
        b.setTextSize(24);
        b.setTextColor(Color.WHITE);
        b.setContentDescription("麦克风：点按说话，长按展开或收回键盘");
        b.setBackground(micBackground(recording || wantRecording));
        b.setOnTouchListener(this::onMicTouch);
        return b;
    }

    private GradientDrawable micBackground(boolean active) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(active ? Color.rgb(183, 28, 28) : Color.rgb(66, 66, 70));
        return d;
    }

    private void setMicUi(boolean active) {
        ui.post(() -> {
            if (micButton != null) micButton.setBackground(micBackground(active));
        });
    }

    private final Runnable micLongPressRunnable = () -> {
        micLongPressed = true;
        vibrate(25);
        showMode(viewMode == MODE_MINIMAL ? MODE_VOICE : MODE_MINIMAL);
    };

    private boolean onMicTouch(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                micLongPressed = false;
                ui.postDelayed(micLongPressRunnable, LONG_PRESS_MS);
                return true;
            case MotionEvent.ACTION_UP:
                ui.removeCallbacks(micLongPressRunnable);
                // Short tap fires on lift (fast, no waiting out the long-press
                // threshold); a held press already expanded/collapsed above.
                if (!micLongPressed) toggleMicTalking();
                micLongPressed = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                ui.removeCallbacks(micLongPressRunnable);
                micLongPressed = false;
                return true;
            default:
                return true;
        }
    }

    private void toggleMicTalking() {
        if (wantRecording || recording || loading) {
            wantRecording = false;
            vibrate(25);
            stopRecording(true);
            setMicUi(false);
            setSpaceUi(false, "空格");
        } else {
            wantRecording = true;
            vibrate(50);
            setMicUi(true);
            startTalking();
        }
    }

    /** Key background with a pressed state; active = red (recording/shift). */
    private StateListDrawable keyBackground(boolean active) {
        GradientDrawable pressed = new GradientDrawable();
        pressed.setCornerRadius(dp(8));
        pressed.setColor(active ? Color.rgb(211, 47, 47) : Color.rgb(96, 97, 102));
        GradientDrawable normal = new GradientDrawable();
        normal.setCornerRadius(dp(8));
        normal.setColor(active ? Color.rgb(183, 28, 28) : Color.rgb(66, 66, 70));
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed}, pressed);
        d.addState(new int[]{}, normal);
        return d;
    }

    /**
     * v7 shift key, standard three-state: tap = one-shot uppercase
     * (filled arrow, auto-lowercase after one letter); tap again while
     * one-shot (outside the double-tap window) cancels; double-tap
     * (~300ms) = caps lock (whole key dark-filled); tap while locked
     * releases. Vibration on press as in v6.
     */
    private Button shiftButton() {
        Button b = keyButton("", "大小写：点按一次大写，双击锁定大写，再点解除", 18, null);
        b.setBackground(shiftBackground());
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    vibrate(15);
                    b.setPressed(true);
                    return true;
                case MotionEvent.ACTION_UP:
                    b.setPressed(false);
                    long now = System.currentTimeMillis();
                    if (shiftState == SHIFT_LOCK) {
                        shiftState = SHIFT_LOWER;
                        lastShiftTapMs = 0;
                    } else if (shiftState == SHIFT_ONCE
                            && now - lastShiftTapMs <= DOUBLE_TAP_MS) {
                        shiftState = SHIFT_LOCK;
                        lastShiftTapMs = 0;
                    } else if (shiftState == SHIFT_ONCE) {
                        shiftState = SHIFT_LOWER;
                        lastShiftTapMs = 0;
                    } else {
                        shiftState = SHIFT_ONCE;
                        lastShiftTapMs = now;
                    }
                    showMode(MODE_KEYS);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    b.setPressed(false);
                    return true;
                default:
                    return true;
            }
        });
        return b;
    }

    private StateListDrawable shiftBackground() {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed},
                new ShiftKeyDrawable(shiftState, true));
        d.addState(new int[]{}, new ShiftKeyDrawable(shiftState, false));
        return d;
    }

    /**
     * Shift key face drawn directly (no font glyph, so hollow vs filled
     * renders the same on MagicOS): rounded key + up-arrow. Lowercase =
     * hollow arrow outline; one-shot = solid filled arrow on the normal
     * key colour; caps lock = solid arrow on a whole-key dark fill.
     */
    private class ShiftKeyDrawable extends Drawable {
        private final int state;
        private final boolean pressed;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ShiftKeyDrawable(int state, boolean pressed) {
            this.state = state;
            this.pressed = pressed;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect r = getBounds();
            int keyColor;
            if (state == SHIFT_LOCK) {
                keyColor = pressed ? Color.rgb(45, 45, 50) : Color.rgb(12, 12, 14);
            } else {
                keyColor = pressed ? Color.rgb(96, 97, 102) : Color.rgb(66, 66, 70);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(keyColor);
            canvas.drawRoundRect(r.left, r.top, r.right, r.bottom,
                    dp(8), dp(8), paint);
            if (state == SHIFT_LOCK) {
                // Light rim so the dark-filled key reads as "locked on"
                // against the dark panel.
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1));
                paint.setColor(Color.rgb(170, 170, 175));
                canvas.drawRoundRect(r.left + dp(1), r.top + dp(1),
                        r.right - dp(1), r.bottom - dp(1), dp(8), dp(8), paint);
            }

            // Up-arrow centred in the key, ~20dp tall.
            float cx = r.centerX();
            float cy = r.centerY();
            float h = dp(20);
            float headHalf = dp(9);   // arrowhead half-width
            float shaftHalf = dp(4);  // shaft half-width
            float top = cy - h / 2f;
            float bottom = cy + h / 2f;
            float headBottom = top + h * 0.45f;
            Path arrow = new Path();
            arrow.moveTo(cx, top);
            arrow.lineTo(cx + headHalf, headBottom);
            arrow.lineTo(cx + shaftHalf, headBottom);
            arrow.lineTo(cx + shaftHalf, bottom);
            arrow.lineTo(cx - shaftHalf, bottom);
            arrow.lineTo(cx - shaftHalf, headBottom);
            arrow.lineTo(cx - headHalf, headBottom);
            arrow.close();
            paint.setColor(Color.WHITE);
            if (state == SHIFT_LOWER) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2));
                paint.setStrokeJoin(Paint.Join.ROUND);
            } else {
                paint.setStyle(Paint.Style.FILL);
            }
            canvas.drawPath(arrow, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
        }
        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    private void setSpaceUi(boolean active, String text) {
        ui.post(() -> {
            if (spaceButton == null) return;
            spaceButton.setBackground(keyBackground(active));
            spaceButton.setText(text);
        });
    }

    // ---- Space key: short press = space, long press = talk while held ----

    /**
     * Direct Vibrator-service buzz. performHapticFeedback did nothing on the
     * user's Honor Magic5 Pro (MagicOS), so v3 vibrates explicitly instead.
     * Vibration only, except v6 delete/space key tones (see below).
     */
    private void vibrate(long ms) {
        // v17: user toggle in the app settings; read live so it applies
        // without restarting the IME. Default on = pre-v17 behavior.
        if (!AppSettings.vibrationEnabled(this)) return;
        try {
            Vibrator vib;
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager vm = (VibratorManager) getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                vib = vm != null ? vm.getDefaultVibrator() : null;
            } else {
                vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (vib != null && vib.hasVibrator()) {
                vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
            }
        } catch (Exception ignored) {}
    }

    private final Runnable longPressRunnable = () -> {
        spaceHeld = true;
        // If the mic tap already started recording, holding space must not
        // hijack it; releasing space then leaves the mic recording running.
        if (!wantRecording && !recording && !loading) {
            spaceInitiated = true;
            wantRecording = true;
            vibrate(50);
            setMicUi(true);
            setSpaceUi(true, "松手结束");
            startTalking();
        }
    };

    private boolean onSpaceTouch(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                spaceHeld = false;
                ui.postDelayed(longPressRunnable, LONG_PRESS_MS);
                return true;
            case MotionEvent.ACTION_UP:
                ui.removeCallbacks(longPressRunnable);
                if (spaceHeld) {
                    spaceHeld = false;
                    if (spaceInitiated) {
                        spaceInitiated = false;
                        wantRecording = false;
                        vibrate(25);
                        stopRecording(true);
                        setMicUi(false);
                    }
                    setSpaceUi(false, "空格");
                } else {
                    // Short press: full-width space (one hanzi wide, like
                    // other Chinese IMEs).
                    vibrate(15);
                    commitRaw("\u3000");
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                ui.removeCallbacks(longPressRunnable);
                if (spaceHeld) {
                    spaceHeld = false;
                    if (spaceInitiated) {
                        spaceInitiated = false;
                        wantRecording = false;
                        vibrate(25);
                        stopRecording(true);
                        setMicUi(false);
                    }
                    setSpaceUi(false, "空格");
                }
                return true;
            default:
                return true;
        }
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
    private LinearLayout.LayoutParams weightLp(float w) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, w);
        lp.leftMargin = dp(3); lp.rightMargin = dp(3);
        return lp;
    }
    /** Vertical counterpart of weightLp (full width, weighted height). */
    private LinearLayout.LayoutParams vWeightLp(float w) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, w);
        lp.topMargin = dp(2); lp.bottomMargin = dp(2);
        return lp;
    }
    private Button keyButton(CharSequence text, String desc, int textSp, View.OnClickListener l) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(textSp);
        b.setTextColor(Color.WHITE);
        b.setContentDescription(desc);
        b.setBackground(keyBackground(false));
        b.setPadding(0, 0, 0, 0);
        b.setMinimumWidth(0);
        b.setMinWidth(0);
        b.setMinimumHeight(0);
        b.setMinHeight(0);
        if (l != null) {
            b.setOnClickListener(l);
            // v6: every key buzzes. Return false so click/pressed state
            // still work as before.
            b.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) vibrate(15);
                return false;
            });
        }
        return b;
    }

    /**
     * Character key (letters/symbols): press shows a magnified preview
     * bubble above the key and buzzes; sliding the finger to a
     * neighbouring character key moves the preview; lifting commits the
     * character currently previewed. Letter keys (v9) also carry a
     * corner hint: holding ~550ms swaps the preview for a
     * slide-to-select strip of related symbols, lifting commits the
     * highlighted symbol instead of the letter.
     */
    private Button charKey(final String s, int textSp) {
        return charKey(s, textSp, null);
    }

    private Button charKey(final String s, int textSp, final String[] candidates) {
        Button b = keyButton(s, s, textSp, null);
        if (candidates != null && candidates.length > 0) {
            // Face (letter + corner hint) is drawn by the background;
            // the button text itself stays empty.
            b.setText("");
            b.setContentDescription(s + "，长按选符号");
            StateListDrawable bg = new StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_pressed},
                    new HintKeyDrawable(s, candidates[0], true));
            bg.addState(new int[]{}, new HintKeyDrawable(s, candidates[0], false));
            b.setBackground(bg);
            charKeyCandidates.put(b, candidates);
        }
        charKeys.add(b);
        charKeyText.put(b, s);
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    vibrate(15);
                    b.setPressed(true);
                    previewKey = b;
                    candidateActive = false;
                    pressDownRawX = e.getRawX();
                    showPreview(b);
                    if (charKeyCandidates.containsKey(b)) {
                        ui.postDelayed(candidateRunnable, CANDIDATE_LONG_PRESS_MS);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (candidateActive && candidateList != null) {
                        int idx = Math.round((e.getRawX() - pressDownRawX) / dp(48));
                        idx = Math.max(0, Math.min(candidateList.length - 1, idx));
                        if (idx != candidateIndex) {
                            candidateIndex = idx;
                            vibrate(10);
                            refreshCandidateHighlight();
                        }
                        return true;
                    }
                    Button under = charKeyAt((int) e.getRawX(), (int) e.getRawY());
                    if (under != null && under != previewKey) {
                        ui.removeCallbacks(candidateRunnable);
                        if (previewKey != null) previewKey.setPressed(false);
                        previewKey = under;
                        under.setPressed(true);
                        pressDownRawX = e.getRawX();
                        vibrate(10);
                        showPreview(under);
                        if (charKeyCandidates.containsKey(under)) {
                            ui.postDelayed(candidateRunnable, CANDIDATE_LONG_PRESS_MS);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    ui.removeCallbacks(candidateRunnable);
                    b.setPressed(false);
                    if (previewKey != null) previewKey.setPressed(false);
                    dismissPreview();
                    if (candidateActive && candidateList != null) {
                        commitRaw(candidateList[candidateIndex]);
                        dismissCandidates();
                        previewKey = null;
                        return true;
                    }
                    if (previewKey != null) {
                        String text = charKeyText.get(previewKey);
                        commitRaw(text);
                        // v7 one-shot shift: a typed letter consumes it and
                        // the keyboard drops back to lowercase (arrow fill
                        // disappears). Digits/symbols do not consume it.
                        if (shiftState == SHIFT_ONCE && text != null
                                && text.length() == 1
                                && Character.isLetter(text.charAt(0))) {
                            shiftState = SHIFT_LOWER;
                            lastShiftTapMs = 0;
                            previewKey = null;
                            showMode(MODE_KEYS);
                            return true;
                        }
                    }
                    previewKey = null;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    ui.removeCallbacks(candidateRunnable);
                    b.setPressed(false);
                    if (previewKey != null) previewKey.setPressed(false);
                    dismissPreview();
                    dismissCandidates();
                    previewKey = null;
                    return true;
                default:
                    return true;
            }
        });
        return b;
    }

    /** Long-press threshold reached: swap preview for the symbol strip. */
    private final Runnable candidateRunnable = () -> {
        if (previewKey == null) return;
        String[] cands = charKeyCandidates.get(previewKey);
        if (cands == null || cands.length == 0) return;
        candidateList = cands;
        candidateIndex = 0;
        candidateActive = true;
        vibrate(15);
        dismissPreview();
        showCandidates(previewKey);
    };

    private void showCandidates(Button key) {
        try {
            dismissCandidatePopupOnly();
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            GradientDrawable stripBg = new GradientDrawable();
            stripBg.setCornerRadius(dp(12));
            stripBg.setColor(Color.rgb(52, 53, 57));
            stripBg.setStroke(dp(1), Color.rgb(90, 160, 255));
            strip.setBackground(stripBg);
            strip.setPadding(dp(4), dp(4), dp(4), dp(4));
            candidateCells.clear();
            for (String c : candidateList) {
                TextView cell = new TextView(this);
                cell.setText(c);
                cell.setTextSize(26);
                cell.setTextColor(Color.WHITE);
                cell.setGravity(Gravity.CENTER);
                strip.addView(cell, new LinearLayout.LayoutParams(dp(52), dp(56)));
                candidateCells.add(cell);
            }
            refreshCandidateHighlight();
            int w = candidateList.length * dp(52) + dp(8);
            int h = dp(64);
            candidatePopup = new PopupWindow(strip, w, h, false);
            candidatePopup.setTouchable(false);
            candidatePopup.setFocusable(false);
            candidatePopup.setWindowLayoutType(
                    WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG);
            int[] loc = new int[2];
            key.getLocationOnScreen(loc);
            int screenW = getResources().getDisplayMetrics().widthPixels;
            int x = loc[0] + key.getWidth() / 2 - dp(30);
            x = Math.max(dp(4), Math.min(screenW - w - dp(4), x));
            int y = loc[1] - h - dp(30);
            candidatePopup.showAtLocation(key, Gravity.NO_GRAVITY, x, y);
        } catch (Exception ignored) {}
    }

    private void refreshCandidateHighlight() {
        for (int i = 0; i < candidateCells.size(); i++) {
            TextView cell = candidateCells.get(i);
            if (i == candidateIndex) {
                GradientDrawable sel = new GradientDrawable();
                sel.setCornerRadius(dp(10));
                sel.setColor(Color.rgb(66, 150, 255));
                cell.setBackground(sel);
                cell.setTextColor(Color.WHITE);
            } else {
                cell.setBackground(null);
                cell.setTextColor(Color.WHITE);
            }
        }
    }

    private void dismissCandidatePopupOnly() {
        try {
            if (candidatePopup != null && candidatePopup.isShowing()) {
                candidatePopup.dismiss();
            }
        } catch (Exception ignored) {}
        candidatePopup = null;
    }

    private void dismissCandidates() {
        ui.removeCallbacks(candidateRunnable);
        dismissCandidatePopupOnly();
        candidateActive = false;
        candidateList = null;
        candidateCells.clear();
    }

    /**
     * Letter key face drawn directly: rounded key, main letter centred,
     * small corner-hint symbol top-left (the long-press strip's first
     * symbol), matching the approved mockup.
     */
    private class HintKeyDrawable extends Drawable {
        private final String letter;
        private final String hint;
        private final boolean pressed;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        HintKeyDrawable(String letter, String hint, boolean pressed) {
            this.letter = letter;
            this.hint = hint;
            this.pressed = pressed;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect r = getBounds();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(pressed ? Color.rgb(96, 97, 102) : Color.rgb(66, 66, 70));
            canvas.drawRoundRect(r.left, r.top, r.right, r.bottom,
                    dp(8), dp(8), paint);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setColor(Color.rgb(175, 175, 180));
            paint.setTextSize(dp(11));
            canvas.drawText(hint, r.left + dp(6), r.top + dp(15), paint);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(Color.WHITE);
            paint.setTextSize(dp(19));
            float cy = r.centerY() - (paint.ascent() + paint.descent()) / 2f + dp(3);
            canvas.drawText(letter, r.centerX(), cy, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {
            paint.setColorFilter(cf);
        }
        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    private Button charKeyAt(int rawX, int rawY) {
        int[] loc = new int[2];
        for (Button b : charKeys) {
            if (!b.isShown()) continue;
            b.getLocationOnScreen(loc);
            Rect r = new Rect(loc[0], loc[1], loc[0] + b.getWidth(), loc[1] + b.getHeight());
            if (r.contains(rawX, rawY)) return b;
        }
        return null;
    }

    private void showPreview(Button key) {
        try {
            if (previewPopup == null) {
                previewText = new TextView(this);
                previewText.setTextSize(48);
                previewText.setTextColor(Color.WHITE);
                previewText.setGravity(Gravity.CENTER);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(12));
                bg.setColor(Color.rgb(66, 66, 70));
                bg.setStroke(dp(1), Color.rgb(140, 140, 145));
                previewText.setBackground(bg);
                previewPopup = new PopupWindow(previewText, dp(84), dp(104), false);
                previewPopup.setTouchable(false);
                previewPopup.setFocusable(false);
                previewPopup.setWindowLayoutType(
                        WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG);
            }
            previewText.setText(charKeyText.get(key));
            int[] loc = new int[2];
            key.getLocationOnScreen(loc);
            int x = loc[0] + key.getWidth() / 2 - dp(42);
            // v8: bubble floats higher above the key so the fingertip
            // does not cover the previewed character.
            int y = loc[1] - dp(104) - dp(30);
            if (previewPopup.isShowing()) previewPopup.update(x, y, dp(84), dp(104));
            else previewPopup.showAtLocation(key, Gravity.NO_GRAVITY, x, y);
        } catch (Exception ignored) {}
    }

    private void dismissPreview() {
        try {
            if (previewPopup != null && previewPopup.isShowing()) previewPopup.dismiss();
        } catch (Exception ignored) {}
    }

    /**
     * Key sounds, full keyboard only (voice view keys buzz silently):
     * delete/space/return each sound like themselves.
     *
     * v10 fix: v8/v9 used AudioManager.playSoundEffect(effect), which
     * the system silently drops when the phone's touch/keypress sound
     * setting is off (and it has no explicit volume) -- that is why the
     * sounds vanished on the user's phone even though the calls were
     * still in the code (the custom-drawn letter faces never bypassed
     * them; delete/space/enter are plain buttons). Now the system's own
     * keypress sound files are played directly via SoundPool, which is
     * not gated by that setting; playSoundEffect with explicit volume
     * remains as fallback if the files are missing.
     */
    private void initKeySounds() {
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            keySoundPool = new SoundPool.Builder()
                    .setMaxStreams(4)
                    .setAudioAttributes(attrs)
                    .build();
            keySoundPool.setOnLoadCompleteListener(
                    (pool, sampleId, status) -> { if (status == 0) keySoundsLoaded = true; });
            sndDelete = loadKeySound("KeypressDelete.ogg");
            sndSpace = loadKeySound("KeypressSpacebar.ogg");
            sndReturn = loadKeySound("KeypressReturn.ogg");
        } catch (Exception ignored) {}
    }

    private int loadKeySound(String name) {
        try {
            File f = new File("/system/media/audio/ui/" + name);
            if (keySoundPool != null && f.exists()) return keySoundPool.load(f.getPath(), 1);
        } catch (Exception ignored) {}
        return 0;
    }

    private void playKeySound(int soundId, int effect) {
        // v17: user toggle in the app settings; read live so it applies
        // without restarting the IME. Default on = pre-v17 behavior.
        if (!AppSettings.keySoundEnabled(this)) return;
        try {
            if (keySoundPool != null && soundId != 0 && keySoundsLoaded) {
                if (keySoundPool.play(soundId, 1f, 1f, 1, 0, 1f) != 0) return;
            }
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.playSoundEffect(effect, 1.0f);
        } catch (Exception ignored) {}
    }
    private void playDeleteSound() {
        playKeySound(sndDelete, AudioManager.FX_KEYPRESS_DELETE);
    }
    private void playSpaceSound() {
        playKeySound(sndSpace, AudioManager.FX_KEYPRESS_SPACEBAR);
    }
    private void playEnterSound() {
        playKeySound(sndReturn, AudioManager.FX_KEYPRESS_RETURN);
    }

    /** Load the model in the background so talking starts instantly. */
    private void preloadModel() {
        if (models.containsKey(packKey())) return;
        new Thread(() -> {
            try { ensureModel(); } catch (Exception ignored) {}
        }, "tinyasr-preload").start();
    }

    private void startTalking() {
        if (recording || loading) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            wantRecording = false;
            spaceInitiated = false;
            setMicUi(false);
            setSpaceUi(false, "空格");
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        }
        loading = true;
        if (!models.containsKey(packKey())) setSpaceUi(true, "加载模型…");
        new Thread(() -> {
            try {
                long model = ensureModel();
                // User may have stopped (released space / tapped mic off)
                // while the model loaded.
                if (!wantRecording) return;
                session = Native.newSession(model, lang());
                if (session == 0) throw new IllegalStateException(Native.lastError());
                committed.setLength(0);
                partial = "";
                ui.post(() -> {
                    if (wantRecording) startRecording();
                    else cleanupSession();
                });
            } catch (Exception ex) {
                wantRecording = false;
                spaceInitiated = false;
                setMicUi(false);
                setSpaceUi(false, "空格");
            } finally {
                loading = false;
            }
        }, "tinyasr-load").start();
    }

    private synchronized long ensureModel() throws Exception {
        String key = packKey();
        Long m = models.get(key);
        if (m != null && m != 0) return m;
        String asr = ModelManager.currentModelFile(this).getAbsolutePath();
        String vad = ModelManager.vadFile(this).getAbsolutePath();
        long handle = Native.loadModel(asr, vad);
        if (handle == 0) throw new IllegalStateException(Native.lastError());
        models.put(key, handle);
        return handle;
    }

    private void startRecording() {
        int rate = 16000;
        int minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf, rate));
        if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
            cleanupSession();
            wantRecording = false;
            spaceInitiated = false;
            setMicUi(false);
            setSpaceUi(false, "空格");
            return;
        }
        recording = true;
        setMicUi(true);
        if (spaceInitiated) setSpaceUi(true, "松手结束");
        recorder.startRecording();
        recordThread = new Thread(this::recordLoop, "tinyasr-record");
        recordThread.start();
    }

    private void recordLoop() {
        short[] buf = new short[1600]; // 100 ms
        float[] pcm = new float[1600];
        while (recording) {
            int n = recorder.read(buf, 0, buf.length);
            if (n <= 0) continue;
            for (int i = 0; i < n; i++) pcm[i] = buf[i] / 32768f;
            try {
                String json = Native.push(session, pcm, n);
                handleEvents(json, false);
            } catch (Exception ignored) {}
        }
    }

    private void stopRecording(boolean finish) {
        if (!recording) return;
        recording = false;
        try { if (recorder != null) recorder.stop(); } catch (Exception ignored) {}
        Thread t = recordThread;
        if (t != null) { try { t.join(2000); } catch (InterruptedException ignored) {} }
        if (recorder != null) { recorder.release(); recorder = null; }
        if (finish && session != 0) {
            try { handleEvents(Native.finish(session), true); } catch (Exception ignored) {}
        }
        cleanupSession();
        setMicUi(false);
        setSpaceUi(false, "空格");
    }

    private void cleanupSession() {
        if (session != 0) { Native.freeSession(session); session = 0; }
    }

    /** Parse tinyasr JSON events; update composing text live, commit final text at finish. */
    private void handleEvents(String json, boolean isFinish) {
        try {
            JSONArray events = new JSONArray(json);
            for (int i = 0; i < events.length(); i++) {
                JSONObject ev = events.getJSONObject(i);
                String type = ev.optString("type");
                if ("commit".equals(type)) {
                    appendWords(committed, ev.optJSONArray("words"));
                    partial = "";
                } else if ("replace".equals(type)) {
                    committed.setLength(0);
                    appendWords(committed, ev.optJSONArray("words"));
                    partial = "";
                } else if ("partial".equals(type)) {
                    StringBuilder sb = new StringBuilder();
                    appendWords(sb, ev.optJSONArray("open"));
                    appendWords(sb, ev.optJSONArray("tail"));
                    partial = sb.toString();
                }
            }
        } catch (Exception ignored) {}
        final String text = committed.toString() + partial;
        ui.post(() -> {
            InputConnection ic = getCurrentInputConnection();
            if (ic == null) return;
            if (isFinish) {
                if (text.length() > 0) ic.commitText(text, 1);
                else ic.finishComposingText();
            } else {
                ic.setComposingText(text, 1);
            }
        });
    }

    private void appendWords(StringBuilder sb, JSONArray words) {
        if (words == null) return;
        for (int i = 0; i < words.length(); i++) {
            String w = words.optJSONObject(i) == null ? "" : words.optJSONObject(i).optString("text");
            if (w.isEmpty()) continue;
            sb.append(w);
        }
    }

    private void commitRaw(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(s, 1);
    }
    private void sendKey(int code) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
            ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        }
    }

    @Override public void onWindowHidden() {
        resetForNextShow();
        super.onWindowHidden();
    }
    @Override public void onFinishInputView(boolean finishingInput) {
        resetForNextShow();
        super.onFinishInputView(finishingInput);
    }
    /** Next popup starts minimal again, not recording. */
    private void resetForNextShow() {
        dismissPreview();
        dismissCandidates();
        previewKey = null;
        ui.removeCallbacks(longPressRunnable);
        ui.removeCallbacks(micLongPressRunnable);
        ui.removeCallbacks(keyboardLongPressRunnable);
        spaceHeld = false;
        spaceInitiated = false;
        wantRecording = false;
        viewMode = MODE_MINIMAL;
        shiftState = SHIFT_LOWER;
        lastShiftTapMs = 0;
        stopRecording(true);
        setMicUi(false);
        setSpaceUi(false, "空格");
    }
    @Override public void onDestroy() {
        try {
            if (clipboardManager != null) {
                clipboardManager.removePrimaryClipChangedListener(clipListener);
            }
        } catch (Exception ignored) {}
        try {
            if (keySoundPool != null) { keySoundPool.release(); keySoundPool = null; }
        } catch (Exception ignored) {}
        dismissPreview();
        dismissCandidates();
        stopRecording(false);
        for (long m : models.values()) if (m != 0) Native.freeModel(m);
        models.clear();
        super.onDestroy();
    }
}
