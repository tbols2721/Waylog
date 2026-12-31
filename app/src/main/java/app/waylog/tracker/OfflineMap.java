package app.waylog.tracker;

import android.content.Intent;
import android.net.Uri;
import android.app.AlertDialog;
import android.database.Cursor;
import android.provider.OpenableColumns;
import java.util.List;
import org.osmdroid.mapsforge.MapsForgeTileProvider;
import org.osmdroid.mapsforge.MapsForgeTileSource;
import org.osmdroid.tileprovider.MapTileProviderBasic;
import org.osmdroid.views.MapView;
import java.io.*;


final class OfflineMap {
    static final int PICK=63;
    private final MainActivity a;
    private final RegionLibrary regions;
    private String rendered;
    private String id() { return Prefs.prefs(a).getString("activeOfflineRegion","region.map"); }
    private String label(File f) { return Prefs.prefs(a).getString("regionLabel."+f.getName(), f.getName().equals("region.map")?"Previously installed region":"Saved region"); }
    OfflineMap(MainActivity a) {
        this.a=a;
        regions=new RegionLibrary(a.getFilesDir());
    }
    void options() {
        Ui.Sheet s=a.ui.new Sheet("Offline streets");
        s.line("Download a regional .map file from Mapsforge using your browser. Select that file below to keep a copy on this phone. Keep up to 32 regions and switch between them. Only one is shown at a time. No tile downloads.",false);
        s.option("Download a region","Mapsforge · OpenStreetMap vector maps",0,false,()->{
            try { a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://download.mapsforge.org/maps/v5/"))); }
            catch (android.content.ActivityNotFoundException e) { a.app.message("Open download.mapsforge.org/maps/v5 in a browser."); }
        });
        s.option("Install .map file","Choose a downloaded region",0,false,()->{
            try { a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE),PICK); }
            catch (android.content.ActivityNotFoundException e) { a.app.message("Enable the Files app."); }
        });
        List<File> installed=regions.list();
        long total=0;
        for(File f:installed) total+=f.length();
        s.line(installed.size()+" saved · "+android.text.format.Formatter.formatFileSize(a,total)+" used",true);
        for(File f:installed) s.option(label(f),android.text.format.Formatter.formatFileSize(a,f.length()),
                0,f.getName().equals(id()) && "Offline".equals(Prefs.prefs(a).getString("style","")),()->manage(f));
        s.show();
    }
    private void manage(File f) {
        Ui.Sheet s=a.ui.new Sheet(label(f),this::options);
        s.option("Show this region","Switch the base map without going online",0,false,()->activate(f));
        s.option("Remove this region","Delete only Waylog’s local copy",0,false,()->{
            AlertDialog confirm=new AlertDialog.Builder(a).setTitle("Remove this region?")
                    .setMessage("The original document and other saved regions will not change.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{
                        a.app.exports.execute(()->{
                            boolean removed=regions.remove(f.getName());
                            a.app.main.post(()->{
                                if(!removed){a.app.message("Unable to remove region.");return;}
                                var e=Prefs.prefs(a).edit().remove("regionLabel."+f.getName());
                                if(f.getName().equals(id()))e.putString("activeOfflineRegion","");
                                e.apply();
                                if(a.guard.visible()){a.explore.applyLayers();options();}
                            });
                        });
                    }).create();
            if(a.guard.show(confirm)) confirm.show();
        });
        s.show();
    }
    private String documentName(Uri uri) {
        try(Cursor c=a.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
            if(c!=null && c.moveToFirst() && !c.isNull(0)) {
                String raw=c.getString(0);
                String name=raw.substring(0,Math.min(120,raw.length())).replaceAll("[\\p{C}/\\\\]"," ").trim();
                if(!name.isEmpty()) return name;
            }
        } catch(RuntimeException ignored) { }
        return "Saved region";
    }
    void install(Uri file) {
        a.app.message("Checking region…");
        a.app.exports.execute(()->{
            try (InputStream in=a.getContentResolver().openInputStream(file)) {
                if(in==null) throw new IOException();
                File map=regions.install(in);
                Prefs.prefs(a).edit().putString("regionLabel."+map.getName(),documentName(file)).apply();
                a.app.main.post(()->{if (a.guard.visible()) activate(map);});
            } catch (Exception e) {
                a.app.main.post(()->a.app.message("Could not install region. Use a valid Mapsforge file under 2 GiB, keep 64 MiB free and at most 32 regions."));
            }
        });
    }
    private void activate(File map) {
        if(regions.get(map.getName())==null) { a.app.message("Region no longer available."); return; }
        Prefs.prefs(a).edit().putString("style","Offline").putString("activeOfflineRegion",map.getName()).apply();
        a.explore.applyLayers();
        if (a.screen.map.getTileProvider() instanceof MapsForgeTileProvider) {
            MapsForgeTileSource src=(MapsForgeTileSource)a.screen.map.getTileProvider().getTileSource();
            a.screen.map.post(()->a.screen.map.zoomToBoundingBox(src.getBoundsOsmdroid(),false,30));
        }
    }
    boolean apply(boolean wanted) {
        MapView view=a.screen.map;
        boolean active=view.getTileProvider() instanceof MapsForgeTileProvider;
        File map=wanted?regions.get(id()):null;
        if (map!=null) {
            try {
                if (!active || !map.getName().equals(rendered)) {
                    MapsForgeTileSource.createInstance(a.app);
                    MapsForgeTileSource src=MapsForgeTileSource.createFromFiles(new File[]{map},null,"waylog-region-"+map.getName());
                    if (src==null) throw new IllegalStateException();
                    view.setTileProvider(new RegionTileProvider(a,src));
                    rendered=map.getName();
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
