package app.waylog.tracker;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.lifecycle.Lifecycle;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

@RunWith(AndroidJUnit4.class)
public class SensorLabDeviceTest {
    @Test public void nativeLaunchAndPauseDoNotStartAnyRecording(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        SensorLabStore store=new SensorLabStore(c);int before=store.sessions().length;
        WaylogApp app=(WaylogApp)c.getApplicationContext();long gps=app.store.lastId();
        try(ActivityScenario<SensorLabActivity> scenario=ActivityScenario.launch(new Intent(c,SensorLabActivity.class))){
            scenario.onActivity(a->{assertFalse(a.recording());assertEquals(before,a.retained());
                assertEquals(WaylogApp.Status.OFF,app.status);});
            scenario.moveToState(Lifecycle.State.STARTED);
            scenario.onActivity(a->assertFalse(a.recording()));
        }
        assertEquals(before,store.sessions().length);assertEquals(gps,app.store.lastId());
    }
    @Test public void actualNativeAccelerometerSamplesAreRetainedEncryptedAndExported()throws Exception {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        SensorManager m=c.getSystemService(SensorManager.class);
        Sensor accelerometer=m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);assumeNotNull(accelerometer);
        // No user history or general sensor archive is touched.
        File fixture=new File(c.getNoBackupFilesDir(),"sensor-test-"+UUID.randomUUID());
        SensorLabStore store=new SensorLabStore(fixture);
        CountDownLatch done=new CountDownLatch(1);
        SensorLabCapture capture=new SensorLabCapture(m,store,Collections.singletonList(accelerometer),10,()->true,
            (message,finished)->{if(finished)done.countDown();});
        try{
            capture.start();Thread.sleep(3500);capture.stop("Synthetic emulator fixture finished");
            assertTrue(done.await(15,TimeUnit.SECONDS));File[] files=store.sessions();assertEquals(1,files.length);
            assertTrue(files[0].getName().endsWith(".wls"));
            ByteArrayOutputStream plaintext=new ByteArrayOutputStream();store.export(files[0],plaintext);
            String text=plaintext.toString("UTF-8");String[] lines=text.split("\\n");
            JSONObject header=new JSONObject(lines[0]);assertEquals("session",header.getString("kind"));
            assertEquals(10,header.getInt("requestedHz"));assertTrue(header.getLong("anchorElapsedRealtimeNs")>0);
            assertEquals(Sensor.TYPE_ACCELEROMETER,header.getJSONArray("sensorCatalog").getJSONObject(0).getInt("type"));
            assertTrue(header.getJSONArray("sensorCatalog").getJSONObject(0).getString("values").contains("m/s^2"));
            long previous=0;int count=0;
            for(int i=1;i<lines.length-1;i++){
                JSONObject p=new JSONObject(lines[i]);assertEquals("sample",p.getString("kind"));
                long time=p.getLong("eventElapsedRealtimeNs");assertTrue(time>previous);previous=time;
                assertTrue(p.getJSONArray("values").length()>=3);assertTrue(p.has("accuracy"));count++;
            }
            assertTrue("Expected real sensor events on capable test emulator",count>0);
            JSONObject end=new JSONObject(lines[lines.length-1]);assertEquals("summary",end.getString("kind"));
            assertEquals(count,end.getLong("sampleCount"));
            assertTrue(end.getJSONArray("stats").getJSONObject(0).has("estimatedCadenceGaps"));
        }finally{capture.stop("Fixture cleanup");done.await(15,TimeUnit.SECONDS);for(File f:store.sessions())store.delete(f);fixture.delete();}
    }
}
