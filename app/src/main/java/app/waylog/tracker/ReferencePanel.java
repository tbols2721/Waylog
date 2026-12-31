package app.waylog.tracker;

import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.widget.CheckBox;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.List;
import static app.waylog.tracker.Track.Fix;

final class ReferencePanel {
    static final int PICK=79;
    private final MainActivity a;
    private final FieldPanel field;
    private final ReferenceFile saved;
    ReferencePanel(MainActivity a,FieldPanel field){
        this.a=a;this.field=field;saved=new ReferenceFile(a.getNoBackupFilesDir());
    }
    void show(){
        Ui.Sheet s=a.ui.new Sheet("Reference route",field::show);
        s.line("An offline comparison, not directions. A line on the map does not account for roads, obstacles or hazards.",false);
        s.option("Open GPX reference","One route or one continuous track segment; no times needed",0,false,()->{
            try {a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*"),PICK);}
            catch(ActivityNotFoundException e){a.app.message("Enable the Files app.");}
        });
        s.option("Use a recorded segment","Use the selected point, or the most recent segment in view",0,false,()->{
            var fixes=a.track.fixes;
            if(fixes.isEmpty()){a.app.message("Select a trip with at least two connected points first.");return;}
            int pick=a.selected<0?fixes.size()-1:a.selected;
            int i=pick,j=pick;
            while(i>0 && fixes.get(i).connected)i--;
            while(j+1<fixes.size() && fixes.get(j+1).connected)j++;
            if(j-i+1<2 || j-i+1>ReferenceRoute.MAX){
                a.app.message("Select a continuous segment with 2–8,192 visible points.");return;
            }
            preview(new Guide(Guide.Mode.REFERENCE,fixes,pick),false);
        });
        if(saved.file.isFile()){
            s.option("Use saved GPX reference","Read the private local copy",0,false,()->read(null));
            s.option("Remove saved GPX reference","Does not delete history or the original GPX",0,false,()->{
                var d=new AlertDialog.Builder(a).setTitle("Remove saved reference?")
                        .setMessage("This deletes the reference copy and ends active reference guidance.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Remove",(dialog,which)->{
                            removeSaved();
                        }).create();
                if(a.guard.show(d))d.show();
            });
        }
        s.show();
    }
    void removeSaved() {
        a.app.referenceChoice++;
        if(field.guide!=null && field.guide.reference!=null)field.guide(null);
        // Queue after an earlier Save so it cannot resurrect a deleted copy.
        a.app.exports.execute(()->{
            try{
                Files.deleteIfExists(saved.file.toPath());
                a.app.main.post(()->a.app.message("Saved reference removed"));
            }catch(java.io.IOException error){a.app.main.post(()->a.app.message("Unable to remove saved reference"));}
        });
    }
    void open(Uri uri){read(uri);}
    private void read(Uri uri){
        long chosen=++a.app.referenceChoice;
        // Serialize a saved-reference read with any earlier save/remove, too.
        (uri==null?a.app.exports:a.app.analytics).execute(()->{
            try{
                List<Fix> points;
                if(uri==null)points=saved.read();
                else try(InputStream in=a.getContentResolver().openInputStream(uri)){
                    points=ReferenceFile.points(SafeReferenceGpx.read(in));
                }
                Guide guide=new Guide(Guide.Mode.REFERENCE,points,0);
                a.app.main.post(()->{if(a.app.referenceChoice==chosen && a.guard.visible())preview(guide,uri!=null);});
            }catch(Exception e){
                a.app.main.post(()->{if(a.guard.visible())a.app.message("Could not read reference. Use one GPX route or track segment with 2–8,192 points (16 MiB max).");});
            }
        });
    }
    private void preview(Guide guide,boolean offerSave){
        Ui.Sheet s=a.ui.new Sheet("Use reference route?",this::show);
        s.line(guide.path.size()+" points · "+Journey.distance(ReferenceRoute.WIDTH)+" corridor",true);
        s.line("Using the route switches on cached maps only. Installed regions still work. No tracking starts. Start tracking separately for live updates; end guidance in Explore. Turn cached maps off in Layers if needed later.",false);
        CheckBox alerts=new CheckBox(a);
        alerts.setText("Notify me if I leave the route");
        s.content.addView(alerts);
        boolean canNotify=a.getSystemService(NotificationManager.class).areNotificationsEnabled();
        if(!canNotify){alerts.setEnabled(false);s.line("Notifications are off in Android settings. The on-screen comparison still works.",false);}
        CheckBox retain=new CheckBox(a);
        if(offerSave){
            retain.setText(saved.file.isFile()?"Replace the saved GPX reference":"Keep a private copy for later");
            s.content.addView(retain);
            s.line("Only coordinates are kept. References are not recorded history, and are not included in history exports.",false);
        }
        s.action("Use reference",()->{
            guide.notifyDeviation=alerts.isChecked() && canNotify;
            boolean save=offerSave && retain.isChecked();
            s.dialog.dismiss();
            long chosen=++a.app.referenceChoice;
            if(save){
                a.app.exports.execute(()->{
                    try{saved.save(guide.path);a.app.main.post(()->{if(a.app.referenceChoice==chosen && a.guard.visible())activate(guide);});}
                    catch(Exception e){a.app.main.post(()->a.app.message("Could not save the reference. The previous copy is unchanged."));}
                });
            }else activate(guide);
        });
        s.show();
    }
    private void activate(Guide guide){
        Prefs.prefs(a).edit().putBoolean("offline",true).apply();
        a.explore.applyLayers();a.player.end();field.guide(guide);field.focus(guide.path.get(0));
    }
}
