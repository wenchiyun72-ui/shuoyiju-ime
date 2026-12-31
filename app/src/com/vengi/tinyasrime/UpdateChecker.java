package com.vengi.tinyasrime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Update check (v19): asks the public GitHub repo for its latest
 * release and compares the tag (e.g. "v20") with the installed
 * versionCode. No token needed for a public repo.
 *
 * Manual check (button on main / about page) always reports back:
 * new version (with release notes and a download button), already
 * latest, or a network error with retry. Automatic check runs at
 * most once a day when the app is opened and only speaks up when a
 * newer release exists; silence otherwise.
 *
 * Note the latest GitHub release may be older than the installed
 * build (e.g. v17 published while v19 is installed) or may have no
 * APK asset attached; both are handled: older/equal tag means
 * "already latest", and without an APK asset the download button
 * opens the release page instead.
 */
public class UpdateChecker {
    private static final String LATEST_RELEASE_API =
            "https://api.github.com/repos/wenchiyun72-ui/shuoyiju-ime/releases/latest";
    private static final String PREFS = "update_check";
    private static final String KEY_LAST_AUTO_CHECK = "last_auto_check_ms";
    private static final long AUTO_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000;
    private static final int NOTES_MAX_CHARS = 600;

    private static boolean checking = false;

    private static class Result {
        boolean ok;
        boolean hasUpdate;
        int remoteVersion;
        int currentVersion;
        String tag = "";
        String notes = "";
        String downloadUrl = ""; // APK asset direct link, may be empty
        String pageUrl = "";     // release page
        String error = "";
    }

    /** Button entry point: always shows a result dialog. */
    public static void checkManually(Activity activity) {
        synchronized (UpdateChecker.class) {
            if (checking) return;
            checking = true;
        }
        final boolean[] cancelled = {false};
        AlertDialog progress = new AlertDialog.Builder(activity)
                .setTitle("检查更新")
                .setMessage("正在连接 GitHub 检查最新版本…")
                .setNegativeButton("取消", (d, w) -> cancelled[0] = true)
                .setOnCancelListener(d -> cancelled[0] = true)
                .show();
        new Thread(() -> {
            Result r = fetch(activity);
            activity.runOnUiThread(() -> {
                synchronized (UpdateChecker.class) { checking = false; }
                progress.dismiss();
                if (cancelled[0] || activity.isFinishing()
                        || activity.isDestroyed()) return;
                if (!r.ok) {
                    showError(activity, r);
                } else if (r.hasUpdate) {
                    showUpdate(activity, r);
                } else {
                    showLatest(activity, r);
                }
            });
        }).start();
    }

    /**
     * App-open entry point: at most once a day, and only prompts
     * when a newer release exists. No-news and failures stay silent.
     */
    public static void checkAutomatically(Activity activity) {
        SharedPreferences prefs =
                activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long last = prefs.getLong(KEY_LAST_AUTO_CHECK, 0);
        if (now - last < AUTO_CHECK_INTERVAL_MS) return;
        synchronized (UpdateChecker.class) {
            if (checking) return;
            checking = true;
        }
        // Record the attempt up front so a failure does not retry
        // on every app open for the rest of the day.
        prefs.edit().putLong(KEY_LAST_AUTO_CHECK, now).apply();
        new Thread(() -> {
            Result r = fetch(activity);
            activity.runOnUiThread(() -> {
                synchronized (UpdateChecker.class) { checking = false; }
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (r.ok && r.hasUpdate) showUpdate(activity, r);
            });
        }).start();
    }

    private static Result fetch(Context ctx) {
        Result r = new Result();
        r.currentVersion = currentVersionCode(ctx);
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(LATEST_RELEASE_API).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent",
                    "shuoyiju-ime/" + r.currentVersion + " (Android)");
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                r.error = "GitHub 返回 HTTP " + code;
                return r;
            }
            StringBuilder sb = new StringBuilder();
            try (InputStream in = conn.getInputStream();
                 BufferedReader br = new BufferedReader(
                         new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            JSONObject json = new JSONObject(sb.toString());
            r.tag = json.optString("tag_name", "");
            r.notes = json.optString("body", "");
            r.pageUrl = json.optString("html_url", "");
            JSONArray assets = json.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset == null) continue;
                    String name = asset.optString("name", "");
                    if (name.toLowerCase().endsWith(".apk")) {
                        r.downloadUrl =
                                asset.optString("browser_download_url", "");
                        break;
                    }
                }
            }
            r.remoteVersion = parseTagVersion(r.tag);
            if (r.remoteVersion <= 0) {
                r.error = "无法识别最新版本号：" + r.tag;
                return r;
            }
            r.hasUpdate = r.remoteVersion > r.currentVersion;
            r.ok = true;
            return r;
        } catch (Exception e) {
            r.error = e.getClass().getSimpleName()
                    + (e.getMessage() != null ? "：" + e.getMessage() : "");
            return r;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** "v19" / "V19.0" / "19" -> 19; anything else -> -1. */
    private static int parseTagVersion(String tag) {
        if (tag == null) return -1;
        String s = tag.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int end = 0;
        while (end < s.length() && Character.isDigit(s.charAt(end))) end++;
        if (end == 0) return -1;
        try {
            return Integer.parseInt(s.substring(0, end));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static int currentVersionCode(Context ctx) {
        try {
            return ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String currentVersionName(Context ctx) {
        try {
            String name = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
            if (name != null) return name;
        } catch (Exception ignored) {}
        return String.valueOf(currentVersionCode(ctx));
    }

    private static void showUpdate(Activity activity, Result r) {
        String notes = r.notes == null ? "" : r.notes.trim();
        if (notes.length() > NOTES_MAX_CHARS) {
            notes = notes.substring(0, NOTES_MAX_CHARS) + "…";
        }
        String message = "当前版本：" + currentVersionName(activity)
                + "\n最新版本：" + r.tag
                + (notes.isEmpty() ? "" : "\n\n更新说明：\n" + notes);
        String url = !r.downloadUrl.isEmpty() ? r.downloadUrl : r.pageUrl;
        new AlertDialog.Builder(activity)
                .setTitle("发现新版本 " + r.tag)
                .setMessage(message)
                .setPositiveButton("去下载", (d, w) -> openUrl(activity, url))
                .setNegativeButton("稍后再说", null)
                .show();
    }

    private static void showLatest(Activity activity, Result r) {
        new AlertDialog.Builder(activity)
                .setTitle("已是最新版本")
                .setMessage("当前版本 " + currentVersionName(activity)
                        + " 已是最新（GitHub 最新发布 " + r.tag + "）。")
                .setPositiveButton("好", null)
                .show();
    }

    private static void showError(Activity activity, Result r) {
        new AlertDialog.Builder(activity)
                .setTitle("检查更新失败")
                .setMessage("暂时连不上 GitHub，查不到更新。"
                        + "请检查网络后重试。\n（" + r.error + "）")
                .setPositiveButton("重试", (d, w) -> checkManually(activity))
                .setNegativeButton("关闭", null)
                .show();
    }

    private static void openUrl(Activity activity, String url) {
        if (url == null || url.isEmpty()) {
            Toast.makeText(activity, "没有可打开的下载链接",
                    Toast.LENGTH_LONG).show();
            return;
        }
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(activity, "打不开链接：" + url,
                    Toast.LENGTH_LONG).show();
        }
    }
}
