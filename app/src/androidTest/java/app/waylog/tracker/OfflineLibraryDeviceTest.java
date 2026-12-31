package app.waylog.tracker;

import android.content.Context;
import android.content.Intent;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.nio.file.*;
import org.osmdroid.mapsforge.MapsForgeTileProvider;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class OfflineLibraryDeviceTest {
    /** Mapsforge v3 empty one-tile file. No downloaded geography or network access. */
    private byte[] synthetic(int west) throws IOException {
        var bytes=new ByteArrayOutputStream();
        var out=new DataOutputStream(bytes);
        out.writeBytes("mapsforge binary OSM"); out.writeInt(72);
        out.writeInt(3);out.writeLong(101);out.writeLong(1300000000000L);
        out.writeInt(1000000);out.writeInt(west);out.writeInt(1001000);out.writeInt(west+1000);
        out.writeShort(256);out.writeByte(8);out.writeBytes("Mercator");out.writeByte(0);
        out.writeShort(0);out.writeShort(0);out.writeByte(1);
        out.writeByte(0);out.writeByte(0);out.writeByte(19);out.writeLong(96);out.writeLong(5);
        out.writeInt(0);out.writeByte(5);
        assertEquals(101,bytes.size());
        return bytes.toByteArray();
    }
    @Test public void importsSwitchesAndRemovesOnlyManagedCopyAndRejectsBadFiles() throws Exception {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        RegionLibrary library=new RegionLibrary(c.getFilesDir());
        var p=Prefs.prefs(c);
        String oldId=p.getString("activeOfflineRegion",null),style=p.getString("style",null);
        boolean offline=p.getBoolean("offline",false);
        File first=null,second=null;
        try {
            first=library.install(new ByteArrayInputStream(synthetic(1000000)));
            second=library.install(new ByteArrayInputStream(synthetic(2000000)));
            assertNotEquals(first,second);
            assertTrue(library.list().contains(first));assertTrue(library.list().contains(second));
            assertEquals(first,library.install(new ByteArrayInputStream(synthetic(1000000))));
            try {library.install(new ByteArrayInputStream(new byte[3])); fail("invalid map");}
            catch (IOException | RuntimeException expected) { }
            assertNull(library.get("../region.map"));
            assertFalse(library.remove("../region.map"));
            p.edit().putString("activeOfflineRegion",first.getName()).putString("style","Offline").putBoolean("offline",true).commit();
            String next=second.getName();
            try(var scenario=ActivityScenario.<MainActivity>launch(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
                scenario.onActivity(a->{
                    a.explore.applyLayers();
                    assertTrue(a.screen.map.getTileProvider() instanceof MapsForgeTileProvider);
                    var map=a.screen.map;
                    map.getController().setCenter(new org.osmdroid.util.GeoPoint(1.0005,1.0005));
                    map.getController().setZoom(22);
                    assertEquals(22,map.getZoomLevelDouble(),0);
                    assertEquals(android.view.View.VISIBLE,a.screen.zoomBadge.getVisibility());
                    assertFalse(map.useDataConnection());
                    assertTrue(map.getWidth()>0&&map.getHeight()>0);
                    var canvasBitmap=android.graphics.Bitmap.createBitmap(map.getWidth(),map.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
                    map.draw(new android.graphics.Canvas(canvasBitmap));
                    canvasBitmap.recycle();
                    var center=map.getMapCenter();
                    var system=org.osmdroid.views.MapView.getTileSystem();
                    long child=org.osmdroid.util.MapTileIndex.getTileIndex(22,
                            system.getTileXFromLongitude(center.getLongitude(),22),
                            system.getTileYFromLatitude(center.getLatitude(),22));
                    // The regional renderer may be asynchronous, but display-only
                    // children must never become a cache entry.
                    assertNull(map.getTileProvider().getTileCache().getMapTile(child));
                    map.getController().setZoom(19);
                    assertEquals(android.view.View.GONE,a.screen.zoomBadge.getVisibility());
                    Object before=a.screen.map.getTileProvider();
                    p.edit().putString("activeOfflineRegion",next).apply(); a.explore.applyLayers();
                    assertTrue(a.screen.map.getTileProvider() instanceof MapsForgeTileProvider);
                    assertNotSame(before,a.screen.map.getTileProvider());
                    assertFalse(a.screen.map.useDataConnection());
                    assertTrue(library.remove(next));
                    a.explore.applyLayers();
                    assertFalse(a.screen.map.useDataConnection());
                });
            }
            assertTrue(first.isFile());
            assertFalse(second.exists());
        } finally {
            p.edit().putString("activeOfflineRegion",oldId).putString("style",style).putBoolean("offline",offline).commit();
            if(first!=null) library.remove(first.getName());
            if(second!=null) library.remove(second.getName());
        }
    }
    @Test public void profileCaptureAndApplicationNeverStartRecordingOrChangePrivacy() {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var p=c.getSharedPreferences("test-profile",Context.MODE_PRIVATE);
        p.edit().clear().putString("places","unchanged").commit();
        try {
            RecordingProfiles.TRAVEL.apply(p);
            assertTrue(p.getBoolean("adaptive",false)); assertFalse(p.getBoolean("active",false));
            Prefs.setInterval(p,17); RecordingProfiles.WALK.capture(p); RecordingProfiles.DRIVE.apply(p);
            assertEquals(3,Prefs.fixedSeconds(p)); RecordingProfiles.WALK.apply(p);
            assertFalse(p.getBoolean("adaptive",true));
            assertEquals(17,Prefs.fixedSeconds(p)); assertEquals("unchanged",p.getString("places",""));
            assertFalse(p.contains("active")); assertFalse(p.contains("resume"));
        } finally {p.edit().clear().commit();}
    }
}
