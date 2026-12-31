package com.vengi.tinyasrime;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("说一句");
        title.setTextSize(24);
        root.addView(title);

        TextView intro = new TextView(this);
        intro.setTextSize(16);
        intro.setText("离线语音输入法，识别在手机本地完成，不上传。联网仅用于下载语音模型与检查更新。\n\n"
                + "使用步骤：\n"
                + "1. 点下面按钮授予麦克风权限\n"
                + "2. 点“打开输入法设置”，启用“说一句”\n"
                + "3. 点“切换输入法”，选“说一句”\n"
                + "4. 在任意 App 里点一下右下角麦克风开始说话（震动一下、变红），再点一下结束\n"
                + "5. 长按麦克风展开键盘（可删除、回车、长按空格说话），再长按麦克风收回\n"
                + "6. 展开后点 ⌨ 键进入内置全键盘，再点 ⌨ 回到语音；长按 ⌨ 可选择其他输入法。全键盘字母键角上有小符号，长按字母可左右滑动选符号；全键盘顶部会显示刚复制的内容，点一下粘贴；点左下角「符号」有 123（九宫格数字）/引号/常用（收藏夹）/粘贴（剪贴板历史）分类页，粘贴页条目点右边 ☆ 可收藏到常用，常用条目按住右边 ≡ 可上下拖动排序\n\n"
                + "语音默认中文识别，夹几个英文词可以；点下面「语音模型」可下载切换粤语、英语、韩语等其他语言。");
        root.addView(intro);

        status = new TextView(this);
        status.setTextSize(15);
        root.addView(status);

        Button perm = new Button(this);
        perm.setText("1. 授予麦克风权限");
        perm.setOnClickListener(v -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1));
        root.addView(perm);

        Button settings = new Button(this);
        settings.setText("2. 打开输入法设置（启用本输入法）");
        settings.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        root.addView(settings);

        Button picker = new Button(this);
        picker.setText("3. 切换输入法");
        picker.setOnClickListener(v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });
        root.addView(picker);

        Button prepare = new Button(this);
        prepare.setText("预先解压模型（可选，第一次用会快些）");
        prepare.setOnClickListener(v -> {
            status.setText("正在解压模型…");
            new Thread(() -> {
                try {
                    ModelManager.modelFile(this, "zh");
                    ModelManager.vadFile(this);
                    runOnUiThread(() -> status.setText("模型已准备好。"));
                } catch (Exception e) {
                    runOnUiThread(() -> status.setText("解压失败：" + e.getMessage()));
                }
            }).start();
        });
        root.addView(prepare);

        Button models = new Button(this);
        models.setText("语音模型（下载/切换语言）");
        models.setOnClickListener(v -> startActivity(new Intent(this, ModelSettingsActivity.class)));
        root.addView(models);

        TextView feedbackLabel = new TextView(this);
        feedbackLabel.setTextSize(16);
        feedbackLabel.setText("\n按键反馈（改完立即生效）：");
        root.addView(feedbackLabel);

        Switch soundSwitch = new Switch(this);
        soundSwitch.setText("按键声音（全键盘删除/空格/回车音效）");
        soundSwitch.setTextSize(16);
        soundSwitch.setChecked(AppSettings.keySoundEnabled(this));
        soundSwitch.setOnCheckedChangeListener(
                (v, on) -> AppSettings.setKeySoundEnabled(this, on));
        root.addView(soundSwitch);

        Switch vibrationSwitch = new Switch(this);
        vibrationSwitch.setText("震动反馈（按键、麦克风启停等全部震动）");
        vibrationSwitch.setTextSize(16);
        vibrationSwitch.setChecked(AppSettings.vibrationEnabled(this));
        vibrationSwitch.setOnCheckedChangeListener(
                (v, on) -> AppSettings.setVibrationEnabled(this, on));
        root.addView(vibrationSwitch);

        Button about = new Button(this);
        about.setText("关于 / 意见反馈");
        about.setOnClickListener(v -> startActivity(new Intent(this, AboutActivity.class)));
        root.addView(about);

        Button checkUpdate = new Button(this);
        checkUpdate.setText("检查更新");
        checkUpdate.setOnClickListener(v -> UpdateChecker.checkManually(this));
        root.addView(checkUpdate);

        TextView testLabel = new TextView(this);
        testLabel.setText("\n在这里试一试（点输入框，切到本输入法后说话）：");
        root.addView(testLabel);
        EditText test = new EditText(this);
        test.setHint("语音识别结果会出现在这里");
        test.setMinLines(3);
        root.addView(test);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        updateStatus();
        // Daily silent update check; only prompts if a newer
        // release exists on GitHub (v19).
        UpdateChecker.checkAutomatically(this);
    }

    @Override
    protected void onResume() { super.onResume(); updateStatus(); }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        updateStatus();
    }

    private void updateStatus() {
        if (status == null) return;
        boolean granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        status.setText((granted ? "麦克风权限：已授予 ✓" : "麦克风权限：未授予，请点第 1 步")
                + "\n当前语音模型：" + ModelManager.currentEntry(this).name);
    }
}
