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
public final class SensorLabActivity extends ProtectedSurveyActivity {
    private static final int MOTION=71, SAVE=72;
    private SensorManager sensors;
    private SensorLabStore store;
    private SensorLabCapture capture;
    private Ui ui;
    private final LinkedHashMap<Sensor,CheckBox> choices=new LinkedHashMap<>();
    private LinearLayout body,archives,custom;
    private ScrollView page;
    private TextView selection,setupSelection,customButton,motion,orientation,environment;
    private boolean applyingPreset;
    private String preset="Motion";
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
        page=new ScrollView(this);page.setFillViewport(true);page.addView(body);setContentView(page);
        page.setOnApplyWindowInsetsListener((view,insets)->{
            view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;
        });
        Appearance.bars(this,ui.dark,Ui.CLOUD);
        heading(body,"Sensor Lab",26);
        paragraph(body,"Record motion and environment samples on this phone. Start a survey, move or hold the phone, then stop and review the saved session.");
        LinearLayout live=card(body);
        heading(live,"Recording",19);
        status=ui.text("Ready · no recording",16,Ui.INK,true);live.addView(status);
        selection=ui.text("",15,Ui.INK,true);live.addView(selection);
        start=button(live,"Start recording",this::confirmStart);
        stop=button(live,"Stop recording",()->stopRecording("Stopped by user"));
        button(live,"Go to saved sessions",()->page.smoothScrollTo(0,archives.getTop()));
        heading(body,"1 · Choose a quick start",19);
        paragraph(body,"Motion: movement and turning. Orientation: how the phone is tilted or pointed. Environment: pressure, light and nearby conditions. Presets select only supported sensors.");
        motion=button(body,"Motion",()->applyPreset("Motion"));
        orientation=button(body,"Orientation",()->applyPreset("Orientation"));
        environment=button(body,"Environment",()->applyPreset("Environment"));
        setupSelection=ui.text("",15,Ui.INK,true);body.addView(setupSelection);
        heading(body,"2 · Choose a sample rate",19);
        rate=new Spinner(this,Spinner.MODE_DROPDOWN);
        ArrayAdapter<String> rates=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"10 Hz · smaller files","25 Hz · balanced","50 Hz · more detail"}){
            @Override public View getView(int position,View convert,android.view.ViewGroup parent){
                TextView t=(TextView)super.getView(position,convert,parent);t.setTextColor(Ui.INK);return t;
            }
            @Override public View getDropDownView(int position,View convert,android.view.ViewGroup parent){
                TextView t=(TextView)super.getDropDownView(position,convert,parent);t.setTextColor(Ui.INK);t.setBackgroundColor(Ui.WHITE);return t;
            }
        };
        rate.setAdapter(rates);rate.setSelection(1);rate.setContentDescription("Requested sampling rate");body.addView(rate,ui.row(50));
        paragraph(body,"Hz means requested readings per second. Actual rates vary. Some sensors send data only when a value changes or an event occurs. Use Back to recording when ready.");
        customButton=button(body,"Customize sensors",()->{boolean show=custom.getVisibility()!=View.VISIBLE;custom.setVisibility(show?View.VISIBLE:View.GONE);customButton.setText(show?"Hide custom sensors":"Customize sensors");});
        custom=card(body);custom.setVisibility(View.GONE);
        button(custom,"Select all supported (except steps)",()->{if(capture==null&&!busy){for(var e:choices.entrySet())e.getValue().setChecked(!SensorCatalog.step(e.getKey().getType()));}});
        button(custom,"Clear sensor selections",()->{if(capture==null&&!busy)for(CheckBox b:choices.values())b.setChecked(false);});
        ArrayList<Sensor> list=new ArrayList<>(SensorCatalog.available(sensors));
        for(Sensor sensor:list){
            CheckBox b=new CheckBox(this);
            b.setText(SensorCatalog.label(sensor.getType())+"\n"+SensorCatalog.purpose(sensor.getType())+"\n"+SensorCatalog.meaning(sensor.getType()));
            b.setTextColor(Ui.INK);b.setTextSize(15);b.setMinimumHeight(ui.dp(54));
            b.setButtonTintList(android.content.res.ColorStateList.valueOf(Ui.BLUE));
            choices.put(sensor,b);custom.addView(b,ui.row(-2));
            b.setOnCheckedChangeListener((view,checked)->{if(!applyingPreset){preset="Custom";updateSelection();}});
        }
        if(list.isEmpty())paragraph(custom,"No supported sensors detected on this device.");
        else{
            ArrayList<String> missing=new ArrayList<>();
            for(int t=1;t<=Sensor.TYPE_ACCELEROMETER_UNCALIBRATED;t++){
                if(!SensorCatalog.supported(t))continue;
                final int type=t;
                if(list.stream().noneMatch(s->s.getType()==type))missing.add(SensorCatalog.label(t));
            }
            if(!missing.isEmpty())paragraph(custom,"Not exposed by Android on this phone: "+String.join(", ",missing)+".");
        }
        button(body,"Back to recording",()->page.smoothScrollTo(0,0));
        heading(body,"3 · Saved sessions",19);
        paragraph(body,"Review saved recordings below. Export JSONL for analysis on your computer; the export is plaintext and may reveal movement or surroundings.");
        quota=ui.text("",14,Ui.MUTED,false);body.addView(quota);
        archives=ui.stack(true);body.addView(archives);
        heading(body,"Privacy and limits",19);
        paragraph(body,"This lab does not collect GPS, camera, microphone, health, or radio data. The separate encrypted files stay on this phone until you delete them. Recording stops when this screen loses focus or GPS recording starts.");
        applyPreset("Motion");
        refresh();
    }
    private void heading(LinearLayout layout,String value,int size){
        TextView t=ui.text(value,size,Ui.INK,true);t.setPadding(0,ui.dp(12),0,ui.dp(5));
        androidx.core.view.ViewCompat.setAccessibilityHeading(t,true);layout.addView(t,ui.row(-2));
    }
    private void paragraph(LinearLayout layout,String value){
        TextView t=ui.text(value,15,Ui.MUTED,false);t.setPadding(0,ui.dp(3),0,ui.dp(10));layout.addView(t,ui.row(-2));
    }
    private LinearLayout card(LinearLayout layout){
        LinearLayout group=ui.group();group.setPadding(ui.dp(12),ui.dp(5),ui.dp(12),ui.dp(10));
        LinearLayout.LayoutParams lp=ui.row(-2);lp.topMargin=ui.dp(8);layout.addView(group,lp);return group;
    }
    private void applyPreset(String name){
        if(capture!=null||busy)return;
        applyingPreset=true;preset=name;
        for(var e:choices.entrySet()){
            int t=e.getKey().getType();
            boolean selected=switch(name){
                case "Motion" -> t==Sensor.TYPE_ACCELEROMETER||t==Sensor.TYPE_GYROSCOPE;
                case "Orientation" -> t==Sensor.TYPE_ROTATION_VECTOR||t==Sensor.TYPE_MAGNETIC_FIELD||t==Sensor.TYPE_GRAVITY;
                case "Environment" -> t==Sensor.TYPE_PRESSURE||t==Sensor.TYPE_LIGHT||t==Sensor.TYPE_PROXIMITY||t==Sensor.TYPE_AMBIENT_TEMPERATURE||t==Sensor.TYPE_RELATIVE_HUMIDITY;
                default -> false;
            };
            e.getValue().setChecked(selected);
        }
        applyingPreset=false;updateSelection();
    }
    private void updateSelection(){
        if(selection==null)return;
        ArrayList<String> names=new ArrayList<>();
        for(var e:choices.entrySet())if(e.getValue().isChecked())names.add(SensorCatalog.label(e.getKey().getType()));
        selection.setText(preset+" · "+names.size()+" selected"+(names.isEmpty()?" · Choose a different preset or custom sensors.":"\n"+String.join(", ",names)));
        if(setupSelection!=null)setupSelection.setText(selection.getText());
        for(TextView t:new TextView[]{motion,orientation,environment})if(t!=null){
            boolean selected=t.getText().toString().equals(preset);t.setSelected(selected);t.setTextColor(selected?Ui.BLUE:Ui.INK);
        }
        start.setEnabled(capture==null&&!busy&&!names.isEmpty());start.setAlpha(start.isEnabled()?1f:.55f);
    }
    private TextView button(LinearLayout layout,String label,Runnable r){
        TextView b=ui.button(label,0,label.equals("Start recording")?Ui.BLUE:Ui.WHITE,label.equals("Start recording")?Ui.WHITE:Ui.INK);
        b.setSingleLine(false);b.setMaxLines(3);b.setMinHeight(ui.dp(48));b.setPadding(ui.dp(12),ui.dp(8),ui.dp(12),ui.dp(8));b.setOnClickListener(v->r.run());
        LinearLayout.LayoutParams lp=ui.row(-2);lp.bottomMargin=ui.dp(4);layout.addView(b,lp);return b;
    }
    private boolean gpsOff(){return ((WaylogApp)getApplication()).status==WaylogApp.Status.OFF;}
    private boolean motionAllowed(){return Build.VERSION.SDK_INT<29||checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)==PackageManager.PERMISSION_GRANTED;}
    private void refresh(){
        quota.setText(String.format(Locale.US,"Private encrypted storage: %.1f / 512 MiB. Maximum session: 64 MiB; 256 sessions. Saved sessions are never auto-deleted.",store.used()/1048576.0));
        updateSelection();
        for(TextView b:new TextView[]{motion,orientation,environment})b.setEnabled(capture==null&&!busy);
        stop.setEnabled(capture!=null);stop.setAlpha(stop.isEnabled()?1f:.55f);rate.setEnabled(capture==null&&!busy);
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
            paragraph(group,file.getName().endsWith(".partial")?"Only authenticated complete chunks can be exported.":"Export creates a readable copy; the encrypted original stays here.");
            button(group,"Review session",()->reviewSession(file));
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
        if(request==MOTION)afterSurveyReturn(()->completePermissionResult(request,names,results));
    }
    private void completePermissionResult(int request,String[] names,int[] results){
        if(request==MOTION){permissionPrompt=false;notice(motionAllowed()?"Motion permission granted. Tap Start again.":"Motion denied. Deselect steps or change permissions.");refresh();}
    }
    private void stopRecording(String why){if(capture!=null){capture.stop(why);status.setText("Stopping · finalizing encrypted file…");}}
    @Override protected void onResume(){super.onResume();visible=true;}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(!focus&&capture!=null)stopRecording("Screen lost focus");}
    @Override protected void onPause(){visible=false;stopRecording("Screen paused");super.onPause();}
    @Override protected void onStop(){
        super.onStop();
        // Protected history should not remain exposed on another task after lock.
        if(Prefs.prefs(this).getBoolean("lock",false)&&!filePicker&&!permissionPrompt&&!surveyAuthPending())finish();
    }
    @Override protected void onDestroy(){if(capture!=null)capture.stop("Activity destroyed");super.onDestroy();}
    private void reviewSession(File file){
        if(!visible||capture!=null||busy||SensorLabCapture.occupied())return;
        busy=true;refresh();
        status.setText("Verifying saved session…");
        new Thread(()->{
            String result;
            try{result=store.preview(file);}
            catch(Exception e){result="Could not verify this session. No data was changed.";}
            final String summary=result;
            runOnUiThread(()->{
                busy=false;
                if(isDestroyed()||isFinishing())return;
                refresh();status.setText("Ready · no recording");
                if(visible&&hasWindowFocus())new AlertDialog.Builder(this).setTitle("Session details").setMessage(summary).setPositiveButton("Close",null).show();
            });
        },"Waylog-SensorPreview").start();
    }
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
        if(request==SAVE)afterSurveyReturn(()->completeExportResult(request,result,data));
    }
    private void completeExportResult(int request,int result,Intent data){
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
