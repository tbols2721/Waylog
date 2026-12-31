package app.waylog.tracker;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.view.Window;

/** Local appearance only. It does not change recording, storage or map requests. */
enum Appearance {
    SYSTEM("System"), LIGHT("Light"), DARK("Dark");
    final String title;
    Appearance(String title) { this.title=title; }

    static Appearance selected(Context context) {
        String saved=Prefs.prefs(context).getString("appearance", SYSTEM.name());
        try { return valueOf(saved); } catch (IllegalArgumentException | NullPointerException ignored) { return SYSTEM; }
    }

    static boolean dark(Context context) {
        return resolve(selected(context), Prefs.prefs(context).getBoolean("retro", false),
                (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                        == Configuration.UI_MODE_NIGHT_YES);
    }

    static boolean resolve(Appearance appearance, boolean retro, boolean systemDark) {
        return retro || appearance == DARK || (appearance == SYSTEM && systemDark);
    }

    /** Resolve before onCreate so Android widgets and native dialogs use the same theme. */
    static void applyTheme(Activity activity) {
        activity.setTheme(dark(activity) ? R.style.DarkTheme : R.style.AppTheme);
    }

    static void bars(Activity activity, boolean dark, int surface) {
        Window window=activity.getWindow();
        window.setStatusBarColor(surface);
        window.setNavigationBarColor(surface);
        // Obtain the decor first; PhoneWindow has no insets controller until
        // its decor exists. Compat also supports the API 26/27 system bars.
        var controller=androidx.core.view.WindowCompat.getInsetsController(window,window.getDecorView());
        controller.setAppearanceLightStatusBars(!dark);
        controller.setAppearanceLightNavigationBars(!dark);
    }
}
