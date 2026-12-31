package app.waylog.tracker;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.UUID;

/** One explicitly chosen peripheral; live measurements only, separate from canonical GPS. */
@SuppressLint("MissingPermission")
final class BleFitness {
    static final UUID HR_SERVICE=id(0x180D), CSC_SERVICE=id(0x1816), HR=id(0x2A37), CSC=id(0x2A5B), CCCD=id(0x2902);
    static final String ADDRESS="fitness.ble.address", NAME="fitness.ble.name", WHEEL="fitness.ble.wheel-mm";
    private static final long STALE=15_000, CONNECT_TIMEOUT=20_000;
    private final WaylogApp app;
    private BluetoothGatt connection;
    private final ArrayDeque<BluetoothGattDescriptor> subscriptions=new ArrayDeque<>();
    private FitnessPackets.Cycling cycling=new FitnessPackets.Cycling();
    private String address="";
    private long attempt, heartAt,wheelAt,crankAt,cyclingAt;
    private int heart=-1;
    private double wheel=Double.NaN, crank=Double.NaN;
    private String status="Off";
    BleFitness(WaylogApp app){this.app=app;}
    private static UUID id(int shortId){return UUID.fromString(String.format(java.util.Locale.ROOT,"0000%04x-0000-1000-8000-00805f9b34fb",shortId));}
    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT<31 || c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;
    }
    static BluetoothAdapter adapter(Context c){
        BluetoothManager manager=c.getSystemService(BluetoothManager.class);
        return manager==null?null:manager.getAdapter();
    }
    boolean selected(){return !Prefs.prefs(app).getString(ADDRESS,"").isEmpty();}
    boolean wanted(){return !Prefs.prefs(app).getString(ADDRESS,"").isEmpty()&&allowed(app);}
    void tick() {
        String selected=Prefs.prefs(app).getString(ADDRESS,"");
        if(selected.isEmpty()||!allowed(app)){stop(selected.isEmpty()?"Off":"Bluetooth permission unavailable");return;}
        if(!selected.equals(address)){stop("Not connected");address=selected;attempt=0;}
        long now=SystemClock.elapsedRealtime();
        if(connection!=null&&status.equals("Connecting")&&now-attempt>CONNECT_TIMEOUT){close();status="Connection timed out";}
        if(connection==null && (attempt==0||now-attempt>60_000)){
            attempt=now;
            try{
                BluetoothAdapter adapter=adapter(app);
                if(adapter==null||!adapter.isEnabled()||!BluetoothAdapter.checkBluetoothAddress(address)){
                    status="Bluetooth unavailable";
                } else {
                    status="Connecting";
                    connection=adapter.getRemoteDevice(address).connectGatt(app,false,callback,BluetoothDevice.TRANSPORT_LE);
                    if(connection==null) status="Sensor unavailable";
                }
            }catch(RuntimeException unavailable){status="Sensor unavailable";close();}
        }
        display(now);
    }
    private void display(long now){
        app.fitnessLiveAt=now;
        app.fitnessLive=status+"\nHeart rate: "+(heart>=0&&now-heartAt<STALE?heart+" bpm":"Unavailable")+
                " · Cadence: "+(Double.isFinite(crank)&&now-crankAt<STALE?Math.round(crank)+" rpm":"Unavailable")+
                "\nWheel speed: "+(Double.isFinite(wheel)&&now-wheelAt<STALE?Units.current().speed(wheel):"Unavailable");
    }
    private void close(){
        BluetoothGatt old=connection;connection=null;subscriptions.clear();
        cycling=new FitnessPackets.Cycling();heart=-1;wheel=crank=Double.NaN;heartAt=wheelAt=crankAt=cyclingAt=0;
        if(old!=null){try{old.disconnect();}catch(RuntimeException ignored){}try{old.close();}catch(RuntimeException ignored){}}
    }
    void stop(String label){
        close();address="";attempt=0;status=label;display(SystemClock.elapsedRealtime());
    }
    private void enqueue(BluetoothGatt g,UUID service,UUID characteristic){
        BluetoothGattService s=g.getService(service);
        BluetoothGattCharacteristic c=s==null?null:s.getCharacteristic(characteristic);
        if(c==null||!g.setCharacteristicNotification(c,true))return;
        BluetoothGattDescriptor d=c.getDescriptor(CCCD);
        if(d!=null) subscriptions.add(d);
    }
    private void next(BluetoothGatt g){
        BluetoothGattDescriptor d=subscriptions.poll();
        if(d==null){status="Connected · waiting for supported readings";display(SystemClock.elapsedRealtime());return;}
        boolean ok;
        byte[] value=(d.getCharacteristic().getProperties()&BluetoothGattCharacteristic.PROPERTY_INDICATE)!=0
                ?BluetoothGattDescriptor.ENABLE_INDICATION_VALUE:BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
        if(Build.VERSION.SDK_INT>=33) ok=g.writeDescriptor(d,value)==BluetoothStatusCodes.SUCCESS;
        else {d.setValue(value);ok=g.writeDescriptor(d);}
        if(!ok) next(g);
    }
    private void safely(BluetoothGatt g,Runnable work){
        app.main.post(()->{if(g!=connection)return;
            if(!allowed(app)){stop("Bluetooth permission unavailable");return;}
            try{work.run();}catch(RuntimeException e){close();status="Sensor unavailable";display(SystemClock.elapsedRealtime());}
        });
    }
    private final BluetoothGattCallback callback=new BluetoothGattCallback(){
        @Override public void onConnectionStateChange(BluetoothGatt g,int code,int state){
            safely(g,()->{
                if(code!=BluetoothGatt.GATT_SUCCESS||state==BluetoothProfile.STATE_DISCONNECTED){
                    close();status="Disconnected";display(SystemClock.elapsedRealtime());
                }else if(state==BluetoothProfile.STATE_CONNECTED&&!g.discoverServices()){
                    close();status="Service discovery failed";display(SystemClock.elapsedRealtime());
                }
            });
        }
        @Override public void onServicesDiscovered(BluetoothGatt g,int code){
            safely(g,()->{
                if(code!=BluetoothGatt.GATT_SUCCESS){close();status="Service discovery failed";display(SystemClock.elapsedRealtime());return;}
                enqueue(g,HR_SERVICE,HR);enqueue(g,CSC_SERVICE,CSC);
                if(subscriptions.isEmpty()){close();status="No supported fitness service";display(SystemClock.elapsedRealtime());return;}
                next(g);
            });
        }
        @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int code){safely(g,()->next(g));}
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){received(g,c.getUuid(),c.getValue());}
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){received(g,c.getUuid(),value);}
    };
    private void received(BluetoothGatt g,UUID characteristic,byte[] value){
        byte[] copy=value==null?null:value.clone();
        safely(g,()->{
            long now=SystemClock.elapsedRealtime();
            if(HR.equals(characteristic)){
                heart=FitnessPackets.heart(copy);heartAt=now;
            }else if(CSC.equals(characteristic)){
                if(cyclingAt>0&&now-cyclingAt>STALE){cycling=new FitnessPackets.Cycling();wheel=crank=Double.NaN;}
                cyclingAt=now;
                int mm=Prefs.prefs(app).getInt(WHEEL,0);
                double circumference=mm>=1000&&mm<=3500?mm/1000.0:Double.NaN;
                if(cycling.accept(copy,circumference)){
                    if(cycling.wheelUpdated){wheel=cycling.speed;wheelAt=now;}
                    if(cycling.crankUpdated){crank=cycling.cadence;crankAt=now;}
                    if(!Double.isFinite(cycling.speed))wheel=Double.NaN;
                    if(!Double.isFinite(cycling.cadence))crank=Double.NaN;
                }
            }
            status="Connected";display(now);
        });
    }
}
