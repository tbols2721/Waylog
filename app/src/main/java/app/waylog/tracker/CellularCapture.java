package app.waylog.tracker;

import android.annotation.SuppressLint;
import android.os.*;
import android.telephony.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Explicit foreground-only telemetry; never subscribes to call state or changes modem configuration. */
@SuppressLint("MissingPermission")
final class CellularCapture {
    static final long CACHE_INTERVAL_MS=10_000, REFRESH_INTERVAL_MS=30_000, MAX_DURATION_MS=60*60*1000L;
    private static final AtomicBoolean LEASE=new AtomicBoolean();
    interface Listener {void status(String text,CellularReading.Snapshot snapshot,CellularReading.Outcome outcome,boolean finished);}
    interface CacheReader {CellularReading.Snapshot read(CellularReading.Source source,long now);}
    private final TelephonyManager manager;
    private final CacheReader reader;
    private final CellularStore store;
    private final BooleanSupplier allowed;
    private final Listener listener;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final HandlerThread thread=new HandlerThread("Waylog-CellularLab");
    private Handler worker;
    private volatile boolean accepting;
    private boolean leased,finished,pending;
    private long start,lastManual=-REFRESH_INTERVAL_MS,snapshots;
    private int requestGeneration;
    private File file;
    private SensorArchive.Writer archive;
    private final CellularReading.Tracker tracker=new CellularReading.Tracker();
    CellularCapture(TelephonyManager manager,CellularStore store,BooleanSupplier allowed,Listener listener){
        this(manager,store,allowed,listener,(source,now)->CellularAndroid.snapshot(source,now,manager.getAllCellInfo()));
    }
    CellularCapture(TelephonyManager manager,CellularStore store,BooleanSupplier allowed,Listener listener,CacheReader reader){
        this.manager=manager;this.store=store;this.allowed=allowed;this.listener=listener;this.reader=reader;
    }
    static boolean occupied(){return LEASE.get();}
    boolean active(){return accepting;}
    void start(){accepting=true;thread.start();worker=new Handler(thread.getLooper());worker.post(this::begin);}
    void stop(String why){accepting=false;if(worker!=null)worker.post(()->finish(why));}
    void request(){if(worker!=null)worker.post(this::requestOnWorker);}
    private void update(String text,CellularReading.Snapshot snapshot,CellularReading.Outcome outcome,boolean done){
        main.post(()->listener.status(text,snapshot,outcome,done));
    }
    private boolean valid(){return accepting&&!finished&&allowed.getAsBoolean()&&SystemClock.elapsedRealtime()-start<=MAX_DURATION_MS;}
    private void begin(){
        start=SystemClock.elapsedRealtime();
        if(!valid()){finish("Not started: permission, foreground or recording status changed.");return;}
        if(!LEASE.compareAndSet(false,true)){finish("Another cellular session is finalizing.");return;}
        leased=true;
        try{
            var key=CellularStore.key(store.sessions().length==0);
            long budget=Math.min(CellularStore.SESSION_LIMIT,CellularStore.TOTAL_LIMIT-store.used());
            file=store.create();archive=new SensorArchive.Writer(new FileOutputStream(file),key,CellularStore.id(file),budget);
            long before=SystemClock.elapsedRealtime(),utc=System.currentTimeMillis(),after=SystemClock.elapsedRealtime();
            JSONObject header=new JSONObject().put("kind","session").put("schema","waylog-cellular-lab-jsonl-v1").put("sessionId",CellularStore.id(file))
                    .put("anchorElapsedRealtimeMs",before+(after-before)/2).put("anchorUtcMs",utc).put("anchorReadWindowMs",after-before)
                    .put("clock","Approximate monotonic-to-wall-time anchor. CellInfo modem timestamp is elapsedRealtime, not a tower location or exact measurement time.")
                    .put("scope","Cache reads may include all radios without SIM attribution; explicit refresh uses default subscription. No subscriber or device IDs, GPS or network traffic.")
                    .put("timingAdvance","LTE raw index 0–1282; NR raw 3GPP T_A command index 0–3846 (despite API name), neither is physical distance.")
                    .put("freshnessThresholdMs",CellularReading.FRESH_MS)
                    .put("cacheIntervalMs",Build.VERSION.SDK_INT>=29?CACHE_INTERVAL_MS:JSONObject.NULL)
                    .put("refreshCooldownMs",REFRESH_INTERVAL_MS);
            if(!archive.line(header.toString(),false))throw new IOException("Quota");archive.flushChunk();
            if(!valid()){finish("Stopped before first observation");return;}
            if(Build.VERSION.SDK_INT<29)lastManual=start;
            cacheRead();
            // Q+ getAllCellInfo reads existing platform cache, not a new modem request.
            if(Build.VERSION.SDK_INT>=29)worker.postDelayed(poll,CACHE_INTERVAL_MS);
            else worker.postDelayed(legacyWatch,1000);
        }catch(Exception e){finish("Unable to initialize encrypted cellular archive");}
    }
    private final Runnable poll=new Runnable(){public void run(){
        if(!valid()){finish("Stopped: foreground, permission, privacy or time limit");return;}
        cacheRead();
        if(valid())worker.postDelayed(this,CACHE_INTERVAL_MS);
    }};
    private final Runnable legacyWatch=new Runnable(){public void run(){
        if(!valid()){finish("Stopped: foreground, permission, privacy or time limit");return;}
        worker.postDelayed(this,1000);
    }};
    private void cacheRead(){
        if(!valid())return;
        CellularReading.Source source=Build.VERSION.SDK_INT>=29?CellularReading.Source.CACHE_ALL_RADIOS_UNATTRIBUTED:CellularReading.Source.LEGACY_EXPLICIT_ALL_RADIOS_UNATTRIBUTED;
        try{
            received(reader.read(source,SystemClock.elapsedRealtime()));
        }catch(SecurityException denied){finish("Precise location permission or location services unavailable");}
        catch(RuntimeException unavailable){received(source,null);}
    }
    private void requestOnWorker(){
        if(!valid())return;
        long now=SystemClock.elapsedRealtime();
        if(pending||now-lastManual<REFRESH_INTERVAL_MS){update("Refresh cooldown or existing request pending. Cached readings are not new measurements.",null,null,false);return;}
        lastManual=now;
        if(Build.VERSION.SDK_INT<29){cacheRead();return;}
        pending=true;final int token=++requestGeneration;
        try{
            manager.requestCellInfoUpdate(command->{Handler h=worker;if(h!=null&&accepting)h.post(command);},new TelephonyManager.CellInfoCallback(){
                @Override public void onCellInfo(List<CellInfo> raw){
                    if(!valid()||!pending||token!=requestGeneration)return;
                    pending=false;received(CellularReading.Source.DEFAULT_SUBSCRIPTION_REFRESH,raw);
                }
                @Override public void onError(int code,Throwable detail){
                    if(!valid()||!pending||token!=requestGeneration)return;
                    pending=false;received(CellularReading.Source.DEFAULT_SUBSCRIPTION_REFRESH,null);
                }
            });
            update("Requested a default-subscription update. Android may rate-limit or return cached data.",null,null,false);
            worker.postDelayed(()->{if(valid()&&pending&&token==requestGeneration){
                pending=false;requestGeneration++;update("Refresh timed out; no fresh claim made.",null,null,false);
            }},20_000);
        }catch(SecurityException denied){pending=false;finish("Precise location permission unavailable");}
        catch(RuntimeException unavailable){pending=false;received(CellularReading.Source.DEFAULT_SUBSCRIPTION_REFRESH,null);}
    }
    private void received(CellularReading.Source source,List<CellInfo> raw){
        received(CellularAndroid.snapshot(source,SystemClock.elapsedRealtime(),raw));
    }
    private void received(CellularReading.Snapshot snapshot){
        if(!valid())return;
        CellularReading.Outcome outcome=tracker.observe(snapshot);
        try{
            if(!valid())return;
            if(outcome.changed()){
                if(!archive.line(CellularAndroid.document(snapshot,outcome).toString(),false)){finish("Archive quota reached; saved observations retained");return;}
                archive.flushChunk();snapshots++;
            }
            update((snapshot.unavailable()?"Cell information unavailable (not proof of no service)":snapshot.cells().isEmpty()?"No cells returned (not proof of no service)":
                    outcome.changed()?"Observed snapshot saved":"Repeated cached snapshot · not saved again")+" · "+snapshots+" saved",snapshot,outcome,false);
        }catch(Exception e){finish("Encrypted write failed; authenticated chunks retained");}
    }
    private void finish(String why){
        if(finished)return;finished=true;accepting=false;pending=false;requestGeneration++;
        if(worker!=null){worker.removeCallbacks(poll);worker.removeCallbacks(legacyWatch);}
        boolean complete=false;
        if(archive!=null){
            boolean finalLine=false;
            try{
                JSONObject summary=new JSONObject().put("kind","summary").put("reason",why)
                        .put("savedSnapshots",snapshots).put("endElapsedRealtimeMs",SystemClock.elapsedRealtime());
                finalLine=archive.line(summary.toString(),true);
            }catch(Exception ignored){}
            try{archive.close();complete=finalLine;}catch(IOException ignored){}
            archive=null;
        }
        if(complete&&file!=null)try{store.complete(file);}catch(IOException ignored){complete=false;}
        if(leased)LEASE.set(false);leased=false;
        update(why+(file==null?"":complete?" · encrypted session retained":" · partial encrypted file retained"),null,null,true);
        thread.quitSafely();
    }
}
