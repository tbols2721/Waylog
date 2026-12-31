package app.waylog.tracker;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PrivacyMonitorDeviceTest {
    private Context context(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
    private static void emulatorOnly(){
        org.junit.Assume.assumeTrue(Build.HARDWARE.contains("ranchu")||Build.HARDWARE.contains("goldfish"));
    }
    @Test public void explicitPrivateAggregateReportSaveAndDelete()throws Exception{
        File temp=new File(context().getCacheDir(),"monitor-report-fixture-"+SystemClock.elapsedRealtime());
        PrivacyMonitorReports reports=new PrivacyMonitorReports(temp);
        NearbyObservations.Counts c=new NearbyObservations.Counts(2,1,3,1,false);
        var sample=new PrivacyMonitorReports.Sample(60,true,true,2,1,0,0,4,-1);
        var input=new PrivacyMonitorReports.Report(60,true,true,c,c,4,-1,List.of(sample));
        assertEquals(0,reports.list().length);
        reports.save(input);
        File[] files=reports.list();assertEquals(1,files.length);
        try{
            String json=new String(Files.readAllBytes(files[0].toPath()),StandardCharsets.UTF_8);
            assertFalse(json.contains("02:00"));assertFalse(json.contains("latitude"));assertFalse(json.contains("address"));
            assertTrue(new org.json.JSONObject(json).getJSONObject("wifi").isNull("recent"));
            var decoded=reports.read(files[0]);assertEquals(2,decoded.ble().recent());assertEquals(-1,decoded.wifiAgo());
            assertTrue(decoded.description().contains("unobserved"));
            assertEquals(1,decoded.samples().size());
        }finally{assertTrue(reports.delete(files[0]));}
        assertEquals(0,reports.list().length);
        reports.save(input);reports.save(input);
        File[] two=reports.list();assertEquals(2,two.length);
        File missing=files[0];assertFalse(reports.delete(missing));
        var result=reports.deleteAll(new File[]{two[0],two[1],missing});
        assertEquals(2,result.deleted());assertEquals(1,result.unconfirmed());assertEquals(0,reports.list().length);
    }
    @Test public void monitorEntryHasNoAutomaticSessionAndIsNotExported()throws Exception{
        Context c=context();
        assertFalse(c.getPackageManager().getActivityInfo(new android.content.ComponentName(c,PrivacyMonitorActivity.class),0).exported);
        assertFalse(c.getPackageManager().getServiceInfo(new android.content.ComponentName(c,PrivacyMonitorService.class),0).exported);
        try(ActivityScenario<PrivacyMonitorActivity> scene=ActivityScenario.launch(new Intent(c,PrivacyMonitorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
            scene.onActivity(a->assertNull(PrivacyMonitorService.current()));
            scene.moveToState(Lifecycle.State.CREATED);
            assertNull(PrivacyMonitorService.current());
        }
    }
    @Test public void appLockBlocksReportViewingSavingAndStartingFromDirectEntry(){
        emulatorOnly();Context c=context();
        var p=Prefs.prefs(c);boolean previous=p.getBoolean("lock",false);
        p.edit().putBoolean("lock",true).commit();
        try(ActivityScenario<PrivacyMonitorActivity> scene=ActivityScenario.launch(new Intent(c,PrivacyMonitorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
            scene.onActivity(a->{
                View root=a.getWindow().getDecorView();
                assertFalse(findButton(root,"Start 2-minute visible session").isEnabled());
                assertFalse(findButton(root,"Start continuous monitoring").isEnabled());
                assertFalse(findButton(root,"Save aggregate report on this phone").isEnabled());
                assertFalse(findButton(root,"View or delete saved reports").isEnabled());
                assertTrue(findButton(root,"Unlock Waylog").isEnabled());
            });
        }finally{p.edit().putBoolean("lock",previous).commit();}
    }
    @Test @androidx.test.filters.SdkSuppress(minSdkVersion=33)
    public void explicitContinuousServiceNotificationStopAndClear()throws Exception{
        emulatorOnly();
        Context c=context();
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        var automation=instrumentation.getUiAutomation();
        String[] permissions={Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.POST_NOTIFICATIONS};
        // Disposable emulator only. No real device, sensor, or user settings.
        for(String p:permissions)if(!PassiveNearbyMonitor.granted(c,p))automation.grantRuntimePermission(c.getPackageName(),p);
        org.junit.Assume.assumeTrue(PassiveNearbyMonitor.locationEnabled(c)&&PrivacyMonitorService.canNotify(c));
        try(ActivityScenario<PrivacyMonitorActivity> scene=ActivityScenario.launch(new Intent(c,PrivacyMonitorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
            scene.onActivity(a->clickButton(a.getWindow().getDecorView(),"Start continuous monitoring"));
            tapDialog("Start monitoring");
            for(int i=0;i<40&&PrivacyMonitorService.current()==null;i++)SystemClock.sleep(250);
            assertNotNull("Explicit visible start must create service",PrivacyMonitorService.current());
            scene.moveToState(Lifecycle.State.CREATED); // activity background; service remains visibly notified
            NotificationManager notifications=c.getSystemService(NotificationManager.class);
            android.app.Notification note=null;
            for(var entry:notifications.getActiveNotifications())if(entry.getId()==PrivacyMonitorService.NOTIFICATION)note=entry.getNotification();
            assertNotNull("Ongoing notification required",note);
            assertTrue((note.flags&android.app.Notification.FLAG_ONGOING_EVENT)!=0);
            assertEquals(android.app.Notification.VISIBILITY_SECRET,note.visibility);
            assertNotNull(note.actions);
            note.actions[0].actionIntent.send(); // exact pending Stop action in Android notification
            for(int i=0;i<40&&PrivacyMonitorService.current()!=null;i++)SystemClock.sleep(250);
            assertNull("Stop must clear service and observers",PrivacyMonitorService.current());
            scene.moveToState(Lifecycle.State.RESUMED);
            assertNull("Reopening must not rearm",PrivacyMonitorService.current());
        }finally{
            instrumentation.runOnMainSync(()->{PrivacyMonitorService s=PrivacyMonitorService.current();if(s!=null)s.stop();});
        }
    }
    private static void clickButton(View view,String label){
        if(view instanceof Button b&&label.contentEquals(b.getText())){b.performClick();return;}
        if(view instanceof ViewGroup parent)for(int i=0;i<parent.getChildCount();i++){
            if(findButton(parent.getChildAt(i),label)!=null){findButton(parent.getChildAt(i),label).performClick();return;}
        }
        fail("Missing button "+label);
    }
    private static Button findButton(View view,String label){
        if(view instanceof Button b&&label.contentEquals(b.getText()))return b;
        if(view instanceof ViewGroup p)for(int i=0;i<p.getChildCount();i++){Button b=findButton(p.getChildAt(i),label);if(b!=null)return b;}
        return null;
    }
    private static void tapDialog(String label){
        var automation=InstrumentationRegistry.getInstrumentation().getUiAutomation();
        for(int i=0;i<40;i++){
            AccessibilityNodeInfo root=automation.getRootInActiveWindow();
            if(root!=null){
                for(AccessibilityNodeInfo node:root.findAccessibilityNodeInfosByText(label)){
                    if(label.equalsIgnoreCase(String.valueOf(node.getText()))&&node.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
                }
            }
            SystemClock.sleep(250);
        }
        fail("Missing confirmation "+label);
    }
}
