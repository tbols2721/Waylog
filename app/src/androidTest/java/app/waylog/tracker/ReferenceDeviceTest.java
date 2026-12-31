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
