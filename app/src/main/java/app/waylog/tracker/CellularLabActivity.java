package app.waylog.tracker;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.*;
import android.telephony.TelephonyManager;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.text.DateFormat;
import java.util.*;

/** Explicit own-phone cellular observation collector; no GPS, traffic or telephony control. */
public final class CellularLabActivity extends ProtectedSurveyActivity {
    private static final int PRECISE=193, EXPORT=194;
    private Ui ui;
    private CellularStore store;
    private TelephonyManager manager;
    private CellularCapture capture;
    private volatile boolean visible,focused;
    private boolean pendingStart,permissionPrompt,filePicker,busy;
    private File selected;
    private LinearLayout body,archives;
    private TextView status,current,quota,start,stop,refresh;

    @Override public void onCreate(Bundle saved){
        Appearance.applyTheme(this);super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui=new Ui(this);store=new CellularStore(this);manager=getSystemService(TelephonyManager.class);
        body=ui.stack(true);body.setBackgroundColor(Ui.CLOUD);body.setPadding(ui.dp(16),ui.dp(22),ui.dp(16),ui.dp(24));
        ScrollView page=new ScrollView(this);page.setFillViewport(true);page.addView(body);setContentView(page);
        page.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;
        });
        Appearance.bars(this,ui.dark,Ui.CLOUD);
        body.addView(ui.text("Cellular Lab · beta",26,Ui.INK,true));
        body.addView(ui.text("Observe this phone's reported serving/registered and neighboring cells. No GPS, call/SMS checks, subscriber identifiers, traffic interception, network selection or active latency probes. Cell IDs may reveal a rough location. Sessions stay encrypted until explicitly exported or deleted.",15,Ui.MUTED,false));
        body.addView(ui.text(Build.VERSION.SDK_INT>=29?
                "Automatic read: Android cache every 10 s, across radios without SIM attribution. Explicit refresh uses the default subscription and can return cached observations. Dual-SIM roles may be ambiguous.":
                "Older Android: Start or tap Read to request a cell snapshot; no periodic modem read. Results may cover multiple radios without SIM attribution.",14,Ui.MUTED,false));
        body.addView(ui.text("Timing advance: LTE raw value and NR raw T_A command index (not microseconds despite Android API name). Neither is distance. No tower-coordinate estimate or map. Export time anchors for future manually correlated local coverage analysis.",14,Ui.MUTED,false));
        quota=ui.text("",14,Ui.INK,false);body.addView(quota);
        status=ui.text("Stopped · no cellular observations collected",15,Ui.INK,true);body.addView(status);
        start=button(body,"Start and keep cellular observations",this::confirmStart);
        stop=button(body,"Stop cellular recording",()->stop("Stopped by user"));
        refresh=button(body,Build.VERSION.SDK_INT>=29?"Request fresh default-subscription cells":"Read cells now",()->{
            if(capture!=null)capture.request();
        });
        current=ui.text("No observed cells.",15,Ui.INK,false);body.addView(current);
        body.addView(ui.text("Retained cellular sessions",21,Ui.INK,true));
        archives=ui.stack(true);body.addView(archives);
        button(body,"Done",this::finish);
        updateButtons();
    }
    private TextView button(LinearLayout group,String label,Runnable action){
        TextView b=ui.button(label,0,Ui.WHITE,Ui.INK);b.setOnClickListener(v->action.run());group.addView(b,ui.row(52));return b;
    }
    private boolean supported(){
        PackageManager pm=getPackageManager();
        return manager!=null&&pm.hasSystemFeature(Build.VERSION.SDK_INT>=33?PackageManager.FEATURE_TELEPHONY_RADIO_ACCESS:PackageManager.FEATURE_TELEPHONY);
    }
    private boolean precise(){return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
    private boolean locationOn(){
        try{
            LocationManager lm=getSystemService(LocationManager.class);
            return lm!=null&&(Build.VERSION.SDK_INT>=28?lm.isLocationEnabled():lm.isProviderEnabled(LocationManager.GPS_PROVIDER)||lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER));
        }catch(RuntimeException unavailable){return false;}
    }
    private boolean privacyAllowed(){
        WaylogApp app=(WaylogApp)getApplication();
        return app.status==WaylogApp.Status.OFF&&!app.inPrivateZone;
    }
    private boolean permitted(){return visible&&focused&&precise()&&locationOn()&&privacyAllowed();}
    private void confirmStart(){
        if(!visible||capture!=null||busy||CellularCapture.occupied())return;
        if(!supported()){status.setText("Telephony radio access is unavailable on this device.");return;}
        if(!privacyAllowed()){status.setText("Stop GPS/smart recording and leave private-zone activity first.");return;}
        if(!precise()){
            permissionPrompt=true;
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},PRECISE);return;
        }
        if(!locationOn()){status.setText("Android requires precise location services for cell information. No GPS is collected here.");return;}
        new AlertDialog.Builder(this).setTitle("Keep this phone's cellular observations?")
                .setMessage("Cell identities and times can reveal approximate location, even at home. This is an explicit independent survey without GPS, not a change to GPS privacy settings. Records stay encrypted on the phone until deleted. Recording stops when this screen loses focus. No base station latency probes, calls or messages.")
                .setNegativeButton("Cancel",null).setPositiveButton("Start",(d,w)->{
                    pendingStart=true;
                    // A dialog owns focus until dismissed. Begin only when the
                    // activity itself has regained focus after explicit consent.
                    if(focused)begin();
                }).show();
    }
    private void begin(){
        if(!pendingStart)return;pendingStart=false;
        if(!permitted()||capture!=null||busy||CellularCapture.occupied()||!supported())return;
        capture=new CellularCapture(manager,store,this::permitted,(text,snapshot,outcome,finished)->{
            if(finished)capture=null;
            if(isFinishing()||isDestroyed())return;
            status.setText(text);
            if(snapshot!=null&&visible)showSnapshot(snapshot,outcome);
            if(finished){current.setText("Stopped. Last observations are in the encrypted session, if retained.");updateButtons();}
        });
        status.setText("Starting encrypted cellular session…");capture.start();updateButtons();
    }
    private void showSnapshot(CellularReading.Snapshot s,CellularReading.Outcome outcome){
        StringBuilder text=new StringBuilder(s.source()==CellularReading.Source.DEFAULT_SUBSCRIPTION_REFRESH?
                "Default-subscription refresh":s.source()==CellularReading.Source.CACHE_ALL_RADIOS_UNATTRIBUTED?
                "All-radio cache · SIM not attributed":"Legacy explicit read · SIM not attributed");
        text.append("\nObserved primary changes this source: ").append(outcome.primaryChanges());
        if(outcome.primaryChanged())text.append(" · fresh primary changed (not confirmed handover)");
        if(s.unavailable())text.append("\nUnavailable; no service claim.");
        if(s.cells().isEmpty()&&!s.unavailable())text.append("\nNo cells returned; not proof of no service.");
        if(s.omitted()>0)text.append("\nOmitted/unsupported entries: ").append(s.omitted());
        for(CellularReading.Cell c:s.cells()){
            text.append("\n\n").append(c.technology()).append(" · ").append(c.classification()).append(" · registered ").append(c.registered());
            Long age=c.age(s.arrivalElapsedMs());text.append("\nModem age ").append(age==null?"unreported":age+" ms").append(" (").append(c.freshness(s.arrivalElapsedMs())).append(")");
            if(c.technology().equals("LTE")||c.technology().equals("NR")){
                text.append("\nMCC/MNC ").append(value(c.mcc())).append("/").append(value(c.mnc())).append(" · Cell ID ").append(value(c.cellId()))
                        .append("\nTAC ").append(value(c.tac())).append(" · PCI ").append(value(c.pci())).append(" · ")
                        .append(c.technology().equals("LTE")?"EARFCN ":"NRARFCN ").append(value(c.channel())).append(" · Bands ").append(value(c.bands()))
                        .append("\n").append(c.technology().equals("LTE")?"LTE RSRP/RSRQ/RSSNR: ":"NR SS RSRP/RSRQ/SINR: ")
                        .append(value(c.rsrpDbm())).append(" dBm / ").append(value(c.rsrqDb())).append(" dB / ").append(value(c.sinrDb())).append(" dB")
                        .append("\n").append(c.technology().equals("LTE")?"LTE timing advance RAW: "+value(c.lteTimingAdvanceRaw()):"NR T_A command index RAW: "+value(c.nrTimingAdvanceIndex()));
            }
            text.append("\nAndroid reported signal ").append(value(c.reportedDbm())).append(" dBm");
        }
        current.setText(text);
    }
    private static String value(Object value){return value==null?"—":value.toString();}
    private void updateButtons(){
        boolean inactive=capture==null&&!busy&&!CellularCapture.occupied();
        start.setEnabled(inactive&&supported());stop.setEnabled(capture!=null);refresh.setEnabled(capture!=null&&capture.active());
        quota.setText(String.format(Locale.US,"Encrypted local storage %.1f / 64 MiB; maximum session 8 MiB / 1 hour; up to 64 sessions. No automatic deletion.",store.used()/1048576.0));
        archives.removeAllViews();
        if(!inactive){archives.addView(ui.text("Finish the current session or export first.",14,Ui.MUTED,false));return;}
        File[] files=store.sessions();if(files.length==0)archives.addView(ui.text("No retained cellular sessions.",14,Ui.MUTED,false));
        for(File file:files){
            LinearLayout group=ui.group();archives.addView(group);
            group.addView(ui.text(DateFormat.getDateTimeInstance().format(new Date(file.lastModified()))+" · "+(file.getName().endsWith(".partial")?"Interrupted / partial":"Saved")+" · "+Math.max(1,file.length()/1024)+" KiB",14,Ui.INK,true));
            button(group,"Export cellular JSONL",()->chooseExport(file));
            button(group,"Delete cellular session",()->new AlertDialog.Builder(this).setTitle("Permanently delete cellular session?")
                    .setMessage("This cannot be undone. Exported copies are not affected.").setNegativeButton("Cancel",null)
                    .setPositiveButton("Delete",(d,w)->{if(!CellularCapture.occupied()&&!busy){status.setText(store.delete(file)?"Session deleted.":"Could not delete session.");updateButtons();}}).show());
        }
    }
    private void stop(String why){pendingStart=false;if(capture!=null){capture.stop(why);status.setText("Stopping · finalizing encrypted observations…");}}
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] results){
        super.onRequestPermissionsResult(request,names,results);
        if(request==PRECISE)afterSurveyReturn(()->completePermissionResult(request,names,results));
    }
    private void completePermissionResult(int request,String[] names,int[] results){
        if(request==PRECISE){permissionPrompt=false;status.setText(precise()?"Precise permission granted. Tap Start again.":"Precise location denied or approximate only. No observations collected.");updateButtons();}
    }
    @Override public void onWindowFocusChanged(boolean hasFocus){
        super.onWindowFocusChanged(hasFocus);focused=hasFocus;
        if(!hasFocus&&capture!=null)stop("Screen lost focus");
        if(hasFocus&&pendingStart)begin();
    }
    @Override protected void onResume(){super.onResume();visible=true;updateButtons();}
    @Override protected void onPause(){visible=false;pendingStart=false;stop("Screen paused");super.onPause();}
    @Override protected void onStop(){super.onStop();if(Prefs.prefs(this).getBoolean("lock",false)&&!filePicker&&!permissionPrompt&&!surveyAuthPending())finish();}
    @Override protected void onDestroy(){stop("Activity destroyed");super.onDestroy();}
    private void chooseExport(File file){
        if(!visible||capture!=null||busy||CellularCapture.occupied())return;
        new AlertDialog.Builder(this).setTitle("Export sensitive cellular observations?")
                .setMessage("JSONL is plaintext and contains cell IDs and times. A selected document provider may sync it elsewhere. Choose a local folder you control. No data uploads automatically and existing encrypted originals remain.")
                .setNegativeButton("Cancel",null).setPositiveButton("Choose file",(d,w)->{
                    selected=file;busy=filePicker=true;updateButtons();
                    try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/x-ndjson").putExtra(Intent.EXTRA_TITLE,"waylog-cellular-"+CellularStore.id(file)+".jsonl"),EXPORT);}
                    catch(RuntimeException unavailable){selected=null;busy=filePicker=false;status.setText("No document provider available.");updateButtons();}
                }).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==EXPORT)afterSurveyReturn(()->completeExportResult(request,result,data));
    }
    private void completeExportResult(int request,int result,Intent data){if(request!=EXPORT)return;
        filePicker=false;File source=selected;selected=null;
        if(result!=RESULT_OK||data==null||data.getData()==null||source==null){busy=false;updateButtons();if(Prefs.prefs(this).getBoolean("lock",false))finish();return;}
        final android.net.Uri uri=data.getData();status.setText("Verifying and exporting encrypted session…");
        new Thread(()->{
            boolean ok=false;
            try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException();store.export(source,out);ok=true;}
            catch(Exception unavailable){}
            final boolean success=ok;runOnUiThread(()->{busy=false;if(!isDestroyed()&&!isFinishing()){
                status.setText(success?"Plaintext JSONL exported; encrypted original retained.":"Export failed; encrypted original retained.");
                if(Prefs.prefs(this).getBoolean("lock",false))finish();else updateButtons();
            }});
        },"Waylog-CellularExport").start();
    }
    boolean recording(){return capture!=null&&capture.active();}
    int retained(){return store.sessions().length;}
}
