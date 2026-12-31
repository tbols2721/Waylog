package app.waylog.tracker;
import android.hardware.*;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** A single worker handles sensor callbacks and bounded encrypted chunk IO. */
final class SensorLabCapture implements SensorEventListener {
    interface Listener {void status(String text,boolean finished);}
    private static final java.util.concurrent.atomic.AtomicBoolean LEASE=new java.util.concurrent.atomic.AtomicBoolean();
    private boolean leased;
    private final SensorManager manager;
    private final SensorLabStore store;
    private final List<Sensor> selection;
    private final int hz;
    private final BooleanSupplier permitted;
    private final Listener listener;
    private final HandlerThread thread=new HandlerThread("Waylog-SensorLab");
    private final Handler main=new Handler(Looper.getMainLooper());
    private Handler worker;
    private final Map<Sensor,Stats> selected=new IdentityHashMap<>();
    private volatile boolean accepting;
    private boolean finished;
    private SensorArchive.Writer archive;
    private File file;
    private long allSamples,firstFlush,firstDisplay,anchorNs,anchorUtc;
    private int notRegistered;
    private String issue;
    static final class Stats {
        final int id;
        final Sensor sensor;
        long first,last,count,rejected,gaps;
        boolean registered;
        Stats(int id,Sensor sensor){this.id=id;this.sensor=sensor;}
        JSONObject summary()throws JSONException {
            double rate=(count>1&&last>first)?(count-1)*1e9/(last-first):Double.NaN;
            return new JSONObject().put("sensorId",id).put("registered",registered).put("sampleCount",count)
                .put("firstEventNs",count==0?JSONObject.NULL:first).put("lastEventNs",count==0?JSONObject.NULL:last)
                .put("actualHz",Double.isFinite(rate)?rate:JSONObject.NULL)
                .put("rejectedCallbacks",rejected).put("estimatedCadenceGaps",sensor.getReportingMode()==Sensor.REPORTING_MODE_CONTINUOUS?gaps:JSONObject.NULL);
        }
    }
    SensorLabCapture(SensorManager manager,SensorLabStore store,List<Sensor> selected,int hz,BooleanSupplier permitted,Listener listener) {
        this.manager=manager;this.store=store;selection=new ArrayList<>(selected);this.hz=hz;this.permitted=permitted;this.listener=listener;
    }
    void start(){
        accepting=true;thread.start();worker=new Handler(thread.getLooper());worker.post(this::begin);
    }
    void stop(String why){
        accepting=false;
        if(worker!=null)worker.post(()->finish(why));
    }
    boolean active(){return accepting;}
    static boolean occupied(){return LEASE.get();}
    private void update(String text,boolean done){main.post(()->listener.status(text,done));}
    private void begin(){
        if(!accepting||!permitted.getAsBoolean()){finish("Not started");return;}
        if(!LEASE.compareAndSet(false,true)){finish("Another sensor recording is finalizing");return;}
        leased=true;
        try {
            long budget=Math.min(SensorArchive.SESSION_LIMIT,SensorArchive.TOTAL_LIMIT-store.used());
            javax.crypto.SecretKey key=SensorLabStore.key(store.sessions().length==0);
            file=store.create();
            archive=new SensorArchive.Writer(new FileOutputStream(file),key,SensorLabStore.id(file),budget);
            // Wall time and monotonic anchors define an approximate mapping; do not rewrite sensor timestamps.
            anchorNs=SystemClock.elapsedRealtimeNanos();anchorUtc=System.currentTimeMillis();
            JSONArray catalog=new JSONArray();int id=0;
            for(Sensor s:selection){
                Stats stats=new Stats(++id,s);selected.put(s,stats);
                catalog.put(SensorCatalog.describe(s,id,hz));
            }
            JSONObject header=new JSONObject().put("kind","session").put("schema","waylog-sensor-lab-jsonl-v1")
                .put("sessionId",SensorLabStore.id(file)).put("anchorElapsedRealtimeNs",anchorNs).put("anchorUtcMs",anchorUtc)
                .put("requestedHz",hz).put("gapDefinition","Continuous sensors: elapsed > 3 times the greater of requested interval and advertised minimum delay. Estimate, not hardware drop counter.")
                .put("clock","SensorEvent.timestamp: monotonic nanoseconds on the elapsedRealtime clock; arrivalElapsedRealtimeNs is callback arrival.")
                .put("sensorCatalog",catalog);
            if(!archive.line(header.toString(),false))throw new IOException("Storage quota");
            archive.flushChunk();
            int period=1_000_000/hz;
            for(Sensor s:selection) {
                Stats stats=selected.get(s);
                if(!accepting||!permitted.getAsBoolean())break;
                try{stats.registered=manager.registerListener(this,s,period,worker);}catch(RuntimeException unavailable){stats.registered=false;}
                if(!stats.registered)notRegistered++;
            }
            if(notRegistered==selection.size()){finish("No selected sensors could register");return;}
            firstFlush=firstDisplay=SystemClock.elapsedRealtime();
            if(!accepting){finish("Stopped before capture");return;}
            update("Recording · "+(selection.size()-notRegistered)+" sensors · "+notRegistered+" unavailable",false);
        }catch(Exception e){issue="Unable to initialize sensor archive or key";finish(issue);}
    }
    @Override public void onSensorChanged(SensorEvent event){
        if(!accepting||finished)return;
        if(!permitted.getAsBoolean()){stop("Permission lost or GPS started");return;}
        Stats stats=selected.get(event.sensor);
        if(stats==null||!stats.registered)return;
        long nowNs=SystemClock.elapsedRealtimeNanos(),stamp=event.timestamp;
        if(stamp<anchorNs||stamp<=stats.last||stamp>nowNs||event.values==null||event.values.length>64){stats.rejected++;return;}
        try{
            JSONArray values=new JSONArray();
            for(float v:event.values)values.put(Float.isFinite(v)?v:Float.toString(v));
            JSONObject sample=new JSONObject().put("kind","sample").put("sensorId",stats.id)
                .put("eventElapsedRealtimeNs",stamp).put("arrivalElapsedRealtimeNs",nowNs)
                .put("accuracy",event.accuracy).put("values",values);
            if(!archive.line(sample.toString(),false)){stop("Sensor session or total storage limit reached; saved data kept");return;}
            if(stats.count==0)stats.first=stamp;
            long expected=Math.max(1_000_000_000L/hz,Math.max(0L,stats.sensor.getMinDelay())*1000L);
            if(stats.count>0&&stats.sensor.getReportingMode()==Sensor.REPORTING_MODE_CONTINUOUS&&stamp-stats.last>3*expected)stats.gaps++;
            stats.last=stamp;stats.count++;allSamples++;
            long now=SystemClock.elapsedRealtime();
            if(now-firstFlush>=2000){archive.flushChunk();firstFlush=now;}
            if(now-firstDisplay>=1000){firstDisplay=now;update("Recording · "+allSamples+" raw samples · "+archive.bytes()/1024+" KiB",false);}
        }catch(Exception e){issue="Sensor archive write failed; authenticated chunks retained";stop(issue);}
    }
    @Override public void onAccuracyChanged(Sensor s,int accuracy) { /* Raw event accuracy saved with every reading. */ }
    private void finish(String reason) {
        if(finished)return;finished=true;accepting=false;manager.unregisterListener(this);
        String message=reason;
        if(archive!=null){
            try{
                JSONArray counters=new JSONArray();
                for(Stats s:selected.values())counters.put(s.summary());
                JSONObject end=new JSONObject().put("kind","summary").put("reason",reason)
                    .put("stopElapsedRealtimeNs",SystemClock.elapsedRealtimeNanos()).put("sampleCount",allSamples)
                    .put("notRegistered",notRegistered).put("stats",counters);
                boolean wrote=issue==null&&archive.line(end.toString(),true);
                archive.close();archive=null;
                if(wrote)store.complete(file);else message+=" · Partial encrypted archive retained";
            }catch(Exception e){
                message+=" · Partial encrypted archive retained";
                if(archive!=null)try{archive.close();}catch(IOException ignored){}
                archive=null;
            }
        }
        if(leased){LEASE.set(false);leased=false;}
        update(message+" · "+allSamples+" samples",true);thread.quitSafely();
    }
}
