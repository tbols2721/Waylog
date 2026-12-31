package app.waylog.tracker;

import androidx.fragment.app.FragmentActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.*;
import java.io.File;

/** Optional personal-space awareness only; no device list, location or third-party identification. */
public final class PrivacyMonitorActivity extends FragmentActivity {
    static final int PERMISSION=190;
    private final Handler uiHandler=new Handler(Looper.getMainLooper());
    private PassiveNearbyMonitor shortSession;
    private PrivacyMonitorReports reports;
    private TextView status;
    private Button shortStart,continuousStart,stop,save,clear,saved,unlock;
    private boolean unlocked,authenticating;
    private BiometricPrompt authentication;
    private boolean visible,continuousRequested;
    private String message="Off. Start only when appropriate for your safety.";

    @Override public void onCreate(Bundle state){
        Appearance.applyTheme(this);
        super.onCreate(state);
        reports=new PrivacyMonitorReports(getFilesDir());
        authentication=new BiometricPrompt(this,ContextCompat.getMainExecutor(this),new BiometricPrompt.AuthenticationCallback(){
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                authenticating=false;unlocked=true;refresh();
            }
            @Override public void onAuthenticationError(int code,CharSequence detail){
                authenticating=false;unlocked=false;message="Waylog remains locked.";refresh();
            }
        });
        // This does not disguise the app or notification; it just prevents system preview images.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ScrollView scroll=new ScrollView(this);
        LinearLayout body=new LinearLayout(this);
        int pad=Math.round(20*getResources().getDisplayMetrics().density);
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(pad,2*pad,pad,2*pad);
        scroll.addView(body);
        text(body,"Nearby device awareness · Beta",24);
        text(body,"For your own belongings and space. An observation does not establish a threat, and no signal does not establish safety. Common devices and changing identifiers affect counts. Android may pause or limit observations, especially when the screen is off.",16);
        text(body,"Only listens to Android's existing BLE and Wi-Fi observations. Waylog does not connect, pair, locate, or identify devices or people. Location and Nearby devices permissions allow access to these radio APIs; no GPS is requested. Continuous mode is optional, visibly notifies you, may use extra battery, and does not restart after force-stop or reboot. Its observations reset every 15 minutes; nothing links windows. Save an aggregate report before stopping if you want to keep the latest window.",15);
        text(body,"If someone may have access to or monitor this phone, using this feature or saving reports may be visible to them. Reports are app-private aggregate counts, not separately encrypted, and excluded from Waylog backups/exports. Consider a safer device and safety planning; do not rely on this feature to determine safety.",15);
        unlock=button(body,"Unlock Waylog",this::unlock);
        status=text(body,message,17);
        shortStart=button(body,"Start 2-minute visible session",()->begin(false));
        continuousStart=button(body,"Start continuous monitoring",()->{
            new AlertDialog.Builder(this).setTitle("Continuous nearby awareness")
                    .setMessage("Keeps an ongoing, generic notification while Android permits observations. No covert service or automatic restart. If a shared phone is unsafe, do not start. Battery use may increase.")
                    .setPositiveButton("Start monitoring",(d,w)->begin(true)).setNegativeButton("Cancel",null).show();
        });
        stop=button(body,"Stop observation",()->{
            PrivacyMonitorService service=PrivacyMonitorService.current();
            if(service!=null){service.stop();continuousRequested=false;}
            else if(shortSession!=null)shortSession.stop(true);
            message="Stopped. Only a visible-session aggregate summary can be saved after stopping; continuous data was cleared.";
            refresh();
        });
        save=button(body,"Save aggregate report on this phone",this::saveReport);
        clear=button(body,"Clear session observations",()->{
            if(!canView())return;
            PassiveNearbyMonitor active=current();
            if(active!=null)active.clearWindow();
            message="Current observations cleared. No prior identifiers retained.";Toast.makeText(this,message,Toast.LENGTH_SHORT).show();refresh();
        });
        saved=button(body,"View or delete saved reports",this::savedReports);
        button(body,"Android Unknown Tracker Alerts help",()->openHelp("https://support.google.com/android/answer/13658562"));
        text(body,"Android's built-in Unknown Tracker Alerts can help detect supported moving tags and offers a manual scan. This monitor is not a replacement.",15);
        button(body,"Technology safety planning · Safety Net",()->openHelp("https://www.techsafety.org/resources-survivors/technology-safety-plan"));
        button(body,"Done",this::finish);
        setContentView(scroll);
        boolean dark=Appearance.dark(this);Appearance.bars(this,dark,dark?0xff1c2430:0xffffffff);
        refresh();
    }
    private TextView text(LinearLayout body,String value,int size){
        TextView t=new TextView(this);t.setTextSize(size);t.setText(value);t.setPadding(0,8,0,8);t.setLineSpacing(0,1.12f);
        body.addView(t);return t;
    }
    private Button button(LinearLayout body,String label,Runnable action){
        Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setOnClickListener(v->action.run());body.addView(b);return b;
    }
    private PassiveNearbyMonitor current(){
        PrivacyMonitorService service=PrivacyMonitorService.current();
        return service==null?shortSession:service.monitor();
    }
    private boolean lockedPreference(){return Prefs.prefs(this).getBoolean("lock",false);}
    private boolean canView(){return !lockedPreference()||unlocked;}
    private void unlock(){
        if(canView()||authenticating)return;
        int methods=BiometricManager.Authenticators.BIOMETRIC_WEAK|BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        if(BiometricManager.from(this).canAuthenticate(methods)!=BiometricManager.BIOMETRIC_SUCCESS){message="Set up a device credential or biometric in Android Settings first.";refresh();return;}
        authenticating=true;
        authentication.authenticate(new BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Waylog").setAllowedAuthenticators(methods).build());
    }
    private void begin(boolean continuous){
        if(!canView()||!visible||current()!=null&&current().running())return;
        String[] missing=PassiveNearbyMonitor.missing(this,continuous);
        if(missing.length>0){requestPermissions(missing,PERMISSION);return;}
        if(!PassiveNearbyMonitor.locationEnabled(this)){
            message="Android location services are off. Radio observation is unavailable; Waylog did not change settings.";refresh();return;
        }
        if(continuous){
            if(!PrivacyMonitorService.canNotify(this)){
                message="Continuous mode requires visible notifications. Waylog did not change settings.";refresh();return;
            }
            if(shortSession!=null){shortSession.stop(false);shortSession=null;}
            try{
                continuousRequested=true;
                PrivacyMonitorService.authorize();
                startForegroundService(new Intent(this,PrivacyMonitorService.class).setAction(PrivacyMonitorService.START));
                message="Starting continuous mode. No fresh observations until Android delivers results.";
            }catch(RuntimeException unavailable){PrivacyMonitorService.cancelAuthorization();message="Continuous monitoring is unavailable on this device.";}
        }else{
            continuousRequested=false;
            if(shortSession!=null)shortSession.stop(false);
            shortSession=new PassiveNearbyMonitor(this,false,()->{message=shortSession.snapshot()!=null?"Visible session ended. Save aggregate summary or clear it.":"Visible session stopped; permission or source unavailable. Observations cleared.";refresh();});
            if(!shortSession.start()){message="No supported passive observation source available. No safety conclusion is possible.";}
            else{getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);message="Visible session active";}
        }
        refresh();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==PERMISSION){
            boolean granted=results.length>0;
            for(int result:results)if(result!=android.content.pm.PackageManager.PERMISSION_GRANTED)granted=false;
            message=granted?"Permission granted. Tap Start again if you want observation. No observation started.":"Permission denied or unavailable. No observation started.";
            refresh();
        }
    }
    private void refresh(){
        if(status==null)return;
        PassiveNearbyMonitor m=current();boolean active=m!=null&&m.running();
        boolean continuous=PrivacyMonitorService.current()!=null;
        if(continuous)continuousRequested=true;
        else if(continuousRequested&&!active){message=PrivacyMonitorService.state();}
        if(!active)getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        unlock.setVisibility(lockedPreference()&&!unlocked?android.view.View.VISIBLE:android.view.View.GONE);
        if(!canView()){
            status.setText("Waylog is locked. Unlock to view or save observations. You can stop continuous monitoring without unlocking.");
            shortStart.setEnabled(false);continuousStart.setEnabled(false);stop.setEnabled(active);
            save.setEnabled(false);clear.setEnabled(false);saved.setEnabled(false);return;
        }
        saved.setEnabled(true);
        PrivacyMonitorReports.Report summary=m==null?null:m.snapshot();
        status.setText((active?(continuous?"Continuous monitoring · best effort":"Visible session · 2-minute limit")+"\n"+m.status():message)
                +(summary==null?"":"\n\n"+summary.summary())+"\n\nCounts are observations, not findings of surveillance.");
        shortStart.setEnabled(!active);continuousStart.setEnabled(!active);stop.setEnabled(active);
        save.setEnabled(summary!=null);clear.setEnabled(summary!=null||active);
    }
    private final Runnable update=new Runnable(){@Override public void run(){if(visible){refresh();uiHandler.postDelayed(this,1000);}}};
    @Override protected void onResume(){super.onResume();visible=true;uiHandler.removeCallbacks(update);update.run();}
    @Override protected void onPause(){
        visible=false;uiHandler.removeCallbacks(update);
        if(shortSession!=null){shortSession.stop(false);shortSession=null;}
        message="Visible session cleared when the screen left. Continuous mode, if separately enabled, remains visible through its notification.";
        super.onPause();
    }
    @Override protected void onStop(){
        if(lockedPreference()&&!authenticating){unlocked=false;finish();}
        super.onStop();
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus&&shortSession!=null&&shortSession.running()){
            shortSession.stop(false);message="Visible observation cleared when focus left.";refresh();
        }
        if(focus){
            boolean dark=Appearance.dark(this);Appearance.bars(this,dark,dark?0xff1c2430:0xffffffff);
        }
    }
    private void saveReport(){
        if(!canView())return;
        PassiveNearbyMonitor active=current();
        PrivacyMonitorReports.Report report=active==null?null:active.snapshot();
        if(report==null)return;
        try{
            reports.save(report);message="Aggregate report saved privately on this phone.";
            Toast.makeText(this,"Aggregate report saved on this phone",Toast.LENGTH_SHORT).show();
        }catch(Exception failure){message="Report not saved. Delete an old report if the 30-report limit was reached.";Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
        refresh();
    }
    private void savedReports(){
        if(!canView())return;
        File[] files=reports.list();
        if(files.length==0){new AlertDialog.Builder(this).setMessage("No saved aggregate reports.").setPositiveButton("Close",null).show();return;}
        String[] labels=new String[files.length];for(int i=0;i<files.length;i++)labels[i]=reports.label(files[i]);
        new AlertDialog.Builder(this).setTitle("Saved aggregate reports · this phone only")
                .setItems(labels,(d,i)->viewReport(files[i]))
                .setPositiveButton("Close",null)
                .setNeutralButton("Delete all",(d,w)->new AlertDialog.Builder(this)
                        .setMessage("Delete all saved aggregate reports from Waylog? This cannot remove copies made outside the app.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Delete all",(a,b)->deleteReports(files)).show())
                .show();
    }
    private void viewReport(File file){
        if(!canView())return;
        String detail;
        try{detail=reports.read(file).description()+"\n\nNo threat determination. App-private but not separately encrypted.";}
        catch(Exception unavailable){detail="Report unavailable.";}
        new AlertDialog.Builder(this).setTitle("Saved aggregate report").setMessage(detail).setPositiveButton("Close",null)
                .setNeutralButton("Delete",(d,w)->new AlertDialog.Builder(this).setMessage("Delete this saved aggregate report?")
                        .setNegativeButton("Cancel",null).setPositiveButton("Delete",(a,b)->deleteReport(file)).show()).show();
    }
    private void deleteReport(File file){
        if(!canView()){Toast.makeText(this,"Unlock Waylog before deleting reports.",Toast.LENGTH_LONG).show();return;}
        boolean deleted=reports.delete(file);
        Toast.makeText(this,deleted?"Report deleted from Waylog.":"Deletion could not be confirmed. Reopen saved reports and check.",Toast.LENGTH_LONG).show();
    }
    private void deleteReports(File[] files){
        if(!canView()){Toast.makeText(this,"Unlock Waylog before deleting reports.",Toast.LENGTH_LONG).show();return;}
        PrivacyMonitorReports.Deletion result=reports.deleteAll(files);
        String text=result.deleted()+" report(s) deleted from Waylog.";
        if(result.unconfirmed()>0)text+=" "+result.unconfirmed()+" deletion(s) could not be confirmed. Reopen saved reports and check.";
        Toast.makeText(this,text,Toast.LENGTH_LONG).show();
    }
    private void openHelp(String url){
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(RuntimeException unavailable){new AlertDialog.Builder(this).setMessage(url).setPositiveButton("Close",null).show();}
    }
}
