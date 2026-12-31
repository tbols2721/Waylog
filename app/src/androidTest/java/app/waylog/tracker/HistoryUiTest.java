package app.waylog.tracker;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class HistoryUiTest {
    @Test public void actualPreviewCancelThenImportAndTripConfirm() throws Exception {
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        Context context=instrumentation.getTargetContext();
        var prefs=Prefs.prefs(context);
        boolean offline=prefs.getBoolean("offline",false);
        File csv=File.createTempFile("synthetic-history-", ".csv",context.getCacheDir());
        // Unique synthetic times in the future isolate this fixture from any
        // existing samples; only the exact new batch is used and cleaned up.
        long t=System.currentTimeMillis()+946080000000L;
        TimeRange range=TimeRange.custom(t,t+5001);
        WaylogApp app=(WaylogApp)context.getApplicationContext();
        long batch=0;
        try {
            assertEquals(0,app.store.load(range,null).fixes.size());
            try(FileOutputStream out=new FileOutputStream(csv)){
                String input="time_utc,latitude,longitude\n"+Instant.ofEpochMilli(t)+",1,2\n"+Instant.ofEpochMilli(t+5000)+",1.0001,2\n";
                out.write(input.getBytes(StandardCharsets.UTF_8));
            }
            prefs.edit().putBoolean("offline",true).commit();
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
                scenario.onActivity(a->a.data.result(HistoryPanel.CSV,Uri.fromFile(csv)));
                awaitText("Import preview · CSV");tap("Cancel");
                assertEquals(0,app.store.load(range,null).fixes.size());
                scenario.onActivity(a->a.data.result(HistoryPanel.CSV,Uri.fromFile(csv)));
                awaitText("Import preview · CSV");tap("Import");
                for(int n=0;n<60&&app.store.load(range,null).fixes.size()!=2;n++)SystemClock.sleep(200);
                Track track=app.store.load(range,null);assertEquals(2,track.fixes.size());
                batch=HistoryEdit.batches(app.store).get(0).id();
                // Wait until the import completion callback releases the UI lock.
                instrumentation.waitForIdleSync();
                for(int n=0;n<40;n++){
                    final boolean[] ready={false};scenario.onActivity(a->ready[0]=!a.app.exporting);if(ready[0])break;SystemClock.sleep(200);
                }
                Journey.Leg leg=new Journey.Leg(track.fixes.get(0),false);leg.add(track.fixes.get(1));
                scenario.onActivity(a->a.data.history.deleteTrip(leg,false,false));
                awaitText("Delete trip GPS points?");tap("Cancel");
                assertEquals(2,app.store.load(range,null).fixes.size());
                scenario.onActivity(a->a.data.history.deleteTrip(leg,false,false));
                awaitText("Delete trip GPS points?");tap("Delete points");
                for(int n=0;n<60&&app.store.load(range,null).fixes.size()!=0;n++)SystemClock.sleep(200);
                assertEquals(0,app.store.load(range,null).fixes.size());
            }
        }finally{
            if(batch!=0){
                var p=HistoryEdit.previewDelete(app.store,null,null,batch);
                HistoryEdit.delete(app.store,p,prefs);HistoryEdit.drainMetadataSafely(app.store,prefs);
            }
            prefs.edit().putBoolean("offline",offline).commit();csv.delete();
        }
    }
    private void awaitText(String label){node(label,false);}
    private void tap(String label){node(label,true);}
    private void node(String label,boolean click){
        var automation=InstrumentationRegistry.getInstrumentation().getUiAutomation();
        for(int n=0;n<60;n++){
            AccessibilityNodeInfo root=automation.getRootInActiveWindow();
            if(root!=null){
                java.util.ArrayDeque<AccessibilityNodeInfo> nodes=new java.util.ArrayDeque<>();
                nodes.add(root);
                while(!nodes.isEmpty()){
                    AccessibilityNodeInfo item=nodes.removeFirst();
                    // Native alert buttons can expose all-caps text.
                    if(item.getText()!=null&&label.equalsIgnoreCase(item.getText().toString())){
                        if(!click)return;
                        for(AccessibilityNodeInfo candidate=item;candidate!=null;candidate=candidate.getParent()){
                            if(candidate.isClickable()&&candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK))return;
                        }
                    }
                    for(int i=0;i<item.getChildCount();i++){
                        AccessibilityNodeInfo child=item.getChild(i);if(child!=null)nodes.addLast(child);
                    }
                }
            }
            SystemClock.sleep(200);
        }
        fail("Could not find "+label);
    }
}
