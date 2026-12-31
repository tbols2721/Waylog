package app.waylog.tracker;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanSettings;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.location.LocationManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.net.wifi.ScanResult;
import android.net.wifi.rtt.WifiRttManager;
import android.net.wifi.rtt.RangingRequest;
import android.net.wifi.rtt.RangingResult;
import android.net.wifi.rtt.RangingResultCallback;
import android.os.*;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import org.json.*;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Deliberate foreground measurements of user-authorized fixed infrastructure. */
@SuppressLint({"MissingPermission","Deprecated"})
public final class RadioSurveyActivity extends Activity {
    private static final int PERMISSION=190, EXPORT=191, MAX_DISCOVERY=24;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final LinkedHashMap<String,ScanResult> wifiChoices=new LinkedHashMap<>();
    private final ArrayList<String> choiceLabels=new ArrayList<>();
    private boolean resumed=false,busy=false,bleDiscovered=false;
    private int generation;
    private long lastWifiRequest=-30_000,nextRttAllowed;
    private BroadcastReceiver wifiReceiver;
    private BluetoothLeScanner bleScanner;
    private ScanCallback bleCallback;
    private AlertDialog chooser;
    private RadioSurvey survey;
    // Only selected fixed target is retained during the in-memory session;
    // discovery entries are erased at selection, timeout or pause.
    private String targetAddress;
    private ScanResult selectedAp;
    private String pendingExport;
    private TextView status,summary;
    private EditText stationX,stationY,stationZ,stationFloor,reference,exponent,beaconAddress;
    private CheckBox authorized,angled;
    private Spinner method;
    private Button discover,measure,calibrate,export,export3,exportPly,clear;
    private SurveyPlot plot;

    @Override public void onCreate(Bundle state){
        Appearance.applyTheme(this);super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ScrollView scroll=new ScrollView(this);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            scroll.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets bars=insets.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
                return insets;
            });
        }
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(20);body.setPadding(pad,pad,pad,pad);scroll.addView(body);
        line(body,"Radio Survey · beta",23);
        line(body,"Survey only your own or explicitly authorized fixed Wi-Fi access points and BLE beacons. Never survey people, trackers on people, or moving personal devices. No pairing or background scan.",16);
        line(body,"Choose a local origin (0,0,0). +X right, +Y forward, +Z upward. Enter station coordinates and relative floor manually in metres. This is not GPS, an automatic room map, or camera alignment.",15);
        authorized=new CheckBox(this);authorized.setText("I am authorized to survey this fixed device");body.addView(authorized);
        method=new Spinner(this);method.setContentDescription("Survey measurement method");
        ArrayAdapter<String> modes=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Wi-Fi signal (RSSI)","BLE beacon signal (RSSI)","Wi-Fi RTT distance"});
        method.setAdapter(modes);body.addView(method);
        beaconAddress=field(body,"Known fixed BLE beacon address","",false);
        beaconAddress.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        beaconAddress.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        beaconAddress.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);beaconAddress.setSaveEnabled(false);
        discover=button(body,"Discover authorized fixed device",()->discover());
        stationX=field(body,"Station X (m)","0",true);stationY=field(body,"Station Y (m)","0",true);
        stationZ=field(body,"Station Z • height (m)","0",true);
        stationFloor=field(body,"Relative floor number","0",true);
        stationFloor.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        line(body,"Use one consistent origin. Floor is a manual label; Z is measured height, not a floor estimate. Leave both at 0 for the original XY survey.",14);
        line(body,"Plot colors: green is stronger RSSI (or shorter RTT range), orange is weaker (or longer range). Purple marks a rough estimate, not a confidence guarantee.",14);
        line(body,"Stand still during each observation. Collect at least 3 fresh samples per station. For 3D RTT estimates use at least 4 separated stations spread in X, Y and Z. For same-plane XY use 3 noncollinear stations. Wi-Fi scan limits can require a wait.",14);
        measure=button(body,"Measure at this station",()->measure());
        reference=field(body,"Measured RSSI at 1 m (dBm)","",true);
        exponent=field(body,"Path-loss exponent (1.5–6)","",true);
        line(body,"RSSI is signal strength only until you calibrate this device at 1 m and choose a propagation assumption. Walls, multipath, orientation and height can invalidate modeled distances.",14);
        calibrate=button(body,"Apply device calibration",()->calibrate());
        status=line(body,"Select a method and confirm authorization. Nothing is scanning.",15);
        summary=line(body,"No selected fixed device.",16);
        angled=new CheckBox(this);angled.setText("Angled 3D observation view");body.addView(angled);
        plot=new SurveyPlot();plot.setContentDescription("Top-down local radio observations");body.addView(plot,new LinearLayout.LayoutParams(-1,dp(320)));
        angled.setOnCheckedChangeListener((v,isChecked)->{
            plot.setContentDescription(isChecked?"Angled 3D local radio observations":"Top-down local radio observations");
            refresh();
        });
        line(body,"Points mark only manually measured observation stations. No surfaces, walls, floor plans or people are reconstructed. Top-down can overlap stations at different heights; switch to angled view.",14);
        export=button(body,"Save pseudonymous survey JSON",()->export(0));
        export3=button(body,"Save 3D observations JSON",()->export(1));
        exportPly=button(body,"Save observation cloud PLY",()->export(2));
        clear=button(body,"Clear session",()->clear("Session erased."));
        button(body,"Done",()->finish());
        authorized.setOnCheckedChangeListener((v,checked)->{if(!checked)clear("Authorization withdrawn; session erased.");refresh();});
        method.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long id){
                if(survey!=null&&survey.method!=chosenMethod())clear("Method changed; session erased.");refresh();
            }
            public void onNothingSelected(android.widget.AdapterView<?> p){}
        });
        setContentView(scroll);Appearance.bars(this,Appearance.dark(this),Appearance.dark(this)?0xff1c2430:0xffffffff);
        refresh();
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView line(LinearLayout body,String text,int size){TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setPadding(0,dp(6),0,dp(6));body.addView(t);return t;}
    private EditText field(LinearLayout body,String hint,String value,boolean number){
        EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);e.setText(value);e.setContentDescription(hint);e.setSaveEnabled(false);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if(number)e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        body.addView(e);return e;
    }
    private Button button(LinearLayout body,String title,Runnable run){Button b=new Button(this);b.setText(title);b.setOnClickListener(v->run.run());body.addView(b);return b;}
    private RadioSurvey.Method chosenMethod(){return RadioSurvey.Method.values()[method.getSelectedItemPosition()];}
    private long now(){return SystemClock.elapsedRealtime();}
    private boolean safe(){
        WaylogApp app=(WaylogApp)getApplication();
        return resumed&&hasWindowFocus()&&!isFinishing()&&authorized.isChecked()&&app.status==WaylogApp.Status.OFF&&!app.inPrivateZone;
    }
    private boolean granted(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    private boolean permitted(RadioSurvey.Method m){
        if(!granted(Manifest.permission.ACCESS_FINE_LOCATION))return false;
        LocationManager lm=getSystemService(LocationManager.class);
        if(lm==null||!(Build.VERSION.SDK_INT>=28?lm.isLocationEnabled():
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER)||lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)))return false;
        if(m==RadioSurvey.Method.BLE_RSSI&&Build.VERSION.SDK_INT>=31)
            return granted(Manifest.permission.BLUETOOTH_SCAN)&&granted(Manifest.permission.BLUETOOTH_CONNECT);
        if(m==RadioSurvey.Method.WIFI_RTT&&Build.VERSION.SDK_INT>=33)
            return granted(Manifest.permission.NEARBY_WIFI_DEVICES);
        return true;
    }
    private boolean askPermissions(RadioSurvey.Method m){
        ArrayList<String> ask=new ArrayList<>();
        if(!granted(Manifest.permission.ACCESS_FINE_LOCATION)){ask.add(Manifest.permission.ACCESS_FINE_LOCATION);ask.add(Manifest.permission.ACCESS_COARSE_LOCATION);}
        if(m==RadioSurvey.Method.BLE_RSSI&&Build.VERSION.SDK_INT>=31){
            if(!granted(Manifest.permission.BLUETOOTH_SCAN))ask.add(Manifest.permission.BLUETOOTH_SCAN);
            if(!granted(Manifest.permission.BLUETOOTH_CONNECT))ask.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if(m==RadioSurvey.Method.WIFI_RTT&&Build.VERSION.SDK_INT>=33&&!granted(Manifest.permission.NEARBY_WIFI_DEVICES))ask.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        if(!ask.isEmpty()){requestPermissions(ask.toArray(new String[0]),PERMISSION);return false;}
        if(!permitted(m)){message("Turn on precise Location services to survey; GPS recording is not started.");return false;}
        return true;
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] g){
        super.onRequestPermissionsResult(code,p,g);
        if(code==PERMISSION){message(permitted(chosenMethod())?"Permissions granted. Tap Discover again.":"Permission denied or approximate only. No scans or measurements.");refresh();}
    }
    @Override protected void onResume(){super.onResume();resumed=true;handler.post(tick);refresh();}
    @Override protected void onPause(){resumed=false;stopOperation();forgetDiscovery();if(chooser!=null){chooser.dismiss();chooser=null;}handler.removeCallbacks(tick);super.onPause();}
    @Override protected void onStop(){
        if(Prefs.prefs(this).getBoolean("lock",false)){clear("Locked session erased.");finish();}
        super.onStop();
    }
    @Override protected void onDestroy(){stopOperation();forgetDiscovery();handler.removeCallbacksAndMessages(null);survey=null;targetAddress=null;selectedAp=null;pendingExport=null;super.onDestroy();}
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus&&busy){stopOperation();forgetDiscovery();if(status!=null)message("Measurement stopped when the survey lost focus.");}
        if(status!=null)refresh();
    }
    private final Runnable tick=new Runnable(){public void run(){
        if(!resumed)return;
        if(survey!=null&&survey.expired(now()))clear("Survey expired; start a new session.");
        if(busy&&(!safe()||!permitted(chosenMethod()))){stopOperation();forgetDiscovery();message("Survey stopped: foreground, location or authorization unavailable.");}
        if(survey!=null&&(((WaylogApp)getApplication()).status!=WaylogApp.Status.OFF||((WaylogApp)getApplication()).inPrivateZone))clear("Recording or private-zone activity detected; survey erased.");
        handler.postDelayed(this,1000);
    }};
    private void message(String s){status.setText(s);}
    private void refresh(){
        if(status==null)return;
        RadioSurvey.Method m=chosenMethod();boolean selected=survey!=null&&survey.method==m;
        beaconAddress.setVisibility(m==RadioSurvey.Method.BLE_RSSI?View.VISIBLE:View.GONE);
        beaconAddress.setEnabled(!busy&&!selected);
        method.setEnabled(!busy&&!selected);
        discover.setEnabled(safe()&&!busy&&!selected);
        measure.setEnabled(safe()&&!busy&&selected);
        stationX.setEnabled(!busy);stationY.setEnabled(!busy);stationZ.setEnabled(!busy);stationFloor.setEnabled(!busy);
        calibrate.setEnabled(safe()&&!busy&&selected&&m!=RadioSurvey.Method.WIFI_RTT);
        reference.setEnabled(calibrate.isEnabled());exponent.setEnabled(calibrate.isEnabled());
        boolean exportable=safe()&&!busy&&selected&&!survey.stations.isEmpty();
        export.setEnabled(exportable&&survey.legacyXY());
        export3.setEnabled(exportable);exportPly.setEnabled(exportable);
        if(!selected){summary.setText("No selected fixed device.");plot.invalidate();return;}
        StringBuilder b=new StringBuilder("Anchor 1 · "+(m==RadioSurvey.Method.WIFI_RTT?"RTT measured distance":"RSSI signal strength")+"\n");
        for(RadioSurvey.Station s:survey.stations){
            b.append(String.format(Locale.US,"Station (%.2f, %.2f, %.2f) m · floor %d · %d fresh · %.1f %s\n",s.x,s.y,s.z,s.floor,s.samples.size(),s.median(),m==RadioSurvey.Method.WIFI_RTT?"m":"dBm"));
            if(m==RadioSurvey.Method.WIFI_RTT&&!s.samples.isEmpty())b.append(String.format(Locale.US,"  Last RTT standard deviation %.2f m\n",s.samples.get(s.samples.size()-1).sigma()));
            RadioSurvey.Range r=s.range(m,survey.calibration);if(r!=null)b.append(String.format(Locale.US,"  Range %.1f m · uncertainty %.1f m\n",r.distance(),r.sigma()));
            else if(s.samples.size()>=RadioSurvey.MIN_SAMPLES&&(m==RadioSurvey.Method.WIFI_RTT||survey.calibration!=null))b.append("  Unreliable/invalid repeated range; no estimate from this station.\n");
        }
        if(survey.singlePlane()){
            try{RadioSurvey.Estimate e=survey.estimate(now());b.append(String.format(Locale.US,"Same-plane XY estimate (%.1f, %.1f) m · rough uncertainty %.1f m\nAssumes anchor at observation height. Residual RMS %.1f m · normalized %.2f\n",e.x(),e.y(),e.uncertainty(),e.rms(),e.normalizedRms()));}
            catch(IllegalArgumentException insufficient){b.append(insufficient.getMessage()).append('\n');}
        }
        if(!survey.singlePlane()||angled.isChecked()){
            try{RadioSurvey.Estimate3 e=survey.estimate3(now());b.append(String.format(Locale.US,"3D RTT anchor estimate (%.1f, %.1f, %.1f) m · rough uncertainty %.1f m\nResidual RMS %.1f m · normalized %.2f\n",e.x(),e.y(),e.z(),e.uncertainty(),e.rms(),e.normalizedRms()));}
            catch(IllegalArgumentException insufficient){b.append(insufficient.getMessage()).append('\n');}
        }
        if(!survey.legacyXY())b.append("For XYZ or nonzero floors use the 3D JSON or PLY export.\n");
        summary.setText(b);plot.invalidate();
    }
    private void clear(String text){
        stopOperation();forgetDiscovery();if(chooser!=null){chooser.dismiss();chooser=null;}
        survey=null;targetAddress=null;selectedAp=null;pendingExport=null;beaconAddress.setText("");reference.setText("");exponent.setText("");
        stationX.setText("0");stationY.setText("0");stationZ.setText("0");stationFloor.setText("0");
        message(text);refresh();
    }
    private void forgetDiscovery(){wifiChoices.clear();choiceLabels.clear();bleDiscovered=false;}
    private void stopOperation(){
        generation++;busy=false;
        if(wifiReceiver!=null){try{unregisterReceiver(wifiReceiver);}catch(IllegalArgumentException ignored){}wifiReceiver=null;}
        if(bleScanner!=null&&bleCallback!=null){try{bleScanner.stopScan(bleCallback);}catch(RuntimeException ignored){}}
        bleScanner=null;bleCallback=null;
    }
    private int begin(String statusText){
        stopOperation();busy=true;int token=generation;message(statusText);refresh();
        handler.postDelayed(()->{if(active(token)){stopOperation();forgetDiscovery();message("No fresh response. Radios may be disabled or throttled; try again later.");refresh();}},18_000);
        return token;
    }
    private boolean active(int token){return busy&&generation==token&&safe()&&permitted(chosenMethod());}
    private void discover(){
        if(!safe()||survey!=null||!askPermissions(chosenMethod()))return;
        forgetDiscovery();
        if(chosenMethod()==RadioSurvey.Method.BLE_RSSI){
            String address=beaconAddress.getText().toString().trim().toUpperCase(Locale.US);
            if(!BluetoothAdapter.checkBluetoothAddress(address)){message("Enter the exact address from your fixed beacon's configuration. Other BLE devices are not scanned.");return;}
            scanBle(address,true,0,0,0,0);return;
        }
        scanWifi(true,0,0,0,0);
    }
    private void scanWifi(boolean discovery,double x,double y,double z,int floor){
        long start=now();
        if(start-lastWifiRequest<30_000){message("Wi-Fi scan cooldown: wait "+((30_000-(start-lastWifiRequest)+999)/1000)+" s.");return;}
        WifiManager wifi=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
        if(wifi==null||!wifi.isWifiEnabled()){message("Wi-Fi is disabled or unavailable.");return;}
        int token=begin("Waiting for a fresh Wi-Fi scan…");lastWifiRequest=start;
        wifiReceiver=new BroadcastReceiver(){public void onReceive(Context context,Intent intent){
            if(!active(token))return;
            if(!WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(intent.getAction()))return;
            if(!intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED,false)){stopOperation();message("Scan not updated. Cached results were not used.");refresh();return;}
            try{
                for(ScanResult r:wifi.getScanResults()){
                    if(!RadioSurvey.fresh(r.timestamp/1000,start,now())||r.BSSID==null)continue;
                    if(discovery){
                        if(wifiChoices.size()>=MAX_DISCOVERY)break;
                        if(chosenMethod()==RadioSurvey.Method.WIFI_RTT&&!supportsRtt(r))continue;
                        wifiChoices.putIfAbsent(r.BSSID,r);
                    }else if(r.BSSID.equals(targetAddress)){
                        boolean recorded=survey.record(x,y,z,floor,r.level,0,r.timestamp/1000,start,now());
                        stopOperation();message(recorded?"Fresh RSSI measurement accepted.":"Measurement rejected (duplicate, stale, invalid or station too close/full).");refresh();return;
                    }
                }
                stopOperation();
                if(discovery&&!wifiChoices.isEmpty())chooseWifi();
                else{forgetDiscovery();message("No fresh matching access point. Nothing recorded.");refresh();}
            }catch(RuntimeException e){stopOperation();forgetDiscovery();message("Wi-Fi scan unavailable. Check permissions.");refresh();}
        }};
        try{
            IntentFilter filter=new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
            if(Build.VERSION.SDK_INT>=33)registerReceiver(wifiReceiver,filter,Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(wifiReceiver,filter);
            if(!wifi.startScan()){stopOperation();message("Android rejected/throttled the scan. Wait and retry.");refresh();}
        }catch(RuntimeException e){stopOperation();message("Unable to scan Wi-Fi. Check permissions.");refresh();}
    }
    private boolean supportsRtt(ScanResult r){
        try{
            if(Build.VERSION.SDK_INT<28||!getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_RTT))return false;
            WifiRttManager manager=getSystemService(WifiRttManager.class);
            if(manager==null||!manager.isAvailable())return false;
            if(r.is80211mcResponder())return true;
            return Build.VERSION.SDK_INT>=35&&r.is80211azNtbResponder()&&manager.getRttCharacteristics().getBoolean(WifiRttManager.CHARACTERISTICS_KEY_BOOLEAN_NTB_INITIATOR,false);
        }catch(RuntimeException unavailable){return false;}
    }
    private void chooseWifi(){
        ArrayList<ScanResult> entries=new ArrayList<>(wifiChoices.values());
        for(ScanResult s:entries){
            String name=s.SSID==null||s.SSID.isEmpty()?"Unnamed AP":s.SSID;
            if(name.length()>60)name=name.substring(0,60);
            choiceLabels.add(name+" · "+s.BSSID.substring(Math.max(0,s.BSSID.length()-5)));
        }
        chooser=new AlertDialog.Builder(this).setTitle("Select only your authorized fixed AP")
                .setItems(choiceLabels.toArray(new String[0]),(d,index)->{
                    ScanResult r=entries.get(index);select(r.BSSID,r);
                }).setNegativeButton("Cancel",null).create();
        chooser.setOnDismissListener(d->{entries.clear();forgetDiscovery();chooser=null;refresh();});
        chooser.show();handler.postDelayed(()->{if(chooser!=null)chooser.dismiss();},30_000);
    }
    private void select(String address,ScanResult ap){
        if(!resumed||!authorized.isChecked()||!permitted(chosenMethod())||((WaylogApp)getApplication()).status!=WaylogApp.Status.OFF)return;
        targetAddress=address;selectedAp=ap;survey=new RadioSurvey(chosenMethod(),now());forgetDiscovery();beaconAddress.setText("");
        message("Anchor 1 selected. Enter measured XYZ and floor, then take fresh observations.");refresh();
    }
    private void scanBle(String address,boolean discovery,double x,double y,double z,int floor){
        BluetoothManager manager=getSystemService(BluetoothManager.class);BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
        try{bleScanner=adapter!=null&&adapter.isEnabled()?adapter.getBluetoothLeScanner():null;}
        catch(RuntimeException e){bleScanner=null;}
        if(bleScanner==null){message("Bluetooth LE unavailable or disabled.");return;}
        BluetoothLeScanner scanner=bleScanner;int token=begin("Scanning only the authorized BLE address…");bleScanner=scanner;
        long start=now();int[] accepted={0};
        bleCallback=new ScanCallback(){
            @Override public void onScanResult(int type,android.bluetooth.le.ScanResult result){
                handler.post(()->{
                    if(!active(token)||!RadioSurvey.fresh(result.getTimestampNanos()/1_000_000,start,now()))return;
                    try{
                        if(!address.equalsIgnoreCase(result.getDevice().getAddress()))return;
                        if(discovery){bleDiscovered=true;return;}
                        if(survey.record(x,y,z,floor,result.getRssi(),0,result.getTimestampNanos()/1_000_000,start,now()))accepted[0]++;
                        if(accepted[0]>=RadioSurvey.MIN_SAMPLES){stopOperation();message(accepted[0]+" fresh BLE RSSI samples accepted.");refresh();}
                    }catch(RuntimeException ignored){}
                });
            }
            @Override public void onScanFailed(int errorCode){handler.post(()->{if(active(token)){stopOperation();message("BLE scan unavailable. Android may throttle repeated scans.");refresh();}});}
        };
        try{
            scanner.startScan(Collections.singletonList(new ScanFilter.Builder().setDeviceAddress(address).build()),
                    new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),bleCallback);
            handler.postDelayed(()->{
                if(!active(token))return;stopOperation();
                if(discovery&&bleDiscovered){
                    chooser=new AlertDialog.Builder(this).setTitle("Authorized fixed BLE beacon found").setItems(new String[]{"Use fixed beacon · "+address.substring(address.length()-5)},(d,i)->select(address,null)).setNegativeButton("Cancel",null).create();
                    chooser.setOnDismissListener(d->{forgetDiscovery();chooser=null;refresh();});chooser.show();handler.postDelayed(()->{if(chooser!=null)chooser.dismiss();},30_000);
                }else{message(discovery?"No fresh advertisement from that address.":"Accepted "+accepted[0]+" fresh samples. Repeat if fewer than three.");refresh();}
            },8_000);
        }catch(RuntimeException e){stopOperation();message("Unable to scan Bluetooth. Check permission.");refresh();}
    }
    private void measure(){
        if(!safe()||survey==null||busy||!permitted(survey.method)){message("Survey unavailable; check permission and foreground status.");return;}
        try{
            double x=Double.parseDouble(stationX.getText().toString().trim()),y=Double.parseDouble(stationY.getText().toString().trim());
            double z=Double.parseDouble(stationZ.getText().toString().trim());int floor=Integer.parseInt(stationFloor.getText().toString().trim());
            if(!RadioSurvey.coordinate(x)||!RadioSurvey.coordinate(y)||!RadioSurvey.coordinate(z)||!RadioSurvey.floor(floor))throw new NumberFormatException();
            if(!survey.canMeasure(x,y,z,floor)){message("Station too close to another, floor label differs, or station limit reached.");return;}
            if(survey.method==RadioSurvey.Method.WIFI_RSSI)scanWifi(false,x,y,z,floor);
            else if(survey.method==RadioSurvey.Method.BLE_RSSI)scanBle(targetAddress,false,x,y,z,floor);
            else measureRtt(x,y,z,floor);
        }catch(NumberFormatException invalid){message("Enter finite XYZ between -500 and 500 m and an integer floor from -100 to 100.");}
    }
    private void measureRtt(double x,double y,double z,int floor){
        if(Build.VERSION.SDK_INT<28||selectedAp==null||!supportsRtt(selectedAp)){message("RTT unavailable. Choose calibrated RSSI in a new survey.");return;}
        WifiRttManager manager=getSystemService(WifiRttManager.class);long start=now();
        if(start<nextRttAllowed){message("Wait for the next fresh RTT measurement.");return;}
        nextRttAllowed=start+2000;int token=begin("Ranging only the selected fixed access point…");
        try{
            manager.startRanging(new RangingRequest.Builder().addAccessPoint(selectedAp).build(),getMainExecutor(),new RangingResultCallback(){
                @Override public void onRangingFailure(int code){if(active(token)){stopOperation();message("RTT failed/throttled; no measurement recorded.");refresh();}}
                @Override public void onRangingResults(List<RangingResult> rows){
                    if(!active(token))return;boolean recorded=false;
                    for(RangingResult r:rows){
                        try{
                            if(r.getStatus()!=RangingResult.STATUS_SUCCESS||r.getMacAddress()==null||
                                    !targetAddress.equalsIgnoreCase(r.getMacAddress().toString())||r.getNumSuccessfulMeasurements()<2)continue;
                            if(Build.VERSION.SDK_INT>=31&&!r.is80211mcMeasurement()&&
                                    (Build.VERSION.SDK_INT<35||!r.is80211azNtbMeasurement()))continue;
                            if(Build.VERSION.SDK_INT>=35&&r.is80211azNtbMeasurement()){
                                long wait=Math.min(60_000,Math.max(0,r.getMinTimeBetweenNtbMeasurementsMicros()/1000+1));
                                nextRttAllowed=Math.max(nextRttAllowed,now()+wait);
                            }
                            recorded=survey.record(x,y,z,floor,r.getDistanceMm()/1000.0,RadioSurvey.rttDeviationMeters(r.getDistanceStdDevMm()),r.getRangingTimestampMillis(),start,now());
                        }catch(RuntimeException invalid){}
                    }
                    stopOperation();message(recorded?"Fresh RTT distance accepted (repeat at this station).":"RTT rejected: stale/cached, unsuccessful or insufficient samples.");refresh();
                }
            });
        }catch(RuntimeException e){stopOperation();message("RTT unavailable. Check permission and hardware support.");refresh();}
    }
    private void calibrate(){
        if(!safe()||survey==null||survey.method==RadioSurvey.Method.WIFI_RTT)return;
        try{
            survey.calibration=new RadioSurvey.Calibration(Double.parseDouble(reference.getText().toString()),Double.parseDouble(exponent.getText().toString()));
            message("Calibration applied only to this selected fixed device.");refresh();
        }catch(IllegalArgumentException invalid){message("Use a measured 1 m reference (-100 to -10 dBm) and exponent 1.5–6.");}
    }
    static JSONObject document(RadioSurvey survey,long now) throws JSONException {
        if(survey.expired(now))throw new IllegalArgumentException("Expired survey");
        if(!survey.legacyXY())throw new IllegalArgumentException("Use 3D export for XYZ or nonzero floor data.");
            // Build an allowlisted document; no addresses, names, raw timestamps
            // or discoverable third-party devices can appear in the document.
            JSONObject doc=new JSONObject().put("schemaVersion",1).put("kind","waylogRadioSurvey")
                    .put("sessionId",survey.sessionId).put("coordinateSpace","manual-local-xy")
                    .put("origin","user-selected (0,0)").put("axes","+X right, +Y forward; same floor").put("units","m")
                    .put("anchor","Anchor 1").put("method",survey.method.name());
            if(survey.calibration!=null)doc.put("referenceDbm",survey.calibration.referenceDbm()).put("pathLossExponent",survey.calibration.exponent());
            JSONArray points=new JSONArray();
            for(RadioSurvey.Station s:survey.stations){
                JSONObject row=new JSONObject().put("x",s.x).put("y",s.y).put("freshSamples",s.samples.size())
                        .put(survey.method==RadioSurvey.Method.WIFI_RTT?"medianDistanceM":"medianRssiDbm",s.median());
                RadioSurvey.Range r=s.range(survey.method,survey.calibration);
                if(r!=null)row.put("rangeM",r.distance()).put("rangeUncertaintyM",r.sigma());
                points.put(row);
            }
            doc.put("stations",points);
            try{RadioSurvey.Estimate e=survey.estimate(now);doc.put("estimate",new JSONObject().put("x",e.x()).put("y",e.y()).put("roughUncertaintyM",e.uncertainty()).put("residualRmsM",e.rms()));}
            catch(IllegalArgumentException noEstimate){doc.put("estimate",JSONObject.NULL);}
        return doc;
    }
    static JSONObject document3(RadioSurvey survey,long now) throws JSONException {
        if(survey.expired(now))throw new IllegalArgumentException("Expired survey");
        JSONObject doc=new JSONObject().put("schemaVersion",2).put("kind","waylogRadioSurvey")
                .put("sessionId",survey.sessionId).put("coordinateSpace","manual-local-xyz")
                .put("origin","user-selected (0,0,0)").put("axes","+X right, +Y forward, +Z up")
                .put("units","m").put("floorLabels","user-entered relative integers")
                .put("sampleTime","milliseconds since survey start; not wall-clock time")
                .put("meaning","Observation station positions only, not reconstructed surfaces.")
                .put("anchor","Anchor 1").put("method",survey.method.name());
        if(survey.calibration!=null)doc.put("referenceDbm",survey.calibration.referenceDbm()).put("pathLossExponent",survey.calibration.exponent());
        boolean rtt=survey.method==RadioSurvey.Method.WIFI_RTT;
        JSONArray points=new JSONArray();
        for(RadioSurvey.Station s:survey.stations){
            JSONObject row=new JSONObject().put("x",s.x).put("y",s.y).put("z",s.z).put("floor",s.floor)
                    .put("freshSamples",s.samples.size()).put(rtt?"medianDistanceM":"medianRssiDbm",s.median())
                    .put(rtt?"distanceScatterM":"rssiScatterDb",s.scatter());
            JSONArray samples=new JSONArray();
            for(RadioSurvey.Sample v:s.samples){
                JSONObject sample=new JSONObject().put("elapsedMs",v.measuredMs()-survey.startedMs)
                        .put(rtt?"distanceM":"rssiDbm",v.value());
                if(rtt)sample.put("distanceStdDevM",v.sigma());
                samples.put(sample);
            }
            row.put("samples",samples);
            // Raw Android within-burst deviation stays in each RTT sample. The
            // aggregate solver range and conservative weight are separate fields.
            RadioSurvey.Range derived=s.range(survey.method,survey.calibration);
            if(derived!=null)row.put("rangeM",derived.distance()).put("rangeUncertaintyM",derived.sigma());
            points.put(row);
        }
        doc.put("stations",points);
        try{
            RadioSurvey.Estimate3 e=survey.estimate3(now);
            doc.put("estimate3",new JSONObject().put("x",e.x()).put("y",e.y()).put("z",e.z())
                    .put("roughUncertaintyM",e.uncertainty()).put("residualRmsM",e.rms()).put("normalizedRms",e.normalizedRms()));
        }catch(IllegalArgumentException unavailable){doc.put("estimate3",JSONObject.NULL);}
        try{
            RadioSurvey.Estimate e=survey.estimate(now);
            // An XY estimate depends on the explicit common-height assumption,
            // and never supplies an estimated Z.
            doc.put("estimateXY",new JSONObject().put("x",e.x()).put("y",e.y())
                    .put("assumption","anchor at observation height").put("roughUncertaintyM",e.uncertainty()).put("residualRmsM",e.rms()));
        }catch(IllegalArgumentException unavailable){doc.put("estimateXY",JSONObject.NULL);}
        return doc;
    }
    private void export(int format){
        if(!safe()||survey==null||busy||survey.expired(now())||survey.stations.isEmpty())return;
        try{
            pendingExport=format==0?document(survey,now()).toString(2):format==1?document3(survey,now()).toString(2):survey.ply(now());
            String filename=format==0?"waylog-radio-survey.json":format==1?"waylog-radio-observations-3d.json":"waylog-radio-observations.ply";
            String detail=format==0?"Manual XY and aggregates.":format==1?"Manual XYZ, floor labels and relative sample times/values.":"Manual XYZ station vertices, colors and aggregates. No faces or raw samples.";
            new AlertDialog.Builder(this).setTitle("Local pseudonymous survey")
                    .setMessage(detail+" No radio identifiers, absolute times or GPS coordinates. The layout can reveal private information. Choose a local file you control.")
                    .setPositiveButton("Choose file",(d,w)->{
                        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                                .setType(format==2?"application/octet-stream":"application/json").putExtra(Intent.EXTRA_TITLE,filename),EXPORT);}
                        catch(ActivityNotFoundException e){pendingExport=null;message("File picker unavailable.");}
                    }).setNegativeButton("Cancel",(d,w)->pendingExport=null).setOnCancelListener(d->pendingExport=null).show();
        }catch(JSONException|IllegalArgumentException invalid){pendingExport=null;message("Unable to prepare survey.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=EXPORT)return;
        String snapshot=pendingExport;pendingExport=null;
        if(result!=RESULT_OK||data==null||snapshot==null||data.getData()==null)return;
        try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
            if(out==null)throw new java.io.IOException();out.write(snapshot.getBytes(StandardCharsets.UTF_8));message("Pseudonymous local survey saved.");
        }catch(Exception e){message("Unable to write local survey.");}
    }

    private final class SurveyPlot extends View{
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        SurveyPlot(){super(RadioSurveyActivity.this);}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);c.drawColor(Appearance.dark(RadioSurveyActivity.this)?0xff26333e:0xffeef3f5);
            if(survey==null||survey.stations.isEmpty())return;
            boolean angle=angled.isChecked();
            RadioSurvey.Estimate e=null;RadioSurvey.Estimate3 e3=null;
            try{e3=survey.estimate3(now());}catch(IllegalArgumentException ignored){}
            if(!angle&&e3==null)try{e=survey.estimate(now());}catch(IllegalArgumentException ignored){}
            ArrayList<RadioSurvey.Point2> points=new ArrayList<>();
            double extent=1;
            for(RadioSurvey.Station s:survey.stations){
                points.add(RadioSurvey.project(s.x,s.y,s.z,angle));
                extent=Math.max(extent,Math.max(Math.abs(s.x),Math.max(Math.abs(s.y),Math.abs(s.z))));
            }
            double axisLength=Math.max(1,extent*.25);
            RadioSurvey.Point2 origin=RadioSurvey.project(0,0,0,angle);
            RadioSurvey.Point2 axisX=RadioSurvey.project(axisLength,0,0,angle);
            RadioSurvey.Point2 axisY=RadioSurvey.project(0,axisLength,0,angle);
            RadioSurvey.Point2 axisZ=RadioSurvey.project(0,0,axisLength,angle);
            ArrayList<RadioSurvey.Point2> bounds=new ArrayList<>(points);
            bounds.add(origin);bounds.add(axisX);bounds.add(axisY);if(angle)bounds.add(axisZ);
            RadioSurvey.Point2 anchor=e3!=null?RadioSurvey.project(e3.x(),e3.y(),e3.z(),angle)
                    :e!=null?RadioSurvey.project(e.x(),e.y(),0,false):null;
            double uncertainty=e3!=null?e3.uncertainty():e!=null?e.uncertainty():0;
            if(anchor!=null){
                bounds.add(new RadioSurvey.Point2(anchor.u()-uncertainty,anchor.v()-uncertainty));
                bounds.add(new RadioSurvey.Point2(anchor.u()+uncertainty,anchor.v()+uncertainty));
            }
            double minU=0,maxU=0,minV=0,maxV=0;
            for(RadioSurvey.Point2 q:bounds){minU=Math.min(minU,q.u());maxU=Math.max(maxU,q.u());minV=Math.min(minV,q.v());maxV=Math.max(maxV,q.v());}
            float margin=dp(35),scale=(float)Math.min((getWidth()-2*margin)/Math.max(1,maxU-minU),
                    (getHeight()-2*margin)/Math.max(1,maxV-minV));
            if(scale<=0)return;
            double cu=(minU+maxU)/2,cv=(minV+maxV)/2;
            java.util.function.Function<RadioSurvey.Point2,Float> px=q->getWidth()/2f+(float)(q.u()-cu)*scale,
                    py=q->getHeight()/2f+(float)(q.v()-cv)*scale;
            p.setColor(0xff8096a0);p.setStrokeWidth(dp(1));p.setTextSize(dp(12));
            drawAxis(c,origin,axisX,"+X",px,py);drawAxis(c,origin,axisY,"+Y",px,py);
            if(angle)drawAxis(c,origin,axisZ,"+Z",px,py);
            for(int i=0;i<points.size();i++){
                RadioSurvey.Station station=survey.stations.get(i);RadioSurvey.Point2 q=points.get(i);
                int[] rgb=RadioSurvey.color(survey.method,station.median());p.setColor(Color.rgb(rgb[0],rgb[1],rgb[2]));
                c.drawCircle(px.apply(q),py.apply(q),dp(8),p);
                p.setColor(Appearance.dark(RadioSurveyActivity.this)?Color.WHITE:Color.BLACK);
                c.drawText("S"+(i+1)+" F"+station.floor,px.apply(q)+dp(9),py.apply(q),p);
            }
            if(anchor!=null){
                p.setColor(0x40764dff);c.drawCircle(px.apply(anchor),py.apply(anchor),(float)uncertainty*scale,p);
                p.setColor(0xff7650ce);c.drawCircle(px.apply(anchor),py.apply(anchor),dp(7),p);
                c.drawText(e3!=null?"3D RTT estimate":"XY estimate",px.apply(anchor)+dp(10),py.apply(anchor),p);
            }
        }
        private void drawAxis(Canvas c,RadioSurvey.Point2 origin,RadioSurvey.Point2 end,String label,
                              java.util.function.Function<RadioSurvey.Point2,Float> px,
                              java.util.function.Function<RadioSurvey.Point2,Float> py){
            c.drawLine(px.apply(origin),py.apply(origin),px.apply(end),py.apply(end),p);
            c.drawText(label,px.apply(end)+dp(3),py.apply(end)-dp(3),p);
        }
    }
}
