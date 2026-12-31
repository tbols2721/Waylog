package app.waylog.tracker;
import android.content.Context;
import android.content.Intent;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class CellularLabDeviceTest {
    private CellularReading.Cell synthetic(long modem){
        return new CellularReading.Cell("NR",true,1,modem,"310","026",12345678901L,12,8,630000,Arrays.asList(77),
                -90,null,-90,-8,8,null,null,null,null,42);
    }
    @Test public void opensStoppedAndPermissionDenialCannotCreateSession(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        try(ActivityScenario<CellularLabActivity> activity=ActivityScenario.launch(new Intent(c,CellularLabActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))){
            activity.onActivity(a->{
                assertFalse(a.recording());assertNotNull(find(a.getWindow().getDecorView(),"Stopped · no cellular observations collected"));
                assertFalse(find(a.getWindow().getDecorView(),"Stop cellular recording").isEnabled());
                int before=a.retained();
                if(c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                    a.onRequestPermissionsResult(193,new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION},new int[]{android.content.pm.PackageManager.PERMISSION_DENIED});
                    assertNotNull(find(a.getWindow().getDecorView(),"Precise location denied or approximate only. No observations collected."));
                }
                assertEquals(before,a.retained());assertFalse(a.recording());
            });
            activity.recreate();
            activity.onActivity(a->assertFalse(a.recording()));
        }
    }
    @Test public void explicitSyntheticCaptureSealsEncryptedSessionAndExportsOnlyAllowlist()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File directory=new File(c.getNoBackupFilesDir(),"cellular-test-"+UUID.randomUUID());
        CellularStore store=new CellularStore(directory);CountDownLatch sample=new CountDownLatch(1),done=new CountDownLatch(1);
        AtomicBoolean allowed=new AtomicBoolean(true);AtomicInteger reads=new AtomicInteger();
        CellularCapture cap=new CellularCapture(null,store,allowed::get,(status,s,o,finished)->{
            if(s!=null)sample.countDown();if(finished)done.countDown();
        },(source,now)->{
            reads.incrementAndGet();return new CellularReading.Snapshot(source,now,Arrays.asList(synthetic(now)),0,false);
        });
        try{
            cap.start();assertTrue(sample.await(10,TimeUnit.SECONDS));allowed.set(false);cap.stop("Synthetic foreground ended");
            assertTrue(done.await(10,TimeUnit.SECONDS));assertFalse(cap.active());assertEquals(1,reads.get());
            File[] files=store.sessions();assertEquals(1,files.length);assertTrue(files[0].getName().endsWith(".wlc"));
            byte[] raw=java.nio.file.Files.readAllBytes(files[0].toPath());
            assertFalse(new String(raw,StandardCharsets.ISO_8859_1).contains("12345678901"));
            ByteArrayOutputStream plain=new ByteArrayOutputStream();store.export(files[0],plain);
            String[] lines=plain.toString("UTF-8").trim().split("\\n");assertEquals(3,lines.length);
            JSONObject header=new JSONObject(lines[0]);assertTrue(header.has("anchorElapsedRealtimeMs"));assertTrue(header.has("anchorUtcMs"));
            JSONObject cell=new JSONObject(lines[1]).getJSONArray("cells").getJSONObject(0);
            assertEquals(12345678901L,cell.getLong("cellId"));assertEquals("026",cell.getString("mnc"));assertEquals(42,cell.getInt("nrTimingAdvanceIndexRaw"));
            assertTrue(cell.isNull("lteTimingAdvanceRaw"));assertTrue(cell.isNull("rssiDbm"));
            assertFalse(cell.has("latitude"));assertFalse(cell.has("imsi"));assertFalse(cell.has("imei"));
            assertEquals("summary",new JSONObject(lines[2]).getString("kind"));
            assertTrue(store.delete(files[0]));assertEquals(0,store.sessions().length);
        }finally{
            cap.stop("Cleanup");done.await(10,TimeUnit.SECONDS);
            for(File f:store.sessions())store.delete(f);directory.delete();
        }
    }
    @Test public void unavailableCellListNotDeclaredNoService()throws Exception{
        CellularReading.Snapshot s=CellularAndroid.snapshot(CellularReading.Source.DEFAULT_SUBSCRIPTION_REFRESH,1000,null);
        assertTrue(s.unavailable());assertTrue(s.cells().isEmpty());
        JSONObject j=CellularAndroid.document(s,new CellularReading.Tracker().observe(s));
        assertTrue(j.getBoolean("unavailable"));assertFalse(j.has("serviceState"));
    }
    private android.view.View find(android.view.View v,String text){
        if(v instanceof TextView t&&text.contentEquals(t.getText()))return t;
        if(v instanceof android.view.ViewGroup g)for(int i=0;i<g.getChildCount();i++){android.view.View result=find(g.getChildAt(i),text);if(result!=null)return result;}
        return null;
    }
}
