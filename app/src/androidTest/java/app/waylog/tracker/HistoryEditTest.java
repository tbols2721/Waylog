package app.waylog.tracker;

import android.content.Context;
import android.location.Location;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class HistoryEditTest {
    private static final String DB="history-edit-test.db";
    private static final long START=1800000000000L;
    private Context context;
    private TrackStore store;
    private static final String HEAD="time_utc,latitude,longitude\n";
    @Before public void init(){
        context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(DB);store=new TrackStore(context,DB);
    }
    @After public void end(){store.close();context.deleteDatabase(DB);}
    private static ByteArrayInputStream input(String s){return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));}
    private static String time(long t){return java.time.Instant.ofEpochMilli(t).toString();}
    private static String row(long t,double lat,double lon){return time(t)+","+lat+","+lon+"\n";}
    private ExternalImport.Parsed csv(String rows) throws Exception{return ExternalImport.parse(input(HEAD+rows),ExternalImport.Format.CSV);}
    private long count(){return store.load(TimeRange.preset(TimeRange.Kind.ALL),null).fixes.size();}
    private void save(long session,long t,double lat,double lon){
        Location l=new Location("synthetic");l.setTime(t);l.setLatitude(lat);l.setLongitude(lon);store.save(session,l);
    }
    private long merge(ExternalImport.Parsed p) throws Exception{return HistoryEdit.merge(store,p,HistoryEdit.preview(store,p)).batch();}
    @Test public void previewDoesNotWriteAndUndoKeepsDuplicates() throws Exception{
        save(99,START,40,-90);
        var a=csv(row(START,40,-90)+row(START+5000,40.0001,-90)+row(START+10000,40.0002,-90));
        var preview=HistoryEdit.preview(store,a);
        assertEquals(1,count());assertEquals(2,preview.added());assertEquals(1,preview.duplicates());
        long first=HistoryEdit.merge(store,a,preview).batch();assertEquals(3,count());
        var b=csv(row(START+5000,40.0001,-90)+row(START+15000,40.0003,-90));
        long second=merge(b);assertEquals(4,count());
        var undo=HistoryEdit.previewDelete(store,null,null,first);
        assertEquals(1,undo.count());assertEquals(1,HistoryEdit.delete(store,undo));assertEquals(3,count());
        assertEquals(1,HistoryEdit.delete(store,HistoryEdit.previewDelete(store,null,null,second)));assertEquals(2,count());
        assertEquals(99,store.load(TimeRange.preset(TimeRange.Kind.ALL),null).fixes.get(0).session);
        assertEquals(0,HistoryEdit.batches(store).size());
    }
    @Test public void repeatedImportAndUndoPreserveExistingMileageLabels() throws Exception{
        var prefs=context.getSharedPreferences("history-edit-tags",Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
        try{
            save(99,START,40,-90);
            save(99,START+1000,40.0001,-90);
            save(100,START+20000,41,-90);
            save(100,START+21000,41.0001,-90);
            Track pre=store.load(TimeRange.preset(TimeRange.Kind.ALL),null);
            Journey.Leg existingLeg=new Journey.Leg(pre.fixes.get(0),false);existingLeg.add(pre.fixes.get(1));
            Journey.Leg unaffectedLeg=new Journey.Leg(pre.fixes.get(2),false);unaffectedLeg.add(pre.fixes.get(3));
            // Exercise the actual Mileage Inbox save path, not a guessed key.
            MileageInbox.saveReview(prefs,existingLeg,"Business","Synthetic delivery","Vehicle A");
            MileageInbox.saveReview(prefs,unaffectedLeg,"Personal","Synthetic errands","Vehicle B");
            String existing=existingLeg.key(),unaffected=unaffectedLeg.key();
            var parsed=csv(row(START,40,-90)+row(START+5000,40.0001,-90)+row(START+10000,40.0002,-90));
            long first=merge(parsed);
            var repeated=HistoryEdit.preview(store,parsed);
            assertEquals(0,repeated.added());assertEquals(3,repeated.duplicates());
            assertEquals(0,HistoryEdit.merge(store,parsed,repeated).batch());
            assertEquals(2,HistoryEdit.previewDelete(store,null,null,first).count());
            Track importedRows=store.load(TimeRange.custom(START+5000,START+10001),null);
            Journey.Leg importedLeg=new Journey.Leg(importedRows.fixes.get(0),false);importedLeg.add(importedRows.fixes.get(1));
            String imported=importedLeg.key(),note=Journal.key(importedLeg,"note");
            MileageInbox.saveReview(prefs,importedLeg,"Business","Temporary label","Vehicle C");
            prefs.edit().putString(note,"Private synthetic note").commit();
            HistoryEdit.delete(store,HistoryEdit.previewDelete(store,null,null,first),prefs);
            assertEquals(4,count());
            // Simulate process death after the database transaction but before
            // metadata cleanup; the pending key survives database reopen.
            store.close();store=new TrackStore(context,DB);
            assertTrue(HistoryEdit.drainMetadata(store,prefs));
            assertFalse(prefs.contains(imported));assertFalse(prefs.contains(note));
            assertFalse(prefs.contains(MileageInbox.vehicleKey(importedLeg)));
            assertFalse(prefs.contains(MileageInbox.detailKey(importedLeg)));
            assertEquals("Business",prefs.getString(existing,""));assertEquals("Personal",prefs.getString(unaffected,""));
            assertEquals("Vehicle A",prefs.getString(MileageInbox.vehicleKey(existingLeg),""));
            assertEquals("Synthetic errands",prefs.getString(MileageInbox.detailKey(unaffectedLeg),""));
            long again=merge(parsed);
            assertFalse(prefs.contains(imported)); // no stale label on reimport
            HistoryEdit.delete(store,HistoryEdit.previewDelete(store,null,null,again),prefs);
            HistoryEdit.drainMetadata(store,prefs);
            HistoryEdit.delete(store,HistoryEdit.previewDelete(store,TimeRange.custom(START,START+1),99L,null),prefs);
            HistoryEdit.drainMetadata(store,prefs);
            assertFalse(prefs.contains(existing));assertFalse(prefs.contains(MileageInbox.vehicleKey(existingLeg)));
            assertFalse(prefs.contains(MileageInbox.detailKey(existingLeg)));
            assertEquals("Personal",prefs.getString(unaffected,""));
            assertEquals("Vehicle B",prefs.getString(MileageInbox.vehicleKey(unaffectedLeg),""));
        }finally{prefs.edit().clear().commit();}
    }
    @Test public void legacyJsonDuplicateProtectsOwnedRow() throws Exception{
        var p=csv(row(START,40,-90));
        long id=merge(p);
        String json="{\"schemaVersion\":1,\"pointCount\":1,\"points\":[{\"sessionId\":"+START+
                ",\"timestampMs\":"+START+",\"latitude\":40,\"longitude\":-90}]}";
        assertEquals(0,Exchange.merge(store,new StringReader(json)));
        assertEquals(0,HistoryEdit.previewDelete(store,null,null,id).count());
        assertEquals(1,count());
    }
    @Test public void stalePreviewCannotDeleteOrImport() throws Exception{
        save(1,START,1,1);
        var range=TimeRange.custom(START,START+10000);
        var d=HistoryEdit.previewDelete(store,range,null,null);
        var p=csv(row(START+2000,2,2));var i=HistoryEdit.preview(store,p);
        save(1,START+5000,1,1);
        try{HistoryEdit.delete(store,d);fail();}catch(IOException expected){}
        try{HistoryEdit.merge(store,p,i);fail();}catch(IOException expected){}
        assertEquals(2,count());
    }
    @Test public void tripDeletionScopesSessionAndPreservesGap() throws Exception{
        save(1,START,1,1);save(1,START+5000,1,1.0001);save(1,START+10000,1,1.0002);
        save(2,START+5000,2,2);
        var range=TimeRange.custom(START+5000,START+5001);
        var p=HistoryEdit.previewDelete(store,range,1L,null);
        assertEquals(1,p.count());assertEquals(1,HistoryEdit.delete(store,p));
        Track route=store.load(TimeRange.preset(TimeRange.Kind.ALL),null);
        assertEquals(3,route.fixes.size());
        assertEquals(2,route.fixes.get(1).session);assertTrue(route.fixes.get(2).breakBefore);
    }
    @Test public void dateDeleteHalfOpen() throws Exception{
        save(1,START,1,1);save(1,START+5000,1,1);save(1,START+10000,1,1);
        var p=HistoryEdit.previewDelete(store,TimeRange.custom(START,START+10000),null,null);
        assertEquals(2,p.count());HistoryEdit.delete(store,p);assertEquals(1,count());
        assertEquals(START+10000,store.load(TimeRange.preset(TimeRange.Kind.ALL),null).fixes.get(0).time);
    }
    @Test public void gpxRealTimesSegmentsAndKmlTrack() throws Exception{
        String gpx="<gpx xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><trkseg>"+
                "<trkpt lat=\"1\" lon=\"2\"><ele>12</ele><time>"+time(START)+"</time></trkpt>"+
                "<trkpt lat=\"1.001\" lon=\"2\"><time>"+time(START+5000)+"</time></trkpt></trkseg>"+
                "<trkseg><trkpt lat=\"3\" lon=\"4\"><time>"+time(START+10000)+"</time></trkpt></trkseg></trk></gpx>";
        var p=ExternalImport.parse(input(gpx),ExternalImport.Format.GPX);
        assertEquals(3,p.points().size());assertEquals(12,p.points().get(0).altitude(),0);
        assertFalse(p.points().get(1).split());assertTrue(p.points().get(2).split());
        assertEquals(START+10000,p.points().get(2).time());
        String kml="<kml xmlns=\"http://www.opengis.net/kml/2.2\" xmlns:gx=\"http://www.google.com/kml/ext/2.2\"><Placemark><gx:Track>"+
                "<when>"+time(START)+"</when><when>"+time(START+5000)+"</when>"+
                "<gx:coord>2 1 12</gx:coord><gx:coord>2 1.001 13</gx:coord></gx:Track></Placemark></kml>";
        var k=ExternalImport.parse(input(kml),ExternalImport.Format.KML);
        assertEquals(2,k.points().size());assertEquals(1.001,k.points().get(1).lat(),0);
        ByteArrayOutputStream zipped=new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(zipped)){z.putNextEntry(new ZipEntry("doc.kml"));z.write(kml.getBytes(StandardCharsets.UTF_8));z.closeEntry();}
        assertEquals(k.points(),ExternalImport.parse(new ByteArrayInputStream(zipped.toByteArray()),ExternalImport.Format.KML).points());
    }
    @Test public void csvRoundTripMetrics() throws Exception{
        Location location=new Location("synthetic");location.setTime(START);location.setLatitude(1.25);location.setLongitude(-2.5);
        location.setAltitude(125);location.setAccuracy(4);location.setSpeed(3);location.setBearing(25);
        store.save(7,location,12,true);
        StringWriter out=new StringWriter();
        Exchange.write(store,TimeRange.preset(TimeRange.Kind.ALL),out,Exchange.Format.CSV,List.of(),null);
        var parsed=ExternalImport.parse(input(out.toString()),ExternalImport.Format.CSV);
        var p=parsed.points().get(0);assertEquals(7,p.session());assertEquals(START,p.time());assertEquals(125,p.altitude(),0);
        assertEquals(4,p.accuracy(),0);assertEquals(3,p.speed(),0);assertEquals(25,p.bearing(),0);assertEquals(12,(int)p.interval());
        assertEquals(1,HistoryEdit.preview(store,parsed).duplicates());
    }
    @Test public void rejectDtdUntimedBadCoordinatesAndTraversal() throws Exception{
        String[] invalid={
                "<!DOCTYPE gpx [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><gpx>&x;</gpx>",
                "<gpx><trk><trkseg><trkpt lat=\"1\" lon=\"2\"/></trkseg></trk></gpx>",
                "<gpx><trk><trkseg><trkpt lat=\"nan\" lon=\"2\"><time>"+time(START)+"</time></trkpt></trkseg></trk></gpx>"};
        for(String s:invalid){try{ExternalImport.parse(input(s),ExternalImport.Format.GPX);fail();}catch(Exception expected){}}
        try{csv(row(START,1,181));fail();}catch(IOException expected){}
        ByteArrayOutputStream zipped=new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(zipped)){z.putNextEntry(new ZipEntry("../doc.kml"));z.write("bad".getBytes());z.closeEntry();}
        try{ExternalImport.parse(new ByteArrayInputStream(zipped.toByteArray()),ExternalImport.Format.KML);fail();}catch(IOException expected){}
        assertEquals(0,count());
    }
    @Test public void referenceImportDoesNotCreateHistory() throws Exception{
        var points=SafeReferenceGpx.read(input("<gpx><rte><rtept lat=\"1\" lon=\"2\"/><rtept lat=\"3\" lon=\"4\"/></rte></gpx>"));
        assertEquals(2,points.size());assertEquals(3,points.get(1)[0],0);assertEquals(0,count());
        try{SafeReferenceGpx.read(input("<gpx><rte><rtept lat=\"1\" lon=\"2\"/></rte><rte><rtept lat=\"1\" lon=\"2\"/></rte></gpx>"));fail();}catch(IOException expected){}
    }
}
