package app.waylog.tracker;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.le.*;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Explicit foreground discovery; nearby Bluetooth permission is requested only on user action. */
@SuppressLint("MissingPermission")
final class CoachPanel {
    static final int PERMISSION=182;
    private final MainActivity a;
    private final SharedPreferences prefs;
    CoachPanel(MainActivity a){this.a=a;prefs=Prefs.prefs(a);}
    private boolean recording(){return a.app.status!=WaylogApp.Status.OFF;}
    private boolean canScan(){
        boolean precise=a.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
        return precise&&(Build.VERSION.SDK_INT<31||BleFitness.allowed(a)&&a.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED);
    }
    void show(){
        Ui.Sheet s=a.ui.new Sheet("Progress & fitness sensors",a.power::show);
        s.line("Optional. Progress counts connected accepted GPS intervals, not time spent paused or in private zones. Voice announces time/distance only with an available offline system voice. Bluetooth readings are live estimates, never part of GPS records.",false);
        if(recording()){
            TextView info=s.line("",true);
            Runnable refresh=new Runnable(){public void run(){
                if(!s.dialog.isShowing())return;
                info.setText(SystemClock.elapsedRealtime()-a.app.fitnessLiveAt<15_000?a.app.fitnessLive:"Sensor unavailable · no recent readings");
                a.app.main.postDelayed(this,1000);
            }};
            s.dialog.setOnShowListener(d->refresh.run());
            s.dialog.setOnDismissListener(d->a.app.main.removeCallbacks(refresh));
            s.line("Stop recording to change progress intervals or choose a sensor.",false);
            s.option("Turn off announcements and disconnect","Disable extra features now",0,false,()->{
                prefs.edit().putBoolean(ProgressCoach.VOICE,false).putBoolean(ProgressCoach.HAPTIC,false)
                        .remove(BleFitness.ADDRESS).remove(BleFitness.NAME).apply();
                show();
            });
            s.show();return;
        }
        CheckBox voice=new CheckBox(a);voice.setText("Offline voice progress");voice.setChecked(prefs.getBoolean(ProgressCoach.VOICE,false));
        CheckBox haptic=new CheckBox(a);haptic.setText("Haptic progress");haptic.setChecked(prefs.getBoolean(ProgressCoach.HAPTIC,false));
        s.content.addView(voice,a.ui.row(54));s.content.addView(haptic,a.ui.row(54));
        EditText min=s.input("Time interval in minutes (0 off)",Integer.toString(prefs.getInt(ProgressCoach.MINUTES,5)),false);
        EditText meters=s.input("Distance interval in meters (0 off)",Integer.toString(prefs.getInt(ProgressCoach.METERS,1000)),false);
        EditText wheel=s.input("Wheel circumference in mm (0 no speed)",Integer.toString(prefs.getInt(BleFitness.WHEEL,0)),false);
        s.line("Wheel speed requires your measured tire circumference. Cadence and heart rate do not. Only one sensor is selected; a supported sensor may provide more than one metric.",false);
        String device=prefs.getString(BleFitness.NAME,"No sensor selected");
        s.line("Selected sensor: "+device,true);
        s.action("Save progress settings",()->{
            try {
                int t=Integer.parseInt(min.getText().toString()),d=Integer.parseInt(meters.getText().toString()),w=Integer.parseInt(wheel.getText().toString());
                if(t<0||t>120||d!=0&&(d<100||d>50000)||w!=0&&(w<1000||w>3500))throw new NumberFormatException();
                prefs.edit().putBoolean(ProgressCoach.VOICE,voice.isChecked()).putBoolean(ProgressCoach.HAPTIC,haptic.isChecked())
                        .putInt(ProgressCoach.MINUTES,t).putInt(ProgressCoach.METERS,d).putInt(BleFitness.WHEEL,w).apply();
                s.dialog.dismiss();a.app.message("Progress settings saved for the next recording.");
            }catch(NumberFormatException e){a.app.message("Use 0 or 1–120 minutes; 0 or 100–50,000 m; 0 or 1,000–3,500 mm.");}
        });
        s.option("Choose nearby BLE sensor","Scan for Heart Rate or Cycling Speed & Cadence services for 8 seconds",0,false,this::choose);
        if(!prefs.getString(BleFitness.ADDRESS,"").isEmpty())
            s.option("Forget selected sensor",null,0,false,()->{prefs.edit().remove(BleFitness.ADDRESS).remove(BleFitness.NAME).apply();show();});
        s.show();
    }
    void choose(){
        if(recording()){a.app.message("Stop recording before selecting a sensor.");return;}
        BluetoothAdapter adapter=BleFitness.adapter(a);
        if(adapter==null||!a.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)){
            a.app.message("Bluetooth LE is not available on this device.");show();return;
        }
        if(!canScan()){
            ArrayList<String> permissions=new ArrayList<>();
            if(a.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
                permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
            if(Build.VERSION.SDK_INT>=31){
                if(a.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)!=PackageManager.PERMISSION_GRANTED)permissions.add(Manifest.permission.BLUETOOTH_SCAN);
                if(a.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if(!permissions.isEmpty())a.requestPermissions(permissions.toArray(new String[0]),PERMISSION);
            return;
        }
        scan(adapter);
    }
    void result(){
        if(canScan()&&!recording())choose();
        else{a.app.message("Bluetooth permission denied. GPS recording is unaffected.");show();}
    }
    private void scan(BluetoothAdapter adapter){
        BluetoothLeScanner scanner;
        try{scanner=adapter.isEnabled()?adapter.getBluetoothLeScanner():null;}
        catch(RuntimeException unavailable){scanner=null;}
        if(scanner==null){a.app.message("Turn on Bluetooth to discover sensors.");show();return;}
        final BluetoothLeScanner source=scanner;
        Ui.Sheet s=a.ui.new Sheet("Discover BLE fitness sensor",this::show);
        TextView status=s.line("Looking for supported advertisements…",true);
        LinkedHashMap<String,String> devices=new LinkedHashMap<>();
        final boolean[] stopped={false};
        final Runnable[] finish={null};
        ScanCallback callback=new ScanCallback(){
            @Override public void onScanResult(int type,ScanResult result){
                a.app.main.post(()->{
                    if(stopped[0]||!s.dialog.isShowing()||devices.size()>=25)return;
                    try{
                        String address=result.getDevice().getAddress();
                        if(devices.containsKey(address))return;
                        String label=result.getScanRecord()==null?null:result.getScanRecord().getDeviceName();
                        if(label==null||label.trim().isEmpty())label="Unnamed fitness sensor";
                        if(label.length()>80)label=label.substring(0,80);
                        devices.put(address,label);
                        final String chosen=label;
                        s.option(chosen,"Device "+address.substring(address.length()-5),0,false,()->{
                            prefs.edit().putString(BleFitness.ADDRESS,address).putString(BleFitness.NAME,chosen).apply();show();
                        });
                    }catch(RuntimeException ignored){}
                });
            }
            @Override public void onScanFailed(int code){a.app.main.post(()->{status.setText("Scan unavailable · error "+code);finish[0].run();});}
        };
        finish[0]=()->{
            if(stopped[0])return;stopped[0]=true;
            a.app.main.removeCallbacks(finish[0]);
            try{source.stopScan(callback);}catch(RuntimeException ignored){}
            if(s.dialog.isShowing())status.setText(devices.isEmpty()?"No supported sensor found. Wake the sensor and retry.":"Select a sensor.");
        };
        s.dialog.setOnDismissListener(d->finish[0].run());
        s.show();
        if(!s.dialog.isShowing())return;
        try {
            List<ScanFilter> filters=new ArrayList<>();
            for(java.util.UUID id:java.util.Arrays.asList(BleFitness.HR_SERVICE,BleFitness.CSC_SERVICE))
                filters.add(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(id)).build());
            source.startScan(filters,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),callback);
            a.app.main.postDelayed(finish[0],8000);
        }catch(RuntimeException e){status.setText("Bluetooth discovery unavailable.");finish[0].run();}
    }
}
