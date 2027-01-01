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

    @Test public void largeTextCoreLabelsHaveNoEllipsisOrVerticalClipping() throws Exception {
        var inst=InstrumentationRegistry.getInstrumentation();
        Context context=inst.getTargetContext();
        // The CI emulator only. Do not mutate a physical phone's font setting.
        org.junit.Assume.assumeTrue(shell("getprop ro.kernel.qemu").trim().equals("1"));
        String font=shell("settings get system font_scale").trim();
        var prefs=Prefs.prefs(context);
        String old=prefs.getString("appearance",null);
        boolean retro=prefs.getBoolean("retro",false), offline=prefs.getBoolean("offline",false);
        try {
            prefs.edit().putBoolean("retro",false).putBoolean("offline",true)
                    .putString("appearance","FLIGHT_DECK").commit();
            shell("settings put system font_scale 2.0");
            SystemClock.sleep(1500);
            try (ActivityScenario<MainActivity> scenario=ActivityScenario.launch(new Intent(context,MainActivity.class))) {
                inst.waitForIdleSync();
                SystemClock.sleep(1500);
                scenario.onActivity(a -> {
                    assertTrue(a.getResources().getConfiguration().fontScale>=1.9f);
                    for (String label : new String[]{"Waylog","Stopped","Timeline","Replay","Insights","Tracking controls","Start tracking","Export","Map and navigation"}) {
                        android.widget.TextView t=find(a.screen.root,label);
                        assertNotNull(label,t);
                        assertTextLayout(t);
                    }
                    for(String description : new String[]{"Zoom in","Zoom out","Layers"}) {
                        android.view.View button=findDescription(a.screen.root,description);
                        assertNotNull(description,button);
                        assertTrue(description,button.isShown() && button.getWidth()>0 && button.getHeight()>0);
                    }
                    assertTrue(a.screen.expedition.isShown());
                    assertTrue(findDescription(a.screen.root,"Zoom in").isClickable());
                    assertTrue(findDescription(a.screen.root,"Zoom out").isClickable());
                    android.widget.TextView ready=find(a.screen.root,"Ready to track");
                    // Existing synthetic device tests may leave history; when the empty
                    // summary is visible, inspect its complete actual layout too.
                    if(ready!=null && ready.isShown()) assertTextLayout(ready);
                });
            }
        } finally {
            shell(font.matches("[0-9]+(\\.[0-9]+)?") ? "settings put system font_scale "+font : "settings delete system font_scale");
            prefs.edit().putString("appearance",old).putBoolean("retro",retro).putBoolean("offline",offline).commit();
            SystemClock.sleep(1000);
        }
    }

    private static String shell(String command) throws Exception {
        try (var fd=InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);
             var in=new java.io.FileInputStream(fd.getFileDescriptor())) {
            return new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static android.widget.TextView find(android.view.View v,String text) {
        if(v instanceof android.widget.TextView t && text.contentEquals(t.getText()))return t;
        if(v instanceof android.view.ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            var t=find(group.getChildAt(i),text); if(t!=null)return t;
        }
        return null;
    }

    private static android.view.View findDescription(android.view.View v,String description) {
        if(description.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof android.view.ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            var item=findDescription(group.getChildAt(i),description); if(item!=null)return item;
        }
        return null;
    }

    private static void assertTextLayout(android.widget.TextView t) {
        var layout=t.getLayout();
        assertNotNull(t.getText().toString(),layout);
        for(int i=0;i<layout.getLineCount();i++)assertEquals(t.getText().toString(),0,layout.getEllipsisCount(i));
        assertEquals(t.getText().toString(),t.length(),layout.getLineEnd(layout.getLineCount()-1));
        assertTrue(t.getText().toString(),layout.getHeight()<=t.getHeight()-t.getCompoundPaddingTop()-t.getCompoundPaddingBottom());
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
