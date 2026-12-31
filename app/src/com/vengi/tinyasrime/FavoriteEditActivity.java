package com.vengi.tinyasrime;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.List;

/**
 * Simple editor page launched from the 常用 (favourites) page's "+"
 * button: type any text (e.g. a home address) and save it as a
 * favourite entry. A separate activity is used instead of a dialog
 * inside the IME window because IME-window dialogs are unreliable on
 * some OEM ROMs, and an EditText inside the IME view cannot receive
 * our own keyboard's commits (they go to the host app).
 */
public class FavoriteEditActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("添加常用");
        title.setTextSize(20);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("输入要保存的内容（如常用地址），保存后在输入法的「常用」页点一下即可粘贴。");
        hint.setTextSize(14);
        hint.setTextColor(Color.GRAY);
        hint.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(hint);

        final EditText edit = new EditText(this);
        edit.setHint("在这里输入…");
        edit.setMinLines(3);
        edit.setGravity(Gravity.TOP | Gravity.START);
        root.addView(edit, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, pad, 0, 0);

        Button cancel = new Button(this);
        cancel.setText("取消");
        cancel.setOnClickListener(v -> finish());
        buttons.addView(cancel, new LinearLayout.LayoutParams(0, -2, 1f));

        Button save = new Button(this);
        save.setText("保存到常用");
        save.setOnClickListener(v -> {
            String text = edit.getText().toString().trim();
            if (text.isEmpty()) {
                Toast.makeText(this, "先输入内容再保存", Toast.LENGTH_SHORT).show();
                return;
            }
            if (text.length() > 10000) text = text.substring(0, 10000);
            List<String> items = new ArrayList<>();
            SharedPreferences sp = getSharedPreferences("clipboard_history", MODE_PRIVATE);
            try {
                JSONArray arr = new JSONArray(sp.getString("favorites", "[]"));
                for (int i = 0; i < arr.length(); i++) items.add(arr.optString(i));
            } catch (Exception ignored) {}
            items.remove(text);
            items.add(0, text);
            while (items.size() > 50) items.remove(items.size() - 1);
            JSONArray out = new JSONArray();
            for (String t : items) out.put(t);
            sp.edit().putString("favorites", out.toString()).apply();
            Toast.makeText(this, "已保存到常用", Toast.LENGTH_SHORT).show();
            finish();
        });
        buttons.addView(save, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(buttons);

        setContentView(root);
        edit.requestFocus();
    }
}
