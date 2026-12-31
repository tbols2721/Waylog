package app.waylog.tracker;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SpatialDeviceTest {
    @Test public void cameraOffOnOpenCancelAndActiveGpsBlock() {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean permission=c.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;
        var prefs=Prefs.prefs(c);boolean existed=prefs.contains("active"), old=prefs.getBoolean("active",false);
        try(ActivityScenario<SpatialActivity> scenario=ActivityScenario.launch(new Intent(c,SpatialActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
            scenario.onActivity(a->{View root=a.getWindow().getDecorView();assertTrue(text(root,"Camera off."));assertFalse(button(root,"Stop camera scan").isEnabled());assertFalse(button(root,"Export point cloud (.ply)").isEnabled());});
            prefs.edit().putBoolean("active",true).commit();
            scenario.onActivity(a->{View root=a.getWindow().getDecorView();button(root,"Start camera scan").performClick();assertTrue(text(root,"Stop GPS recording"));});
            prefs.edit().putBoolean("active",false).commit();
            if(((WaylogApp)c.getApplicationContext()).status==WaylogApp.Status.OFF){
                scenario.onActivity(a->button(a.getWindow().getDecorView(),"Start camera scan").performClick());tap("Cancel");
                scenario.onActivity(a->{assertFalse(button(a.getWindow().getDecorView(),"Stop camera scan").isEnabled());assertFalse(button(a.getWindow().getDecorView(),"Export point cloud (.ply)").isEnabled());});
            }
            // An injected platform callback verifies the denied UI branch even on an AOSP emulator
            // that cannot show a real ARCore camera permission flow. Real permission denial is a device check.
            scenario.onActivity(a->{a.onRequestPermissionsResult(SpatialActivity.CAMERA_REQUEST,new String[]{Manifest.permission.CAMERA},new int[]{PackageManager.PERMISSION_DENIED});assertTrue(text(a.getWindow().getDecorView(),"Camera permission denied"));assertFalse(button(a.getWindow().getDecorView(),"Stop camera scan").isEnabled());});
            assertEquals(permission,c.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED);
        }finally{if(existed)prefs.edit().putBoolean("active",old).commit();else prefs.edit().remove("active").commit();}
    }
    @Test public void unsupportedRearCameraNeverRequestsPermission(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        org.junit.Assume.assumeFalse(c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA));
        org.junit.Assume.assumeFalse(Prefs.prefs(c).getBoolean("active",false));
        org.junit.Assume.assumeTrue(((WaylogApp)c.getApplicationContext()).status==WaylogApp.Status.OFF);
        boolean permission=c.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;
        try(ActivityScenario<SpatialActivity> scenario=ActivityScenario.launch(new Intent(c,SpatialActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
            scenario.onActivity(a->button(a.getWindow().getDecorView(),"Start camera scan").performClick());tap("Continue");
            scenario.onActivity(a->{assertTrue(text(a.getWindow().getDecorView(),"Rear camera unavailable"));assertFalse(button(a.getWindow().getDecorView(),"Stop camera scan").isEnabled());});
            assertEquals(permission,c.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED);
        }
    }
    @Test public void noPlayStoreOrArCoreDoesNotStartCamera(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        org.junit.Assume.assumeFalse(installed(c,"com.google.ar.core")||installed(c,"com.android.vending"));
        org.junit.Assume.assumeFalse(Prefs.prefs(c).getBoolean("active",false));
        org.junit.Assume.assumeTrue(((WaylogApp)c.getApplicationContext()).status==WaylogApp.Status.OFF);
        boolean permission=c.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;
        try(ActivityScenario<SpatialActivity> scenario=ActivityScenario.launch(new Intent(c,SpatialActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
            scenario.onActivity(a->button(a.getWindow().getDecorView(),"Start camera scan").performClick());tap("Continue");
            scenario.onActivity(a->{View root=a.getWindow().getDecorView();assertFalse(button(root,"Stop camera scan").isEnabled());assertTrue(text(root,"unavailable")||text(root,"unsupported")||text(root,"Checking ARCore")||text(root,"ARCore installation")||text(root,"Complete the ARCore"));});
            assertEquals(permission,c.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED);
        }
    }
    private static boolean installed(Context c,String name){try{c.getPackageManager().getPackageInfo(name,0);return true;}catch(PackageManager.NameNotFoundException ignored){return false;}}
    private static boolean text(View v,String part){if(v instanceof TextView&&((TextView)v).getText().toString().contains(part))return true;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(text(g.getChildAt(i),part))return true;}return false;}
    private static Button button(View v,String name){if(v instanceof Button&&name.contentEquals(((Button)v).getText()))return (Button)v;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){Button b=button(g.getChildAt(i),name);if(b!=null)return b;}}return null;}
    private static void tap(String label){var automation=InstrumentationRegistry.getInstrumentation().getUiAutomation();long until=SystemClock.elapsedRealtime()+5000;while(SystemClock.elapsedRealtime()<until){AccessibilityNodeInfo root=automation.getRootInActiveWindow();if(root!=null&&click(root,label))return;SystemClock.sleep(100);}fail("Cannot tap "+label);}
    private static boolean click(AccessibilityNodeInfo n,String label){if(n.getText()!=null&&label.equalsIgnoreCase(n.getText().toString())&&n.isClickable())return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);for(int i=0;i<n.getChildCount();i++){AccessibilityNodeInfo ch=n.getChild(i);if(ch!=null&&click(ch,label))return true;}return false;}
}
