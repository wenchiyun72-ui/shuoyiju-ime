package com.vengi.tinyasrime;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.Toast;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

/** v16: voice model selection. Chinese is built in; other language packs
 *  download on demand from the official TinyASR repo on Hugging Face,
 *  import automatically, and can be switched to or deleted. The app only
 *  uses the network when the user taps download here. */
public class ModelSettingsActivity extends Activity {
    private LinearLayout list;
    private final Map<String, TextView> statusViews = new HashMap<>();
    private final Map<String, Button> actionButtons = new HashMap<>();
    private volatile String downloadingPack = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (20 * d);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("语音模型");
        title.setTextSize(24);
        root.addView(title);

        TextView note = new TextView(this);
        note.setTextSize(15);
        note.setText("中文模型已内置，其他语言点「下载」后自动导入，再点「切换」使用，"
                + "下次开始说话时生效。\n"
                + "点下载时才联网（从 TinyASR 官方模型库 Hugging Face 下载，"
                + "每个约 30–38 MB），识别本身完全离线；"
                + "App 联网仅用于下载模型与检查更新。\n"
                + "同一语言包的几种语言（如英语/西班牙语）下载一次即可共用。\n");
        root.addView(note);

        TextView tip = new TextView(this);
        tip.setTextSize(15);
        tip.setText("提示：如果 App 内下载速度慢，可以点下面链接到官方模型页自行下载"
                + "模型文件（.tzf.gz），下载好后点「手动导入」从手机文件里选它导入，"
                + "导入后自动识别语言，即可切换使用。\n");
        root.addView(tip);

        Button openPage = new Button(this);
        openPage.setText("打开官方模型下载页（Hugging Face）");
        openPage.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://huggingface.co/TelegramMessenger/TinyASR/tree/main/models")));
            } catch (Exception ex) {
                Toast.makeText(this, "打不开链接：" + ex.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
        root.addView(openPage);

        Button manual = new Button(this);
        manual.setText("手动导入模型文件（.tzf.gz / .tzf）");
        manual.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            try { startActivityForResult(i, 42); }
            catch (Exception ex) {
                Toast.makeText(this, "打不开文件选择器：" + ex.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
        root.addView(manual);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        buildRows();

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override
    protected void onResume() { super.onResume(); refresh(); }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 42 || resultCode != RESULT_OK || data == null
                || data.getData() == null) return;
        Uri uri = data.getData();
        String fileName = null;
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) fileName = c.getString(idx);
            }
        } catch (Exception ignored) {}
        java.util.List<ModelManager.Entry> matches =
                ModelManager.entriesForFileName(fileName);
        if (matches == null) {
            Toast.makeText(this, "认不出这个文件：" + fileName
                    + "。请选官方模型文件，如 ko.tzf.gz、en-es-it-pt.tzf.gz",
                    Toast.LENGTH_LONG).show();
            return;
        }
        ModelManager.Entry entry = matches.get(0);
        boolean gzipped = fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".gz");
        Toast.makeText(this, "正在导入 " + fileName + " …", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("读不到所选文件");
                ModelManager.importManual(this, entry, in, gzipped);
                StringBuilder langs = new StringBuilder();
                for (ModelManager.Entry e : matches) {
                    if (langs.length() > 0) langs.append("、");
                    langs.append(e.name);
                }
                runOnUiThread(() -> {
                    refresh();
                    Toast.makeText(this, "导入成功：" + langs
                            + "，点对应语言的「切换」即可使用", Toast.LENGTH_LONG).show();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> Toast.makeText(this,
                        "导入失败：" + ex.getMessage(), Toast.LENGTH_LONG).show());
            }
        }, "tinyasr-model-import").start();
    }

    private void buildRows() {
        list.removeAllViews();
        statusViews.clear();
        actionButtons.clear();
        float d = getResources().getDisplayMetrics().density;
        for (ModelManager.Entry e : ModelManager.CATALOG) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, (int) (8 * d), 0, (int) (8 * d));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView name = new TextView(this);
            name.setText(e.name);
            name.setTextSize(17);
            texts.addView(name);
            TextView status = new TextView(this);
            status.setTextSize(13);
            texts.addView(status);
            statusViews.put(e.id, status);
            row.addView(texts);

            Button action = new Button(this);
            action.setOnClickListener(v -> onAction(e));
            actionButtons.put(e.id, action);
            row.addView(action);

            Button del = new Button(this);
            del.setText("删除");
            del.setOnClickListener(v -> {
                ModelManager.deletePack(this, e);
                refresh();
            });
            del.setTag("del:" + e.id);
            row.addView(del);

            list.addView(row);
        }
        refresh();
    }

    private void refresh() {
        ModelManager.Entry cur = ModelManager.currentEntry(this);
        for (ModelManager.Entry e : ModelManager.CATALOG) {
            TextView status = statusViews.get(e.id);
            Button action = actionButtons.get(e.id);
            if (status == null || action == null) continue;
            boolean downloaded = ModelManager.isDownloaded(this, e);
            boolean isCurrent = cur.id.equals(e.id);
            boolean busy = e.pack.equals(downloadingPack);
            if (busy) {
                // progress text is set by the download thread
                action.setEnabled(false);
                action.setText("下载中…");
            } else if (isCurrent) {
                status.setText("● 当前使用" + (e.builtin ? "（内置）" : ""));
                action.setEnabled(false);
                action.setText("使用中");
            } else if (downloaded) {
                status.setText(e.builtin ? "内置" : "已下载");
                action.setEnabled(true);
                action.setText("切换");
            } else {
                status.setText("未下载 · " + e.size);
                action.setEnabled(downloadingPack == null);
                action.setText("下载");
            }
            ViewGroup row = (ViewGroup) action.getParent();
            for (int i = 0; i < row.getChildCount(); i++) {
                android.view.View child = row.getChildAt(i);
                if (("del:" + e.id).equals(child.getTag())) {
                    child.setVisibility(!e.builtin && downloaded && !busy
                            ? android.view.View.VISIBLE : android.view.View.GONE);
                }
            }
        }
    }

    private void onAction(ModelManager.Entry e) {
        if (ModelManager.isDownloaded(this, e)) {
            ModelManager.setCurrent(this, e);
            refresh();
        } else {
            download(e);
        }
    }

    private void setStatus(String pack, String text) {
        runOnUiThread(() -> {
            for (ModelManager.Entry e : ModelManager.CATALOG) {
                if (e.pack.equals(pack)) {
                    TextView s = statusViews.get(e.id);
                    if (s != null) s.setText(text);
                }
            }
        });
    }

    private void download(ModelManager.Entry e) {
        if (downloadingPack != null) return;
        downloadingPack = e.pack;
        refresh();
        setStatus(e.pack, "正在连接下载…");
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(e.url()).openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(60000);
                conn.setInstanceFollowRedirects(true);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IOException("服务器返回 " + code);
                }
                long total = conn.getContentLengthLong();
                InputStream raw = conn.getInputStream();
                InputStream counting = new FilterInputStream(raw) {
                    long read = 0;
                    long lastShown = -1;
                    @Override public int read(byte[] b, int off, int len) throws IOException {
                        int r = super.read(b, off, len);
                        if (r > 0) {
                            read += r;
                            long pct = total > 0 ? read * 100 / total : -1;
                            if (pct != lastShown) {
                                lastShown = pct;
                                setStatus(e.pack, pct >= 0
                                        ? "下载中… " + pct + "%（" + (read >> 20) + " MB）"
                                        : "下载中… " + (read >> 20) + " MB");
                            }
                        }
                        return r;
                    }
                };
                ModelManager.importPack(this, e, counting);
                downloadingPack = null;
                runOnUiThread(() -> {
                    refresh();
                    setStatus(e.pack, "已下载，点「切换」使用");
                });
            } catch (Exception ex) {
                downloadingPack = null;
                String msg = ex.getMessage();
                runOnUiThread(() -> {
                    refresh();
                    setStatus(e.pack, "下载失败" + (msg != null ? "：" + msg : "")
                            + "，请检查网络后点「下载」重试");
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "tinyasr-model-download").start();
    }
}
