package com.vengi.tinyasrime;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

/** Bundled zh model extraction + downloadable language packs (v16).
 *  Packs come from the official TinyASR model repo on Hugging Face:
 *  https://huggingface.co/TelegramMessenger/TinyASR (models/*.tzf.gz).
 *  File names and sizes verified against that repo's models/ listing
 *  on 2026-12-31. Downloading only happens when the user taps download. */
public final class ModelManager {
    private ModelManager() {}

    public static final String BASE_URL =
        "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/";

    public static final class Entry {
        public final String id;      // session language code
        public final String name;    // display name
        public final String pack;    // .tzf.gz file name in the repo
        public final String size;    // approx download size
        public final boolean builtin;
        Entry(String id, String name, String pack, String size, boolean builtin) {
            this.id = id; this.name = name; this.pack = pack;
            this.size = size; this.builtin = builtin;
        }
        public String url() { return BASE_URL + pack; }
        public String localName() { return pack.replace(".tzf.gz", ".tzf"); }
    }

    public static final Entry[] CATALOG = {
        new Entry("zh", "中文（简体/繁体）", "zh.tzf.gz", "35.5 MB", true),
        new Entry("yue", "粤语", "yue.tzf.gz", "37.9 MB", false),
        new Entry("en", "English 英语", "en-es-it-pt.tzf.gz", "30.7 MB", false),
        new Entry("es", "Español 西班牙语", "en-es-it-pt.tzf.gz", "30.7 MB", false),
        new Entry("it", "Italiano 意大利语", "en-es-it-pt.tzf.gz", "30.7 MB", false),
        new Entry("pt", "Português 葡萄牙语", "en-es-it-pt.tzf.gz", "30.7 MB", false),
        new Entry("ja", "日本語 日语", "ja.tzf.gz", "37.0 MB", false),
        new Entry("ko", "한국어 韩语", "ko.tzf.gz", "36.0 MB", false),
        new Entry("fr", "Français 法语", "fr-de.tzf.gz", "30.8 MB", false),
        new Entry("de", "Deutsch 德语", "fr-de.tzf.gz", "30.8 MB", false),
        new Entry("ru", "Русский 俄语", "en-ru-uk.tzf.gz", "31.9 MB", false),
        new Entry("uk", "Українська 乌克兰语", "en-ru-uk.tzf.gz", "31.9 MB", false),
        new Entry("ar", "العربية 阿拉伯语", "ar.tzf.gz", "29.8 MB", false),
        new Entry("hi", "हिन्दी 印地语", "hi-mr-ur.tzf.gz", "30.4 MB", false),
        new Entry("th", "ไทย 泰语", "th-lo.tzf.gz", "35.1 MB", false),
        new Entry("vi", "Tiếng Việt 越南语", "vi.tzf.gz", "35.1 MB", false),
        new Entry("id", "Bahasa Indonesia 印尼语", "id-ms.tzf.gz", "29.9 MB", false),
        new Entry("ms", "Bahasa Melayu 马来语", "id-ms.tzf.gz", "29.9 MB", false),
        new Entry("tr", "Türkçe 土耳其语", "tr-az.tzf.gz", "29.9 MB", false),
        new Entry("fa", "فارسی 波斯语", "fa.tzf.gz", "34.2 MB", false),
        new Entry("pl", "Polski 波兰语", "pl-cs-sk.tzf.gz", "30.3 MB", false),
        new Entry("nl", "Nederlands 荷兰语", "nl-sv-no-da-is-af.tzf.gz", "36.5 MB", false),
        new Entry("sv", "Svenska 瑞典语", "nl-sv-no-da-is-af.tzf.gz", "36.5 MB", false),
    };

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("voice_model", Context.MODE_PRIVATE);
    }

    public static Entry currentEntry(Context ctx) {
        String id = prefs(ctx).getString("current", "zh");
        for (Entry e : CATALOG) if (e.id.equals(id)) {
            if (e.builtin || isDownloaded(ctx, e)) return e;
            break; // selected pack was deleted: fall back to zh
        }
        return CATALOG[0];
    }

    public static void setCurrent(Context ctx, Entry e) {
        prefs(ctx).edit().putString("current", e.id).apply();
    }

    private static File modelsDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "models");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File packFile(Context ctx, Entry e) {
        return new File(modelsDir(ctx), e.localName());
    }

    public static boolean isDownloaded(Context ctx, Entry e) {
        if (e.builtin) return true;
        File out = packFile(ctx, e);
        return out.exists() && out.length() > 0
            && new File(modelsDir(ctx), e.localName() + ".done").exists();
    }

    /** Delete a downloaded pack (shared packs delete for all its languages). */
    public static void deletePack(Context ctx, Entry e) {
        if (e.builtin) return;
        packFile(ctx, e).delete();
        new File(modelsDir(ctx), e.localName() + ".done").delete();
        // If current selection used this pack, fall back to zh.
        String cur = prefs(ctx).getString("current", "zh");
        for (Entry c : CATALOG) if (c.id.equals(cur) && c.pack.equals(e.pack)) {
            prefs(ctx).edit().putString("current", "zh").apply();
        }
    }

    /** Model file for the currently selected language. */
    public static File currentModelFile(Context ctx) throws Exception {
        Entry e = currentEntry(ctx);
        if (e.builtin) return extract(ctx, "models/zh.tzf.gz", "zh.tzf");
        return packFile(ctx, e);
    }

    // Kept for existing call sites; returns the current model's file.
    public static File modelFile(Context ctx, String lang) throws Exception {
        return currentModelFile(ctx);
    }

    public static File vadFile(Context ctx) throws Exception {
        return extract(ctx, "models/silero_vad.onnx.gz", "silero_vad.onnx");
    }

    /** Import a downloaded .tzf.gz stream: decompress into private storage. */
    public static void importPack(Context ctx, Entry e, InputStream gz) throws Exception {
        File dir = modelsDir(ctx);
        File tmp = new File(dir, e.localName() + ".tmp");
        try (InputStream in = new GZIPInputStream(gz);
             FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) fos.write(buf, 0, r);
        }
        File out = packFile(ctx, e);
        if (out.exists()) out.delete();
        if (!tmp.renameTo(out)) throw new IllegalStateException("rename failed: " + e.localName());
        try (FileOutputStream fos = new FileOutputStream(
                new File(dir, e.localName() + ".done"))) { fos.write(1); }
    }

    /** Find catalog entries whose pack matches a picked file name
     *  (accepts .tzf.gz or decompressed .tzf). Null if unknown. */
    public static java.util.List<Entry> entriesForFileName(String fileName) {
        if (fileName == null) return null;
        String base = fileName.toLowerCase(java.util.Locale.ROOT);
        if (base.endsWith(".tzf.gz")) base = base.substring(0, base.length() - 7);
        else if (base.endsWith(".tzf")) base = base.substring(0, base.length() - 4);
        else return null;
        java.util.List<Entry> out = new java.util.ArrayList<>();
        for (Entry e : CATALOG) {
            if (e.pack.equals(base + ".tzf.gz")) out.add(e);
        }
        return out.isEmpty() ? null : out;
    }

    /** Import a manually picked model file (.tzf.gz or raw .tzf). */
    public static void importManual(Context ctx, Entry e, InputStream in, boolean gzipped)
            throws Exception {
        if (gzipped) { importPack(ctx, e, in); return; }
        File dir = modelsDir(ctx);
        File tmp = new File(dir, e.localName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) fos.write(buf, 0, r);
        }
        if (tmp.length() < (1 << 20)) {
            tmp.delete();
            throw new IllegalStateException("文件太小，不像模型文件");
        }
        File out = packFile(ctx, e);
        if (out.exists()) out.delete();
        if (!tmp.renameTo(out)) throw new IllegalStateException("rename failed: " + e.localName());
        try (FileOutputStream fos = new FileOutputStream(
                new File(dir, e.localName() + ".done"))) { fos.write(1); }
    }

    private static File extract(Context ctx, String asset, String outName) throws Exception {
        File dir = modelsDir(ctx);
        File out = new File(dir, outName);
        File done = new File(dir, outName + ".done");
        if (out.exists() && done.exists() && out.length() > 0) return out;
        File tmp = new File(dir, outName + ".tmp");
        try (InputStream in = new GZIPInputStream(ctx.getAssets().open(asset));
             FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) fos.write(buf, 0, r);
        }
        if (!tmp.renameTo(out)) throw new IllegalStateException("rename failed: " + outName);
        try (FileOutputStream fos = new FileOutputStream(done)) { fos.write(1); }
        return out;
    }
}
