package app.waylog.tracker;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.view.View;
import android.view.WindowInsetsController;
import android.view.Window;

/** Local appearance only. It does not change recording, storage or map requests. */
enum Appearance {
    SYSTEM("System"), LIGHT("Light"), DARK("Dark"), FLIGHT_DECK("Flight Deck");
    final String title;
    Appearance(String title) { this.title=title; }

    static Appearance selected(Context context) {
        String saved=Prefs.prefs(context).getString("appearance", SYSTEM.name());
        try { return valueOf(saved); } catch (IllegalArgumentException | NullPointerException ignored) { return SYSTEM; }
    }

    static boolean flightDeck(Context context) {
        return selected(context)==FLIGHT_DECK && !Prefs.prefs(context).getBoolean("retro",false);
    }

    static boolean dark(Context context) {
        return resolve(selected(context), Prefs.prefs(context).getBoolean("retro", false), systemDark(context));
    }

    static boolean systemDark(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    static boolean resolve(Appearance appearance, boolean retro, boolean systemDark) {
        return retro || appearance == DARK || appearance == FLIGHT_DECK || (appearance == SYSTEM && systemDark);
    }

    /** Resolve before onCreate so Android widgets and native dialogs use the same theme. */
    static void applyTheme(Activity activity) {
        activity.setTheme(flightDeck(activity) ? R.style.FlightDeckTheme : dark(activity) ? R.style.DarkTheme : R.style.AppTheme);
    }

    static void bars(Activity activity, boolean dark, int surface) {
        if (flightDeck(activity)) surface=FlightDeckPalette.SURFACE;
        Window window=activity.getWindow();
        window.setStatusBarColor(surface);
        window.setNavigationBarColor(surface);
        if (Build.VERSION.SDK_INT>=29) window.setNavigationBarContrastEnforced(false);
        // This is called after setContentView. Apply the legacy flags as a
        // fallback until the decor has a controller (and for API 26–29).
        View decor=window.getDecorView();
        int flags=decor.getSystemUiVisibility();
        int legacy=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        decor.setSystemUiVisibility(dark?flags&~legacy:flags|legacy);
        if (Build.VERSION.SDK_INT>=30) {
            WindowInsetsController controller=decor.getWindowInsetsController();
            if (controller!=null) {
                int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(dark?0:mask,mask);
            }
        }
    }
}
