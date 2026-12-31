package app.waylog.tracker;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.util.MapTileIndex;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class CloseupMapDeviceTest {
    @Test public void cropsCorrectParentAndDoesNotRequestUnsupportedChildTiles() {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Bitmap original=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888);
        for(int y=0;y<8;y++) for(int x=0;x<8;x++)
            original.setPixel(x,y,y<4?(x<4?Color.RED:Color.GREEN):(x<4?Color.BLUE:Color.YELLOW));
        var source=TileSourceFactory.MAPNIK;
        assertEquals(19,CloseupTiles.nativeMax(source));
        List<Long> requests=new ArrayList<>();
        BitmapDrawable nativeTile=new BitmapDrawable(context.getResources(),original);
        var wanted=MapTileIndex.getTileIndex(19,100,200);
        Drawable child=CloseupTiles.tile(source,MapTileIndex.getTileIndex(22,806,1606),i->{
            requests.add(i);
            return nativeTile;
        });
        assertEquals(java.util.Collections.singletonList(wanted),requests);
        assertNotSame(nativeTile,child);
        var screenshot=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888);
        child.setBounds(0,0,32,32);
        child.draw(new Canvas(screenshot));
        assertEquals(Color.YELLOW,screenshot.getPixel(16,16));
        assertEquals(19,source.getMaximumZoomLevel());
        assertNull(CloseupTiles.tile(source,MapTileIndex.getTileIndex(23,1606,3206),i->{
            fail("Beyond display limit must not request a tile");
            return null;
        }));
        screenshot.recycle();
        original.recycle();
    }

    /** The app's real map and layer handlers; a deterministic native tile source,
     * not a web server or a request for real geography. */
    private static final class SpyProvider extends CloseupTileProvider {
        final List<Long> requested=new ArrayList<>();
        SpyProvider(Context c) { super(c); }
        @Override Drawable nativeTile(long index) {
            assertTrue("Unsupported native request "+MapTileIndex.getZoom(index),
                    MapTileIndex.getZoom(index)<=CloseupTiles.nativeMax(getTileSource()));
            requested.add(index);
            return new ColorDrawable(Color.MAGENTA);
        }
    }

    @Test public void mapButtonsLayerSwitchAndCachedModeKeepProjectionAndNativeLimits() throws Exception {
        var inst=InstrumentationRegistry.getInstrumentation();
        Context c=inst.getTargetContext();
        var prefs=Prefs.prefs(c);
        String oldStyle=prefs.getString("style",null);
        boolean oldOffline=prefs.getBoolean("offline",false);
        prefs.edit().putString("style","Streets").putBoolean("offline",true).commit();
        try(var scene=ActivityScenario.<MainActivity>launch(new Intent(c,MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
            ((WaylogApp)c.getApplicationContext()).analytics.submit(()->{}).get(15,TimeUnit.SECONDS);
            inst.waitForIdleSync();
            scene.onActivity(a->{
                a.browseMap();
                var m=a.screen.map;
                m.setTileProvider(new SpyProvider(a));
                a.explore.applyLayers();
                m.getController().setCenter(new GeoPoint(1.0005,1.0005));
                m.getController().setZoom(19);
                assertEquals(22,m.getMaxZoomLevel(),0);
                assertEquals(View.GONE,a.screen.zoomBadge.getVisibility());
                assertFalse(m.useDataConnection());
            });
            for(int z=20;z<=22;z++){
                scene.onActivity(a->click(a,"Zoom in"));
                awaitZoom(scene,z);
            }
            scene.onActivity(a->{
                var m=a.screen.map;
                assertEquals(View.VISIBLE,a.screen.zoomBadge.getVisibility());
                assertFalse(m.canZoomIn());
                assertEquals(WaylogApp.Status.OFF,a.app.status);
                assertEquals(19,m.getTileProvider().getTileSource().getMaximumZoomLevel());
                assertNativeDraw(m,19);
                // Eightfold enlargement affects both map and route projection.
                double hi=m.getProjection().getWorldMapSize();
                m.getController().setZoom(19);
                assertEquals(8,hi/m.getProjection().getWorldMapSize(),1e-8);
                m.getController().setZoom(22);
                GeoPoint center=new GeoPoint(m.getMapCenter().getLatitude(),m.getMapCenter().getLongitude());
                Point p=m.getProjection().toPixels(center,null);
                var geo=m.getProjection().fromPixels(p.x,p.y);
                assertEquals(center.getLatitude(),geo.getLatitude(),0.00001);
                assertEquals(center.getLongitude(),geo.getLongitude(),0.00001);
                prefs.edit().putString("style","Monochrome").apply();
                a.explore.applyLayers();
                assertEquals(22,m.getZoomLevelDouble(),0);
                assertEquals(View.VISIBLE,a.screen.zoomBadge.getVisibility());
                assertNativeDraw(m,19);
                prefs.edit().putString("style","Satellite").apply();
                a.explore.applyLayers();
                assertEquals(17,m.getMaxZoomLevel(),0);
                assertEquals(17,m.getZoomLevelDouble(),0);
                assertEquals(14,m.getTileProvider().getTileSource().getMaximumZoomLevel());
                assertFalse(m.useDataConnection());
                assertFalse(((org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase)
                        m.getTileProvider().getTileSource()).getTileSourcePolicy().acceptsPreventive());
                assertNativeDraw(m,14);
            });
            scene.onActivity(a->click(a,"Zoom out"));
            awaitZoom(scene,16);
            scene.onActivity(a->{
                var m=a.screen.map;
                assertEquals(View.VISIBLE,a.screen.zoomBadge.getVisibility());
                prefs.edit().putString("style","Streets").apply();
                a.explore.applyLayers();
                assertEquals(22,m.getMaxZoomLevel(),0);
                assertEquals(View.GONE,a.screen.zoomBadge.getVisibility());
                assertEquals(16,m.getZoomLevelDouble(),0);
                assertFalse(m.useDataConnection());
            });
        }finally{
            prefs.edit().putString("style",oldStyle).putBoolean("offline",oldOffline).commit();
        }
    }

    private static void click(MainActivity a,String description) {
        // The app hides these controls on short displays in favor of pinch.
        // Exercise their actual callbacks even on CI's compact screen.
        View control=findControl(a.screen.root,description);
        assertNotNull(description,control);
        assertTrue(control.performClick());
    }

    private static View findControl(View view,String description) {
        if(description.equals(view.getContentDescription())) return view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                View child=findControl(group.getChildAt(i),description);
                if(child!=null)return child;
            }
        }
        return null;
    }

    private static void awaitZoom(ActivityScenario<MainActivity> scene,double expected) {
        double[] zoom={-1};
        for(int tries=0;tries<50;tries++){
            scene.onActivity(a->zoom[0]=a.screen.map.getZoomLevelDouble());
            if(Math.abs(expected-zoom[0])<1e-6)return;
            android.os.SystemClock.sleep(100);
        }
        assertEquals(expected,zoom[0],1e-6);
    }

    private static void assertNativeDraw(org.osmdroid.views.MapView map,int cap) {
        SpyProvider spy=(SpyProvider)map.getTileProvider();
        spy.requested.clear();
        assertTrue(map.getWidth()>0 && map.getHeight()>0);
        Bitmap bitmap=Bitmap.createBitmap(map.getWidth(),map.getHeight(),Bitmap.Config.ARGB_8888);
        map.draw(new Canvas(bitmap));
        assertFalse("The real map must draw from native tiles",spy.requested.isEmpty());
        for(long request:spy.requested) assertEquals(cap,MapTileIndex.getZoom(request));
        bitmap.recycle();
    }
}
