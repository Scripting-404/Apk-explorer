package com.apk.editor.mcp;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import com.apk.editor.R;

/** Accent color and AMOLED options. */
public class Look {
    public static final String[] NAMES = {"System (Material You)", "Cyan", "Blue", "Green", "Orange", "Pink", "Purple", "Red"};

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences("p", 0);
    }

    public static int accent(Context c) {
        return p(c).getInt("accent", 0);
    }

    public static boolean amoled(Context c) {
        return p(c).getBoolean("amoled", false);
    }

    public static void setAccent(Context c, int i) {
        p(c).edit().putInt("accent", Math.max(0, Math.min(i, NAMES.length - 1))).apply();
    }

    public static void setAmoled(Context c, boolean v) {
        p(c).edit().putBoolean("amoled", v).apply();
    }

    public static String accentName(Context c) {
        return NAMES[Math.min(accent(c), NAMES.length - 1)];
    }

    public static String amoledName(Context c) {
        return amoled(c) ? "On" : "Off";
    }

    public static void apply(Activity a) {
        int[] ids = {0, R.style.ThemeOverlay_A404_Cyan, R.style.ThemeOverlay_A404_Blue, R.style.ThemeOverlay_A404_Green,
                R.style.ThemeOverlay_A404_Orange, R.style.ThemeOverlay_A404_Pink, R.style.ThemeOverlay_A404_Purple, R.style.ThemeOverlay_A404_Red};
        int i = accent(a);
        if (i > 0 && i < ids.length) a.getTheme().applyStyle(ids[i], true);
        boolean night = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (night && amoled(a)) a.getTheme().applyStyle(R.style.ThemeOverlay_A404_Amoled, true);
    }
}
