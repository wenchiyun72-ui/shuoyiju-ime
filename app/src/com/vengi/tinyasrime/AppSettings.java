package com.vengi.tinyasrime;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * User toggles (v17): key sounds and vibration feedback, both default on
 * (the pre-v17 behavior). Stored in SharedPreferences; the IME service
 * reads them on every buzz/sound, so changes apply immediately without
 * restarting the input method.
 */
public class AppSettings {
    private static final String PREFS = "settings";
    private static final String KEY_SOUND = "key_sound";
    private static final String KEY_VIBRATION = "vibration";

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean keySoundEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SOUND, true);
    }

    public static void setKeySoundEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY_SOUND, on).apply();
    }

    public static boolean vibrationEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_VIBRATION, true);
    }

    public static void setVibrationEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY_VIBRATION, on).apply();
    }
}
