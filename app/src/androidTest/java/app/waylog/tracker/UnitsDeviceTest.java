package app.waylog.tracker;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class UnitsDeviceTest {
    @Test public void unitsMenuPersistsAcrossReopen() {
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        Context context=instrumentation.getTargetContext();
        var prefs=Prefs.prefs(context);
        String old=prefs.getString("units",null);
        boolean offline=prefs.getBoolean("offline",false);
        try {
            prefs.edit().remove("units").putBoolean("offline",true).commit();
            try (ActivityScenario<MainActivity> scenario=ActivityScenario.launch(
                new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
                scenario.onActivity(a->{
                    assertEquals(Units.METRIC,Units.current());
                    a.screen.more.performClick();
                });
                tap("Measurement units");
                tap(Units.STANDARD.title);
                scenario.onActivity(a->{
                    assertEquals(Units.STANDARD,Units.current());
                    assertEquals("STANDARD",prefs.getString("units",null));
                    assertEquals("328 ft",Journey.distance(100));
                    assertTrue(Journey.speed(10).endsWith(" mph"));
                    assertEquals(WaylogApp.Status.OFF,a.app.status);
                });
                scenario.recreate();
                scenario.onActivity(a->{
                    assertEquals(Units.STANDARD,Units.current());
                    a.screen.more.performClick();
                });
                tap("Measurement units");
                tap(Units.METRIC.title);
                scenario.onActivity(a->assertEquals("100 m",Journey.distance(100)));
            }
        } finally {
            prefs.edit().putString("units",old).putBoolean("offline",offline).commit();
            Units.select(Units.parse(old));
        }
    }
    private void tap(String label) {
        var automation=InstrumentationRegistry.getInstrumentation().getUiAutomation();
        for(int i=0;i<40;i++){
            AccessibilityNodeInfo root=automation.getRootInActiveWindow();
            if(root!=null) for(AccessibilityNodeInfo node:root.findAccessibilityNodeInfosByText(label)) {
                if(node.getText()==null||!label.contentEquals(node.getText()))continue;
                for(AccessibilityNodeInfo item=node;item!=null;item=item.getParent())
                    if(item.isClickable()&&item.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
            }
            SystemClock.sleep(250);
        }
        fail("Unable to click "+label);
    }
}
