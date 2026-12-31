package app.waylog.tracker;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import java.io.InputStream;
import java.time.Instant;
import java.util.Locale;

/** Standalone local history workflow. Confirmation applies to a precise preview;
 * the database rejects stale previews instead of widening their scope. */
final class HistoryPanel {
    private static final int GPX=56,KML=57,CSV=58;
    private final MainActivity a;
    private final WaylogApp app;
    HistoryPanel(MainActivity a){this.a=a;app=a.app;}
    void options(){
        Ui.Sheet s=a.ui.new Sheet("Import route files");
        s.line("History needs real GPS timestamps. These files stay on this device. Untimed routes cannot be added to recording history.",false);
        s.option("GPX","Timed track segments",0,false,()->pick(GPX));
        s.option("KML / KMZ","Timed gx:Track or timestamped Points",0,false,()->pick(KML));
        s.option("CSV","Waylog point CSV or time_utc,latitude,longitude",0,false,()->pick(CSV));
        s.show();
    }
    private boolean ready(){
        if(app.status!=WaylogApp.Status.OFF||app.exporting){app.message("Stop tracking and finish any file operation first.");return false;}
        return a.guard.visible();
    }
    private void busy(boolean value){
        app.exporting=value;
        if(app.observer!=null)app.observer.onStateChanged();
    }
    private void pick(int code){
        if(!ready())return;
        try{a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),code);}
        catch(ActivityNotFoundException e){app.message("Enable the Files app to continue.");}
    }
    boolean result(int code,Uri uri){
        if(code!=GPX&&code!=KML&&code!=CSV)return false;
        if(!ready())return true;
        busy(true);
        app.exports.execute(()->{
            try(InputStream in=app.getContentResolver().openInputStream(uri)){
                ExternalImport.Parsed parsed=ExternalImport.parse(in,code==GPX?ExternalImport.Format.GPX:code==KML?ExternalImport.Format.KML:ExternalImport.Format.CSV);
                HistoryEdit.ImportPreview preview=HistoryEdit.preview(app.store,parsed);
                app.main.post(()->{busy(false);if(a.guard.visible())confirmImport(parsed,preview);});
            }catch(Exception e){app.main.post(()->{busy(false);app.message("Could not preview the route. Check format, timestamps and file size.");});}
        });
        return true;
    }
    private static String number(long n){return String.format(Locale.getDefault(),"%,d",n);}
    private static String utc(long ms){return Instant.ofEpochMilli(ms).toString();}
    private void confirmImport(ExternalImport.Parsed parsed,HistoryEdit.ImportPreview p){
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Import preview · "+parsed.format())
                .setMessage("UTC "+utc(parsed.from())+" through "+utc(parsed.through())+"\n\n"+
                        number(p.added())+" new GPS points · "+number(p.duplicates())+" duplicates skipped. "+
                        "Duplicates retain the existing row. Repeating the same file leaves prior undo ownership unchanged; a different import of a matching point makes it shared. "+
                        "New points remain local. Shared exports still apply private zones.")
                .setNegativeButton("Cancel",null).setPositiveButton("Import", (dialog,which)->{
                    if(!ready())return;busy(true);
                    app.exports.execute(()->{
                        try {
                            if(!HistoryEdit.drainMetadata(app.store,Prefs.prefs(app)))throw new java.io.IOException();
                            HistoryEdit.ImportResult r=HistoryEdit.merge(app.store,parsed,p);
                            app.main.post(()->{busy(false);app.message("Added "+number(r.added())+" GPS points");refresh();});
                        }catch(Exception e){app.main.post(()->{busy(false);app.message("Import not applied. Reopen preview and try again.");});}
                    });
                }).create();
        if(a.guard.show(d))d.show();
    }
    void batches(){
        if(!ready())return;busy(true);
        app.exports.execute(()->{
            try{
                var batches=HistoryEdit.batches(app.store);
                app.main.post(()->{
                    busy(false);if(!a.guard.visible())return;
                    Ui.Sheet s=a.ui.new Sheet("Import history");
                    s.line("Undo deletes only surviving points exclusively added by the selected batch. Duplicate/shared points, saved places and previous exports remain.",false);
                    if(batches.isEmpty())s.line("No supported route-file import batches yet.",false);
                    for(HistoryEdit.Batch b:batches){
                        s.option(b.format()+" · "+a.screen.format(b.created(),"MMM d, yyyy"),
                                number(b.added())+" added · "+number(b.undoable())+" undoable · "+a.screen.time(b.created(),true),
                                0,false,()->preview(null,null,b.id(),"Undo this import"));
                    }
                    s.show();
                });
            }catch(RuntimeException e){app.main.post(()->{busy(false);app.message("Unable to read import history.");});}
        });
    }
    void deleteDates(){
        if(!ready())return;
        new RangePicker(a.ui,a.screen,range->preview(range,null,null,"Delete selected period"),"Preview deletion").custom(a.range);
    }
    void deleteTrip(Journey.Leg leg,boolean sharedStart,boolean sharedEnd){
        if(!ready())return;
        if(leg.start.session!=leg.end.session){app.message("Choose a single recording segment.");return;}
        long from=leg.start.time+(sharedStart?1:0),until=leg.end.time+(sharedEnd?0:1);
        if(from>=until){app.message("No exclusive GPS points in this trip.");return;}
        preview(TimeRange.custom(from,until),leg.start.session,null,"Delete trip GPS points");
    }
    private void preview(TimeRange range,Long session,Long batch,String title){
        if(!ready())return;busy(true);
        app.exports.execute(()->{
            try {
                HistoryEdit.DeletePreview p=HistoryEdit.previewDelete(app.store,range,session,batch);
                app.main.post(()->{
                    busy(false);if(!a.guard.visible())return;
                    if(p.count()==0){app.message("No matching GPS points to delete.");return;}
                    String scope=range==null?"Only exclusively owned points in this import batch.":
                            a.screen.format(range.start,"MMM d, yyyy HH:mm:ss")+" through "+
                            a.screen.format(range.end-1,"MMM d, yyyy HH:mm:ss")+" (device time zone)."+
                            (session==null?"":" Only this recording session; neighboring trip boundaries retained.");
                    AlertDialog d=new AlertDialog.Builder(a).setTitle(title+"?")
                            .setMessage("Permanently delete "+number(p.count())+" GPS points from this device. "+scope+
                                    "\n\nSaved places, privacy zones and existing exports/backups remain. Trip labels/notes anchored to removed fixes also disappear. This cannot be undone.")
                            .setNegativeButton("Cancel",null).setPositiveButton(batch==null?"Delete points":"Undo import",(dialog,which)->commit(p)).create();
                    if(a.guard.show(d))d.show();
                });
            }catch(RuntimeException e){app.main.post(()->{busy(false);app.message("Unable to preview deletion.");});}
        });
    }
    private void commit(HistoryEdit.DeletePreview p){
        if(!ready())return;busy(true);
        app.exports.execute(()->{
            try {
                long count=HistoryEdit.delete(app.store,p,Prefs.prefs(app));
                boolean cleaned=HistoryEdit.drainMetadataSafely(app.store,Prefs.prefs(app));
                // Existing archive files are never changed. A later backup
                // starts a new full chain because deltas cannot encode GPS deletions.
                if(count>0)Prefs.prefs(app).edit().remove("chain").remove("manifest").remove("sequence")
                        .remove("checkpoint").remove("baseDate").apply();
                app.main.post(()->{busy(false);app.message("Deleted "+number(count)+" GPS points"+(cleaned?"":" · label cleanup pending"));refresh();});
            }catch(Exception e){app.main.post(()->{busy(false);app.message("History changed or deletion failed. Preview again.");});}
        });
    }
    private void refresh(){
        if(app.observer instanceof MainActivity current){
            current.field.clear();current.weather.clear();
            current.changeRange(current.range);
        }
    }
}
