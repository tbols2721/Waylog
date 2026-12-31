package app.waylog.tracker;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.SystemClock;
import android.view.WindowInsetsController;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AppearanceDeviceTest {
    @Test public void nativeThemeAndPaletteFollowPreferenceAfterReopen() {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var prefs=Prefs.prefs(context);
        // Test on a fresh disposable emulator only; no GPS session or map requests.
        String old=prefs.getString("appearance",null);
        boolean retro=prefs.getBoolean("retro",false), offline=prefs.getBoolean("offline",false);
        try {
            prefs.edit().putBoolean("retro",false).putBoolean("offline",true)
                    .putString("appearance","DARK").commit();
            check(context,true);
            prefs.edit().putString("appearance","LIGHT").commit();
            check(context,false);
            prefs.edit().remove("appearance").commit();
            check(context,(context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    ==Configuration.UI_MODE_NIGHT_YES);
            assertEquals(Appearance.SYSTEM,Appearance.selected(context));
        } finally {
            prefs.edit().putString("appearance",old).putBoolean("retro",retro).putBoolean("offline",offline).commit();
        }
    }

    private void check(Context context,boolean dark) {
        try (ActivityScenario<MainActivity> scenario=ActivityScenario.launch(
                new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
            scenario.onActivity(a -> {
                assertEquals(dark,a.ui.dark);
                int actual=((ColorDrawable)a.screen.root.getBackground()).getColor();
                assertEquals(dark?0xff1c2430:Color.WHITE,actual);
                assertEquals(dark?0xff75b6ff:0xff0864d3,Ui.BLUE);
                assertEquals(WaylogApp.Status.OFF,a.app.status);
                // Validate platform text theme too, not just the custom main palette.
                android.util.TypedValue value=new android.util.TypedValue();
                assertTrue(a.getTheme().resolveAttribute(android.R.attr.textColorPrimary,value,true));
                android.content.res.ColorStateList colors=value.resourceId==0
                        ? android.content.res.ColorStateList.valueOf(value.data)
                        : a.getColorStateList(value.resourceId);
                int text=colors.getDefaultColor();
                assertEquals(dark,Color.red(text)>128);
            });
            scenario.recreate();
            scenario.onActivity(a -> assertEquals(dark,a.ui.dark));
        }
    }
}
