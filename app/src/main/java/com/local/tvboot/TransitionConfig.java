package com.local.tvboot;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.text.TextUtils;

/**
 * Stores transition animation toggle, preset style selection, and custom status text
 * in Device-Protected Storage so DirectBootHomeActivity can access them before user unlock.
 */
public final class TransitionConfig {

    private static final String KEY_ENABLED = "transition_enabled";
    private static final String KEY_STYLE = "transition_style";
    private static final String KEY_LABEL_TEXT = "transition_label_text";

    public static final String DEFAULT_LABEL_TEXT = "启动中";

    public static final String STYLE_ORBITAL_GLOW = "orbital_glow";
    public static final String STYLE_AURORA_WAVE = "aurora_wave";
    public static final String STYLE_SOUND_BARS = "sound_bars";
    public static final String STYLE_RIPPLE_RINGS = "ripple_rings";
    public static final String STYLE_INFINITY_GLOW = "infinity_glow";
    public static final String STYLE_MINIMAL_PULSE = "minimal_pulse";

    private TransitionConfig() {
    }

    private static Context getStorageContext(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return context.createDeviceProtectedStorageContext();
        }
        return context.getApplicationContext();
    }

    private static SharedPreferences getPrefs(Context context) {
        return getStorageContext(context).getSharedPreferences(
                BootReceiver.PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context context) {
        return getPrefs(context).getBoolean(KEY_ENABLED, true);
    }

    public static void setEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
        String target = BootReceiver.getTargetPackage(context);
        BootReceiver.syncDirectBootHomeComponent(context, target);
        if (!TextUtils.isEmpty(target)) {
            BootReceiver.syncSystemBootConfigAsync(context, target, null);
        }
    }

    public static String getStyle(Context context) {
        String style = getPrefs(context).getString(KEY_STYLE, STYLE_ORBITAL_GLOW);
        if (STYLE_ORBITAL_GLOW.equals(style)
                || STYLE_AURORA_WAVE.equals(style)
                || STYLE_SOUND_BARS.equals(style)
                || STYLE_RIPPLE_RINGS.equals(style)
                || STYLE_INFINITY_GLOW.equals(style)
                || STYLE_MINIMAL_PULSE.equals(style)) {
            return style;
        }
        return STYLE_ORBITAL_GLOW;
    }

    public static void setStyle(Context context, String style) {
        getPrefs(context).edit().putString(KEY_STYLE, style).apply();
    }

    public static String getLabelText(Context context) {
        SharedPreferences prefs = getPrefs(context);
        if (!prefs.contains(KEY_LABEL_TEXT)) {
            return DEFAULT_LABEL_TEXT;
        }
        String text = prefs.getString(KEY_LABEL_TEXT, DEFAULT_LABEL_TEXT);
        return text != null ? text : "";
    }

    public static void setLabelText(Context context, String text) {
        getPrefs(context).edit()
                .putString(KEY_LABEL_TEXT, text != null ? text.trim() : "")
                .apply();
    }

    public static String getStyleDisplayName(Context context) {
        if (!isEnabled(context)) {
            return "已关闭";
        }
        return getStyleLabel(getStyle(context));
    }

    public static String getStyleLabel(String style) {
        if (STYLE_AURORA_WAVE.equals(style)) return "星轨双环";
        if (STYLE_SOUND_BARS.equals(style)) return "律动声波";
        if (STYLE_RIPPLE_RINGS.equals(style)) return "静谧涟漪";
        if (STYLE_INFINITY_GLOW.equals(style)) return "光语矩阵";
        if (STYLE_MINIMAL_PULSE.equals(style)) return "极简呼吸";
        return "流光星环";
    }
}
