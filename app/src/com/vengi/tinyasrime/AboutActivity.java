package com.vengi.tinyasrime;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * About / feedback page (v17, updated v19): what the app is, version,
 * open-source repo, credits and licenses, privacy note, update
 * check, and feedback email.
 */
public class AboutActivity extends Activity {
    private static final String FEEDBACK_EMAIL = "wenchiyun72@gmail.com";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        String version = "19.0";
        try {
            version = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {}

        addText(root, "说一句", 24);
        addText(root, "离线语音输入法 · 版本 " + version + "\n\n"
                + "点一下麦克风说话，文字直接上屏；识别在手机本地完成，"
                + "语音不上传、没有账号、没有广告。联网仅用于下载"
                + "语音模型与检查更新，识别始终完全离线。\n\n"
                + "开源情况：已在 GitHub 开源，仓库地址：\n"
                + "https://github.com/wenchiyun72-ui/shuoyiju-ime\n"
                + "欢迎查看源码、提 issue。新版本也在仓库的 Releases 发布，"
                + "可点下面「检查更新」。\n\n"
                + "引用来源与许可：\n"
                + "· 语音识别 TinyASR（Telegram 工程师开源，Apache 2.0）\n"
                + "· 语音模型 TelegramMessenger/TinyASR（Hugging Face，Apache 2.0）\n"
                + "· 静音检测 Silero VAD（MIT）\n\n"
                + "隐私说明：录音只在本地用于识别，不保存、不上传；"
                + "剪贴板历史与常用收藏只存在本机；"
                + "联网仅用于下载模型与检查更新。", 16);

        addLinkButton(root, "「说一句」源码（GitHub 开源）",
                "https://github.com/wenchiyun72-ui/shuoyiju-ime");
        addLinkButton(root, "TinyASR 源码（GitHub）",
                "https://github.com/dkaraush/tinyasr");
        addLinkButton(root, "语音模型下载页（Hugging Face）",
                "https://huggingface.co/TelegramMessenger/TinyASR");
        addLinkButton(root, "Silero VAD（GitHub）",
                "https://github.com/snakers4/silero-vad");

        Button checkUpdate = new Button(this);
        checkUpdate.setText("检查更新");
        checkUpdate.setOnClickListener(v -> UpdateChecker.checkManually(this));
        root.addView(checkUpdate);

        addText(root, "\n意见反馈", 20);
        addText(root, "有问题或建议，欢迎发邮件到作者邮箱：\n" + FEEDBACK_EMAIL, 16);

        Button mail = new Button(this);
        mail.setText("发邮件反馈");
        mail.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_SENDTO,
                    Uri.parse("mailto:" + FEEDBACK_EMAIL));
            intent.putExtra(Intent.EXTRA_SUBJECT, "说一句 意见反馈");
            try {
                startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(this, "没有找到邮件应用，可点下面复制邮箱",
                        Toast.LENGTH_LONG).show();
            }
        });
        root.addView(mail);

        Button copy = new Button(this);
        copy.setText("复制邮箱");
        copy.setOnClickListener(v -> {
            ClipboardManager cm =
                    (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("email", FEEDBACK_EMAIL));
                Toast.makeText(this, "邮箱已复制", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(copy);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void addText(LinearLayout root, String text, float sizeSp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sizeSp);
        root.addView(tv);
    }

    private void addLinkButton(LinearLayout root, String label, String url) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception e) {
                Toast.makeText(this, "打不开链接：" + url, Toast.LENGTH_LONG).show();
            }
        });
        root.addView(b);
    }
}
