package app.waylog.tracker;

import android.content.Intent;
import android.net.Uri;
import org.mapsforge.map.reader.MapFile;
import org.osmdroid.mapsforge.MapsForgeTileProvider;
import org.osmdroid.mapsforge.MapsForgeTileSource;
import org.osmdroid.tileprovider.MapTileProviderBasic;
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver;
import org.osmdroid.views.MapView;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

final class OfflineMap {
    static final int PICK=63;
    private final MainActivity a;
    private final File map;
    private long revision;
    OfflineMap(MainActivity a) {
        this.a=a;
        map=new File(a.getFilesDir(),"region.map");
    }
    void options() {
        Ui.Sheet s=a.ui.new Sheet("Offline streets");
        s.line("Download a regional .map file from Mapsforge using your browser. Select that file below to keep a copy on this phone. A new region replaces the old one.",false);
        s.option("Download a region","Mapsforge · OpenStreetMap vector maps",0,false,()->{
            try { a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://download.mapsforge.org/maps/v5/"))); }
            catch (android.content.ActivityNotFoundException e) { a.app.message("Open download.mapsforge.org/maps/v5 in a browser."); }
        });
        s.option("Install .map file","Choose a downloaded region",0,false,()->{
            try { a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE),PICK); }
            catch (android.content.ActivityNotFoundException e) { a.app.message("Enable the Files app."); }
        });
        if (map.exists()) {
            s.option("Use saved region",android.text.format.Formatter.formatFileSize(a,map.length()),0,false,this::activate);
            s.option("Remove saved region",null,0,false,()->{
                Prefs.prefs(a).edit().putString("style","Streets").apply();
                a.explore.applyLayers();
                if (!map.delete()) a.app.message("Unable to remove map.");
            });
        }
        s.show();
    }
    void install(Uri file) {
        a.app.message("Checking region…");
        a.app.exports.execute(()->{
            File tmp=new File(a.getFilesDir(),"region.tmp");
            try {
                try (InputStream in=a.getContentResolver().openInputStream(file)) {
                    if (in==null) throw new IOException();
                    Files.copy(in,tmp.toPath(),StandardCopyOption.REPLACE_EXISTING);
                }
                MapFile check=new MapFile(tmp);
                try { check.getMapFileInfo(); } finally { check.close(); }
                Files.move(tmp.toPath(),map.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
                a.app.main.post(()->{if (a.guard.visible()) { revision=-1;activate(); }});
            } catch (Exception e) {
                a.app.main.post(()->a.app.message("Choose a valid Mapsforge .map file and check free space."));
            } finally { tmp.delete(); }
        });
    }
    private void activate() {
        Prefs.prefs(a).edit().putString("style","Offline").apply();
        a.explore.applyLayers();
        if (a.screen.map.getTileProvider() instanceof MapsForgeTileProvider) {
            MapsForgeTileSource src=(MapsForgeTileSource)a.screen.map.getTileProvider().getTileSource();
            a.screen.map.post(()->a.screen.map.zoomToBoundingBox(src.getBoundsOsmdroid(),false,30));
        }
    }
    boolean apply(boolean wanted) {
        MapView view=a.screen.map;
        boolean active=view.getTileProvider() instanceof MapsForgeTileProvider;
        if (wanted && map.isFile()) {
            try {
                if (!active || revision!=map.lastModified()) {
                    MapsForgeTileSource.createInstance(a.app);
                    MapsForgeTileSource src=MapsForgeTileSource.createFromFiles(new File[]{map});
                    if (src==null) throw new IllegalStateException();
                    view.setTileProvider(new MapsForgeTileProvider(new SimpleRegisterReceiver(a),src,null));
                    revision=map.lastModified();
                }
                view.setUseDataConnection(false);
                view.setMaxZoomLevel(19.0);
                a.screen.attribution.setText("© OpenStreetMap contributors · Offline");
                return true;
            } catch (RuntimeException e) {
                a.app.message("Region unavailable. Install another offline map.");
            }
        }
        if (active) view.setTileProvider(new MapTileProviderBasic(a));
        return false;
    }
}
