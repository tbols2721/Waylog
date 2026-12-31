package app.waylog.tracker;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ReferenceDeviceTest {
    private InputStream stream(String xml){return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));}
    @Test public void pickedDocumentPreviewThenUseDoesNotStartTracking() throws Exception {
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        var c=instrumentation.getTargetContext();
        var p=Prefs.prefs(c);var oldOffline=p.getBoolean("offline",false);
        p.edit().putBoolean("offline",true).commit();
        File fixture=File.createTempFile("synthetic-route",".gpx",c.getCacheDir());
        try{
            Files.write(fixture.toPath(),"<gpx><rte><rtept lat='0' lon='1'/><rtept lat='0' lon='1.01'/></rte></gpx>".getBytes(StandardCharsets.UTF_8));
            try(var scene=androidx.test.core.app.ActivityScenario.<MainActivity>launch(
                    new android.content.Intent(c,MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))){
                scene.onActivity(a->a.onActivityResult(ReferencePanel.PICK,android.app.Activity.RESULT_OK,
                        new android.content.Intent().setData(android.net.Uri.fromFile(fixture))));
                // Use the real visible sheet after the synthetic document-picker return.
                boolean tapped=false;
                for(int i=0;i<60 && !tapped;i++){
                    var root=instrumentation.getUiAutomation().getRootInActiveWindow();
                    if(root!=null) for(var n:root.findAccessibilityNodeInfosByText("Use reference")){
                        if(!"Use reference".contentEquals(n.getText()==null?"":n.getText())) continue;
                        while(n!=null && !n.isClickable()) n=n.getParent();
                        if(n!=null)tapped=n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
                        if(tapped)break;
                    }
                    if(!tapped)android.os.SystemClock.sleep(150);
                }
                assertTrue("Use reference confirmation control",tapped);
                instrumentation.waitForIdleSync();
                scene.onActivity(a->{
                    assertNotNull(a.app.guidance);assertEquals(Guide.Mode.REFERENCE,a.app.guidance.mode);
                    assertFalse(a.app.guidance.notifyDeviation);assertEquals(WaylogApp.Status.OFF,a.app.status);
                    assertFalse(a.screen.map.useDataConnection());a.field.clear();
                });
            }
        }finally{Files.deleteIfExists(fixture.toPath());p.edit().putBoolean("offline",oldOffline).commit();}
    }
    @Test public void queuedSaveCannotResurrectAnExplicitlyRemovedReference() throws Exception {
        var inst=InstrumentationRegistry.getInstrumentation();
        var c=inst.getTargetContext();var app=(WaylogApp)c.getApplicationContext();
        var d=new ReferenceFile(c.getNoBackupFilesDir());
        org.junit.Assume.assumeFalse(d.file.exists()); // disposable emulator only
        var route=ReferenceFile.points(java.util.Arrays.asList(new double[]{1,2},new double[]{1.1,2.1}));
        var gate=new java.util.concurrent.CountDownLatch(1);
        var p=Prefs.prefs(c);boolean offline=p.getBoolean("offline",false);
        p.edit().putBoolean("offline",true).commit();
        try(var activity=androidx.test.core.app.ActivityScenario.<MainActivity>launch(
                new android.content.Intent(c,MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))){
            var queued=app.exports.submit(()->{
                if(!gate.await(15,java.util.concurrent.TimeUnit.SECONDS))throw new IOException("timeout");
                d.save(route);return null;
            });
            activity.onActivity(a->a.field.routes.removeSaved());
            gate.countDown();queued.get(15,java.util.concurrent.TimeUnit.SECONDS);
            app.exports.submit(()->{}).get(15,java.util.concurrent.TimeUnit.SECONDS);
            assertFalse(d.file.exists());inst.waitForIdleSync();
        }finally{gate.countDown();Files.deleteIfExists(d.file.toPath());p.edit().putBoolean("offline",offline).commit();}
    }
    @Test public void readsUntimedRouteOutsideHistoryAndSurvivesReopen() throws Exception {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var tmp=Files.createTempDirectory(c.getCacheDir().toPath(),"ref-test").toFile();
        var saved=new ReferenceFile(tmp);
        var xml="<gpx xmlns='http://www.topografix.com/GPX/1/1'><rte><rtept lat='1' lon='2'/><rtept lat='1.1' lon='2.1'/></rte></gpx>";
        try{
            var path=ReferenceFile.points(SafeReferenceGpx.read(stream(xml)));
            assertEquals(2,path.size());assertEquals(0,path.get(1).time);
            assertFalse(path.get(0).connected);assertTrue(path.get(1).connected);
            saved.save(path);
            var guide=new Guide(Guide.Mode.REFERENCE,new ReferenceFile(tmp).read(),0);
            assertEquals(2,guide.path.size());assertFalse(guide.notifyDeviation);
            assertEquals(0,guide.reference.meters(1,2),1);
            for(String bad:new String[]{"<gpx><rte/></gpx>",
                    "<gpx><rte><rtept lat='91' lon='0'/></rte></gpx>",
                    xml.replace("</gpx>","<rte/></gpx>"),
                    "<!DOCTYPE gpx [<!ENTITY x 'dummy'>]>"+xml}){
                try{SafeReferenceGpx.read(stream(bad));fail("bad route accepted");}catch(Exception expected){}
            }
            assertEquals(2,saved.read().size());
        }finally{Files.deleteIfExists(saved.file.toPath());Files.delete(tmp.toPath());}
    }
}
