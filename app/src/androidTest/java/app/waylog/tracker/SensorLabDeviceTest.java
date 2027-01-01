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
    private static android.widget.TextView text(android.view.View root,String label){
        if(root instanceof android.widget.TextView t&&t.getText().toString().equals(label))return t;
        if(root instanceof android.view.ViewGroup g)for(int i=0;i<g.getChildCount();i++){
            android.widget.TextView t=text(g.getChildAt(i),label);if(t!=null)return t;
        }
        return null;
    }
    private static void click(SensorLabActivity a,String label){
        android.widget.TextView t=text(a.getWindow().getDecorView(),label);assertNotNull(label,t);assertTrue(label+" enabled",t.isEnabled());assertTrue(t.performClick());
    }
    private static void dialogClick(String label)throws InterruptedException{
        var automation=InstrumentationRegistry.getInstrumentation().getUiAutomation();
        long end=android.os.SystemClock.elapsedRealtime()+12000;
        String visible="";
        while(android.os.SystemClock.elapsedRealtime()<end){
            var root=automation.getRootInActiveWindow();
            if(root!=null){
                ArrayDeque<android.view.accessibility.AccessibilityNodeInfo> queue=new ArrayDeque<>();queue.add(root);
                StringBuilder labels=new StringBuilder();
                while(!queue.isEmpty()){
                    var n=queue.remove();CharSequence text=n.getText();
                    if(text!=null){
                        labels.append(text).append(" | ");
                        if(label.equalsIgnoreCase(text.toString())&&n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))return;
                    }
                    for(int i=0;i<n.getChildCount();i++){var child=n.getChild(i);if(child!=null)queue.add(child);}
                }
                visible=labels.toString();
            }
            Thread.sleep(200);
        }
        fail("Could not click dialog action "+label+"; visible labels: "+visible);
    }
    @Test public void quickStartActivityRecordsReviewsAndExportConfirmation()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        SensorManager m=c.getSystemService(SensorManager.class);
        assumeNotNull(m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER));
        SensorLabStore store=new SensorLabStore(c);Set<File> before=new HashSet<>(Arrays.asList(store.sessions()));
        try(ActivityScenario<SensorLabActivity> scenario=ActivityScenario.launch(new Intent(c,SensorLabActivity.class))){
            scenario.onActivity(a->{
                assertFalse(a.recording());
                click(a,"Customize sensors");click(a,"Clear sensor selections");
                assertFalse(text(a.getWindow().getDecorView(),"Start recording").isEnabled());
                click(a,"Motion");assertTrue(text(a.getWindow().getDecorView(),"Start recording").isEnabled());
                click(a,"Hide custom sensors");click(a,"Start recording");
            });
            dialogClick("Start");
            Thread.sleep(3500);
            scenario.onActivity(a->{assertTrue(a.recording());click(a,"Stop recording");});
            long end=android.os.SystemClock.elapsedRealtime()+15000;
            File saved=null;
            while(android.os.SystemClock.elapsedRealtime()<end){
                for(File f:store.sessions())if(!before.contains(f)&&f.getName().endsWith(".wls"))saved=f;
                if(saved!=null&&!SensorLabCapture.occupied())break;
                Thread.sleep(200);
            }
            assertNotNull("Encrypted retained session",saved);
            scenario.onActivity(a->{assertFalse(a.recording());click(a,"Go to saved sessions");click(a,"Review session");});
            dialogClick("Close");
            assertTrue(store.preview(saved).contains("authenticated sample rows"));assertTrue(store.preview(saved).contains("Accelerometer"));
            scenario.onActivity(a->click(a,"Export JSONL"));
            dialogClick("Cancel");
            ByteArrayOutputStream data=new ByteArrayOutputStream();store.export(saved,data);
            String[] lines=data.toString("UTF-8").split("\\n");
            JSONObject first=new JSONObject(lines[0]),last=new JSONObject(lines[lines.length-1]);
            assertEquals(25,first.getInt("requestedHz"));
            assertEquals("summary",last.getString("kind"));assertTrue(last.getLong("sampleCount")>0);
        }finally{for(int i=0;SensorLabCapture.occupied()&&i<30;i++)Thread.sleep(200);for(File f:store.sessions())if(!before.contains(f))store.delete(f);}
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
            assertTrue(store.preview(files[0]).contains(count+" authenticated sample rows"));
            File partial=new File(fixture,SensorLabStore.id(files[0])+".partial");assertTrue(files[0].renameTo(partial));
            try(RandomAccessFile raf=new RandomAccessFile(partial,"rw")){raf.setLength(raf.length()-10);}
            String recovery=store.preview(partial);assertTrue(recovery.contains("Interrupted archive"));assertTrue(recovery.contains("Duration unavailable"));
        }finally{capture.stop("Fixture cleanup");done.await(15,TimeUnit.SECONDS);for(File f:store.sessions())store.delete(f);fixture.delete();}
    }
    private static void selectFixture(SensorLabActivity a,File f){
        try{
            java.lang.reflect.Field field=SensorLabActivity.class.getDeclaredField("selectedFile");
            field.setAccessible(true);field.set(a,f);
        }catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    @Test public void externalReturnCannotWriteWithAppLockButNormalPickerCan() throws Exception {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.content.SharedPreferences prefs=Prefs.prefs(c);
        boolean existed=prefs.contains("lock"), original=prefs.getBoolean("lock",false);
        File folder=java.nio.file.Files.createTempDirectory(c.getCacheDir().toPath(),"survey-picker-test").toFile();
        SensorLabStore store=new SensorLabStore(folder);
        File f=store.create();
        try(SensorArchive.Writer w=new SensorArchive.Writer(new FileOutputStream(f),SensorLabStore.key(true),SensorLabStore.id(f),SensorArchive.SESSION_LIMIT)){
            assertTrue(w.line("safe test session",false));assertTrue(w.line("safe test end",true));
        }
        final File source=store.complete(f), target=new File(folder,"chosen.jsonl");
        java.nio.file.Files.write(target.toPath(),new byte[]{42});
        Intent result=new Intent().setData(android.net.Uri.fromFile(target));
        try{
            prefs.edit().putBoolean("lock",false).commit();
            try(ActivityScenario<SensorLabActivity> scenario=ActivityScenario.launch(new Intent(c,SensorLabActivity.class))){
                scenario.onActivity(a->{
                    prefs.edit().putBoolean("lock",true).commit();selectFixture(a,source);
                    a.onActivityResult(72,android.app.Activity.RESULT_OK,result);
                    assertTrue(text(a.getWindow().getDecorView(),"Unlock Waylog").isShown());
                    assertFalse(text(a.getWindow().getDecorView(),"Start recording").isShown());
                });
            } // cancelling/destroying cannot consume the selected URI
            assertArrayEquals(new byte[]{42},java.nio.file.Files.readAllBytes(target.toPath()));
            prefs.edit().putBoolean("lock",false).commit();
            try(ActivityScenario<SensorLabActivity> scenario=ActivityScenario.launch(new Intent(c,SensorLabActivity.class))){
                scenario.onActivity(a->{selectFixture(a,source);a.onActivityResult(72,android.app.Activity.RESULT_OK,result);});
                long until=android.os.SystemClock.elapsedRealtime()+8000;
                String contents="";
                do{
                    contents=new String(java.nio.file.Files.readAllBytes(target.toPath()),java.nio.charset.StandardCharsets.UTF_8);
                    if(contents.equals("safe test session\nsafe test end\n"))break;
                    Thread.sleep(40);
                }while(android.os.SystemClock.elapsedRealtime()<until);
                assertEquals("safe test session\nsafe test end\n",contents);
            }
        }finally{
            if(existed)prefs.edit().putBoolean("lock",original).commit();else prefs.edit().remove("lock").commit();
            target.delete();source.delete();folder.delete();
        }
    }
}
