package app.waylog.tracker;
import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.text.DateFormat;

/** Explicit visible-only own-device sensor capture, separate from Waylog GPS history. */
public final class SensorLabActivity extends Activity {
    private static final int MOTION=71, SAVE=72;
    private SensorManager sensors;
    private SensorLabStore store;
    private SensorLabCapture capture;
    private Ui ui;
    private final LinkedHashMap<Sensor,CheckBox> choices=new LinkedHashMap<>();
    private LinearLayout body,archives;
    private TextView status,start,stop,quota;
    private Spinner rate;
    private boolean visible,filePicker,permissionPrompt,busy;
    private File selectedFile;
    private int archivePage;
    @Override public void onCreate(Bundle saved){
        Appearance.applyTheme(this);super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ui=new Ui(this);store=new SensorLabStore(this);
        sensors=getSystemService(SensorManager.class);
        body=ui.stack(true);body.setBackgroundColor(Ui.CLOUD);
        body.setPadding(ui.dp(16),ui.dp(22),ui.dp(16),ui.dp(24));
        ScrollView page=new ScrollView(this);page.setFillViewport(true);page.addView(body);setContentView(page);
        page.setOnApplyWindowInsetsListener((view,insets)->{
            view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;
        });
        Appearance.bars(this,ui.dark,Ui.CLOUD);
        body.addView(ui.text("Sensor Lab",26,Ui.INK,true));
        body.addView(ui.text("Own-device raw motion and environment readings. No GPS, camera, microphone, health or radio capture. Recording stops when this screen loses focus. Retained encrypted sessions stay separate from GPS history.",15,Ui.MUTED,false));
        quota=ui.text("",14,Ui.INK,false);body.addView(quota);
        rate=new Spinner(this);
        ArrayAdapter<String> rates=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"10 Hz requested","25 Hz requested","50 Hz requested"});
        rate.setAdapter(rates);rate.setSelection(1);body.addView(rate,ui.row(50));
        button(body,"Select all supported (except steps)",()->{if(capture==null&&!busy)for(var e:choices.entrySet())if(!SensorCatalog.step(e.getKey().getType()))e.getValue().setChecked(true);});
        button(body,"Clear sensor selections",()->{if(capture==null&&!busy)for(CheckBox b:choices.values())b.setChecked(false);});
        status=ui.text("Stopped · choose sensors",15,Ui.INK,true);body.addView(status);
        start=button(body,"Start and keep raw data",this::confirmStart);
        stop=button(body,"Stop recording",()->stopRecording("Stopped by user"));
        ArrayList<Sensor> list=new ArrayList<>(SensorCatalog.available(sensors));
        for(Sensor sensor:list){
            CheckBox b=new CheckBox(this);b.setText(sensor.getName()+" · "+SensorCatalog.meaning(sensor.getType())+(SensorCatalog.step(sensor.getType())?" · Motion permission":""));
            b.setTextColor(Ui.INK);b.setChecked(false);choices.put(sensor,b);body.addView(b);
        }
        if(list.isEmpty())body.addView(ui.text("No supported sensors detected on this device.",14,Ui.MUTED,false));
        body.addView(ui.text("Retained sensor sessions",20,Ui.INK,true));
        archives=ui.stack(true);body.addView(archives);
        refresh();
    }
    private TextView button(LinearLayout layout,String label,Runnable r){
        TextView b=ui.button(label,0,Ui.WHITE,Ui.INK);b.setOnClickListener(v->r.run());layout.addView(b,ui.row(48));return b;
    }
    private boolean gpsOff(){return ((WaylogApp)getApplication()).status==WaylogApp.Status.OFF;}
    private boolean motionAllowed(){return Build.VERSION.SDK_INT<29||checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)==PackageManager.PERMISSION_GRANTED;}
    private void refresh(){
        quota.setText(String.format(Locale.US,"Private encrypted storage: %.1f / 512 MiB. Maximum session: 64 MiB; 256 sessions. Saved sessions are never auto-deleted.",store.used()/1048576.0));
        start.setEnabled(capture==null&&!busy&&!choices.isEmpty());
        stop.setEnabled(capture!=null);rate.setEnabled(capture==null&&!busy);
        for(CheckBox b:choices.values())b.setEnabled(capture==null&&!busy);
        archives.removeAllViews();
        if(capture!=null||busy){archives.addView(ui.text("Finish the current operation to review saved sessions.",14,Ui.MUTED,false));return;}
        File[] files=store.sessions();
        if(files.length==0)archives.addView(ui.text("No retained sessions.",14,Ui.MUTED,false));
        int pages=Math.max(1,(files.length+39)/40);
        archivePage=Math.max(0,Math.min(archivePage,pages-1));
        if(archivePage>0)button(archives,"Newer saved sessions",()->{archivePage--;refresh();});
        for(int index=archivePage*40;index<Math.min(files.length,(archivePage+1)*40);index++){
            File file=files[index];
            LinearLayout group=ui.group();archives.addView(group);
            String date=DateFormat.getDateTimeInstance().format(new Date(file.lastModified()));
            group.addView(ui.text(date+" · "+(file.getName().endsWith(".partial")?"Interrupted / partial":"Saved")+" · "+Math.max(1,file.length()/1024)+" KiB",14,Ui.INK,true));
            button(group,"Export JSONL",()->chooseExport(file));
            button(group,"Delete session",()->new AlertDialog.Builder(this).setTitle("Permanently delete sensor session?")
                    .setMessage("Exported copies are not deleted. This cannot be undone.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{
                        if(SensorLabCapture.occupied()){notice("Finish recording first.");return;}
                        if(!store.delete(file))notice("Could not delete session.");refresh();
                    }).show());
        }
        if(archivePage+1<pages)button(archives,"Older saved sessions",()->{archivePage++;refresh();});
    }
    private void notice(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    private void confirmStart(){
        if(!visible||busy||capture!=null)return;
        if(!gpsOff()){notice("Stop GPS/smart recording first.");return;}
        if(SensorLabCapture.occupied()){notice("Previous recording is still finalizing.");return;}
        ArrayList<Sensor> list=new ArrayList<>();
        for(var e:choices.entrySet())if(e.getValue().isChecked())list.add(e.getKey());
        if(list.isEmpty()){notice("Select at least one sensor.");return;}
        boolean steps=list.stream().anyMatch(s->SensorCatalog.step(s.getType()));
        if(steps&&!motionAllowed()){
            permissionPrompt=true;
            requestPermissions(new String[]{Manifest.permission.ACTIVITY_RECOGNITION},MOTION);return;
        }
        int hz=new int[]{10,25,50}[rate.getSelectedItemPosition()];
        new AlertDialog.Builder(this).setTitle("Start retaining raw sensor readings?")
            .setMessage("These readings can reveal movement, activity and features of your surroundings, including while at home. This is a separate, explicit survey. GPS Do Not Record settings are unchanged. Actual sample rates depend on hardware. The encrypted archive stays until you delete it. Stop or leave the screen to end capture.")
            .setNegativeButton("Cancel",null).setPositiveButton("Start",(d,w)->{
                if(!visible||capture!=null||busy||!gpsOff()||(steps&&!motionAllowed()))return;
                capture=new SensorLabCapture(sensors,store,list,hz,()->gpsOff()&&(!steps||motionAllowed()),
                    (message,finished)->{
                        if(finished)capture=null;
                        if(!isDestroyed()&&!isFinishing()){status.setText(message);if(finished)refresh();}
                    });
                status.setText("Starting sensor capture…");refresh();capture.start();
            }).show();
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] results){
        super.onRequestPermissionsResult(request,names,results);
        if(request==MOTION){permissionPrompt=false;notice(motionAllowed()?"Motion permission granted. Tap Start again.":"Motion denied. Deselect steps or change permissions.");refresh();}
    }
    private void stopRecording(String why){if(capture!=null){capture.stop(why);status.setText("Stopping · finalizing encrypted file…");}}
    @Override protected void onResume(){super.onResume();visible=true;}
    @Override protected void onPause(){visible=false;stopRecording("Screen paused");super.onPause();}
    @Override protected void onStop(){
        super.onStop();
        // Protected history should not remain exposed on another task after lock.
        if(Prefs.prefs(this).getBoolean("lock",false)&&!filePicker&&!permissionPrompt)finish();
    }
    @Override protected void onDestroy(){if(capture!=null)capture.stop("Activity destroyed");super.onDestroy();}
    private void chooseExport(File file){
        if(!visible||capture!=null||busy||SensorLabCapture.occupied())return;
        new AlertDialog.Builder(this).setTitle("Export sensitive raw sensor data?")
            .setMessage("This export is plaintext JSONL, not encrypted. The selected document provider may sync it elsewhere. Choose a local folder if you want to keep it on this phone. Sensor Lab never uploads automatically.")
            .setNegativeButton("Cancel",null).setPositiveButton("Choose file",(d,w)->{
                if(SensorLabCapture.occupied()) {notice("Finish recording first.");return;}
                selectedFile=file;filePicker=busy=true;refresh();
                Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/x-ndjson")
                    .putExtra(Intent.EXTRA_TITLE,"waylog-sensor-"+SensorLabStore.id(file)+".jsonl");
                try{startActivityForResult(i,SAVE);}catch(RuntimeException e){filePicker=busy=false;selectedFile=null;refresh();notice("No document provider available.");}
            }).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=SAVE)return;
        filePicker=false;File source=selectedFile;selectedFile=null;
        if(result!=RESULT_OK||data==null||data.getData()==null||source==null){
            busy=false;if(Prefs.prefs(this).getBoolean("lock",false))finish();else refresh();return;
        }
        final android.net.Uri uri=data.getData();
        status.setText("Verifying encrypted session and exporting…");
        new Thread(()->{
            boolean ok=false;
            try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException();store.export(source,out);ok=true;
            }catch(Exception error){/* Retain original session; report failed export. */}
            final boolean saved=ok;runOnUiThread(()->{
                busy=false;if(!isDestroyed()&&!isFinishing()){
                    status.setText(saved?"Plaintext JSONL exported · encrypted original retained":"Export failed · encrypted original retained");
                    if(Prefs.prefs(this).getBoolean("lock",false))finish();else refresh();
                }
            });
        },"Waylog-SensorExport").start();
    }
    boolean recording(){return capture!=null&&capture.active();}
    int retained(){return store.sessions().length;}
}
