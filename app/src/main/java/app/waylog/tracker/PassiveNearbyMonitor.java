package app.waylog.tracker;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Only observations delivered by Android. No initiating Wi-Fi scan or non-opportunistic BLE scan. */
@SuppressLint("MissingPermission")
final class PassiveNearbyMonitor {
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final boolean continuous;
    private final Runnable finished;
    private NearbyObservations observations;
    private long started,bleLast=-1,wifiLast=-1;
    private BluetoothLeScanner scanner;
    private ScanCallback callback;
    private BroadcastReceiver wifiReceiver;
    private boolean running,bleListening,wifiListening;
    private String bleStatus="Off",wifiStatus="Off";
    private PrivacyMonitorReports.Report summary;
    private final ArrayList<PrivacyMonitorReports.Sample> samples=new ArrayList<>();
    private int lastWindow=-1;
    PassiveNearbyMonitor(Context c,boolean continuous,Runnable finished){
        context=c.getApplicationContext();this.continuous=continuous;this.finished=finished;
    }
    static boolean granted(Context c,String permission){return c.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;}
    static String[] missing(Context c,boolean continuous){
        ArrayList<String> names=new ArrayList<>();
        if(!granted(c,Manifest.permission.ACCESS_FINE_LOCATION)){
            names.add(Manifest.permission.ACCESS_FINE_LOCATION);names.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if(Build.VERSION.SDK_INT>=31){
            if(!granted(c,Manifest.permission.BLUETOOTH_SCAN))names.add(Manifest.permission.BLUETOOTH_SCAN);
            if(!granted(c,Manifest.permission.BLUETOOTH_CONNECT))names.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if(continuous&&Build.VERSION.SDK_INT>=33&&!granted(c,Manifest.permission.POST_NOTIFICATIONS))
            names.add(Manifest.permission.POST_NOTIFICATIONS);
        return names.toArray(new String[0]);
    }
    static boolean locationEnabled(Context c){
        LocationManager manager=c.getSystemService(LocationManager.class);
        if(manager==null)return false;
        try{return Build.VERSION.SDK_INT>=28?manager.isLocationEnabled():
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER)||manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);}
        catch(RuntimeException unavailable){return false;}
    }
    boolean start(){
        if(running||missing(context,continuous).length!=0||!locationEnabled(context))return false;
        started=SystemClock.elapsedRealtime();
        observations=new NearbyObservations(started,continuous?NearbyObservations.CONTINUOUS_MS:NearbyObservations.SESSION_MS);running=true;lastWindow=-1;samples.clear();
        startBle();startWifi();
        if(!bleListening&&!wifiListening){stop(false);return false;}
        main.postDelayed(tick,1000);return true;
    }
    private void startBle(){
        try{
            BluetoothManager manager=context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
            scanner=adapter==null||!adapter.isEnabled()?null:adapter.getBluetoothLeScanner();
            if(scanner==null){bleStatus="Bluetooth unavailable or off";return;}
            callback=new ScanCallback(){
                @Override public void onScanResult(int type,ScanResult result){
                    main.post(()->{if(callback==this)acceptBle(result);});
                }
                @Override public void onBatchScanResults(List<ScanResult> results){
                    main.post(()->{if(callback!=this)return;for(int i=0;i<Math.min(512,results.size());i++)acceptBle(results.get(i));});
                }
                @Override public void onScanFailed(int code){
                    main.post(()->{if(callback!=this)return;stopBle();bleStatus="Opportunistic BLE unavailable (Android error "+code+")";});
                }
            };
            // Official API: passively listen for other scan results without starting a BLE scan.
            // Never fall back to low-power, balanced or low-latency modes.
            ScanSettings settings=new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_OPPORTUNISTIC).build();
            scanner.startScan(Collections.emptyList(),settings,callback);
            bleListening=true;bleStatus="Listening to Android BLE observations";
        }catch(RuntimeException unavailable){stopBle();bleStatus="Opportunistic BLE unavailable";}
    }
    private void acceptBle(ScanResult result){
        if(!running||!bleListening||result==null||!permissionsRemain())return;
        try{
            long now=SystemClock.elapsedRealtime();
            rotateIfNeeded(now);
            if(observations!=null&&observations.observe(NearbyObservations.Source.BLE,
                    result.getDevice().getAddress(),result.getTimestampNanos()/1_000_000L,now))bleLast=now;
        }catch(RuntimeException unavailable){stopBle();bleStatus="BLE observer unavailable";}
    }
    private void startWifi(){
        if(Build.VERSION.SDK_INT<29){wifiStatus="Passive Wi-Fi delivery requires Android 10+";return;}
        WifiManager manager=context.getSystemService(WifiManager.class);
        if(manager==null||!granted(context,Manifest.permission.ACCESS_WIFI_STATE)){wifiStatus="Wi-Fi observation unavailable";return;}
        wifiReceiver=new BroadcastReceiver(){
            @Override public void onReceive(Context c,Intent i){
                if(!running||!wifiListening||!WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(i.getAction())
                        ||!i.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED,false)||!permissionsRemain())return;
                try{
                    long now=SystemClock.elapsedRealtime();rotateIfNeeded(now);
                    if(observations==null)return;
                    // Only OS-completed fresh results; no getScanResults on startup and never startScan().
                    List<android.net.wifi.ScanResult> results=manager.getScanResults();
                    for(int n=0;n<Math.min(512,results.size());n++){
                        android.net.wifi.ScanResult r=results.get(n);
                        if(observations.observe(NearbyObservations.Source.WIFI,r.BSSID,r.timestamp/1000L,now))wifiLast=now;
                    }
                }catch(RuntimeException unavailable){stopWifi();wifiStatus="Wi-Fi results unavailable from Android";}
            }
        };
        try{
            IntentFilter filter=new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
            if(Build.VERSION.SDK_INT>=33)context.registerReceiver(wifiReceiver,filter,Context.RECEIVER_NOT_EXPORTED);
            else context.registerReceiver(wifiReceiver,filter);
            wifiListening=true;wifiStatus="Listening for Android Wi-Fi scan completions";
        }catch(RuntimeException unavailable){wifiReceiver=null;wifiStatus="Wi-Fi completion observer unavailable";}
    }
    private boolean permissionsRemain(){
        return missing(context,continuous).length==0&&locationEnabled(context)
                &&(!continuous||PrivacyMonitorService.canNotify(context));
    }
    private void rotateIfNeeded(long now){
        if(observations==null||observations.active(now))return;
        if(continuous&&running){
            // Each rolling window uses a fresh random key, and no previous identities survive.
            observations.clear();observations=new NearbyObservations(now,NearbyObservations.CONTINUOUS_MS);started=now;bleLast=wifiLast=-1;samples.clear();lastWindow=-1;
        }
    }
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(!running)return;
            long now=SystemClock.elapsedRealtime();
            if(!permissionsRemain()||!bleListening&&!wifiListening){stop(false);finished.run();return;}
            if(!continuous&&now-started>=NearbyObservations.SESSION_MS){stop(true);finished.run();return;}
            rotateIfNeeded(now);sample(now);
            main.postDelayed(this,1000);
        }
    };
    private void sample(long now){
        if(observations==null)return;
        long elapsed=observations.elapsed(now)/1000;int window=(int)(elapsed/(continuous?60:10));
        if(window==lastWindow||samples.size()>=(continuous?15:12))return;
        lastWindow=window;
        NearbyObservations.Counts b=observations.counts(NearbyObservations.Source.BLE,now),
                w=observations.counts(NearbyObservations.Source.WIFI,now);
        samples.add(new PrivacyMonitorReports.Sample(elapsed,bleListening,wifiListening,b.recent(),b.repeated(),
                w.recent(),w.repeated(),bleLast<0?-1:Math.max(0,(now-bleLast)/1000),
                wifiLast<0?-1:Math.max(0,(now-wifiLast)/1000)));
    }
    boolean running(){return running;}
    PrivacyMonitorReports.Report snapshot(){
        if(observations==null)return summary;
        long now=SystemClock.elapsedRealtime();rotateIfNeeded(now);
        return new PrivacyMonitorReports.Report(observations.elapsed(now)/1000,bleListening,wifiListening,
                observations.counts(NearbyObservations.Source.BLE,now),observations.counts(NearbyObservations.Source.WIFI,now),
                bleLast<0?-1:Math.max(0,(now-bleLast)/1000),wifiLast<0?-1:Math.max(0,(now-wifiLast)/1000),new ArrayList<>(samples));
    }
    String status(){
        if(!running)return "Observation stopped";
        long now=SystemClock.elapsedRealtime();
        return bleStatus+" · "+age(bleLast,now)+"\n"+wifiStatus+" · "+age(wifiLast,now);
    }
    private static String age(long last,long now){
        if(last<0)return "No fresh observations yet";
        long seconds=Math.max(0,(now-last)/1000);
        return seconds+" seconds since last fresh observation"+(seconds>=45?" · Delivery may be paused":"");
    }
    void clearWindow(){
        summary=null;bleLast=wifiLast=-1;samples.clear();lastWindow=-1;
        if(observations!=null){observations.clear();observations=null;}
        if(running){started=SystemClock.elapsedRealtime();observations=new NearbyObservations(started,continuous?NearbyObservations.CONTINUOUS_MS:NearbyObservations.SESSION_MS);}
    }
    void stop(boolean keepSummary){
        summary=keepSummary?snapshot():null;
        running=false;main.removeCallbacks(tick);
        stopBle();
        stopWifi();
        if(observations!=null)observations.clear();
        observations=null;bleLast=wifiLast=-1;samples.clear();lastWindow=-1;
    }
    private void stopWifi(){
        if(wifiReceiver!=null){try{context.unregisterReceiver(wifiReceiver);}catch(RuntimeException ignored){}}
        wifiReceiver=null;wifiListening=false;
    }
    private void stopBle(){
        ScanCallback cb=callback;callback=null;bleListening=false;
        if(scanner!=null&&cb!=null)try{scanner.stopScan(cb);}catch(RuntimeException ignored){}
        scanner=null;
    }
}
