package app.waylog.tracker;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.location.LocationRequest;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import static app.waylog.tracker.WaylogApp.Status;

public final class TrackingService extends Service implements LocationListener {
    static final String ARM="app.waylog.tracker.ARM", START="app.waylog.tracker.START";
    private boolean smart;
    private Location observed;
    private final SmartGate gate=new SmartGate();
    private final android.content.BroadcastReceiver shutdownSignal=new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context,Intent intent) {
            if (Intent.ACTION_SHUTDOWN.equals(intent.getAction()) && active && !smart && settings.getBoolean("resume",false))
                settings.edit().putInt("resumeFromBoot",BootReceiver.boot(context)).commit();
        }
    };
    static boolean canShow(android.content.Context c) {
        NotificationManager n=c.getSystemService(NotificationManager.class);
        NotificationChannel ch=n.getNotificationChannel(CHANNEL);
        return n.areNotificationsEnabled() && (ch==null || ch.getImportance()!=NotificationManager.IMPORTANCE_NONE);
    }
    static final String STOP = "app.waylog.tracker.STOP";
    private static final String CHANNEL = "recording";
    private static final int NOTIFICATION = 10;
    private WaylogApp app;
    private LocationManager gps;
    private NotificationManager notifications;
    private FieldAlerts alerts;
    private ProgressCoach coach;
    private BleFitness ble;
    private boolean extrasAllowed,connectedForeground;
    private long extrasEpoch;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener extrasSettings=(p,key)->{
        if(coach!=null&&!coach.enabled())coach.stop();
        if(ble!=null&&!ble.selected())ble.stop("Off");
    };
    private void pauseExtras(String reason){
        extrasEpoch++;
        coach.pause();ble.stop(reason);
    }
    private long session;
    private long startElapsedNs;
    private long lastElapsedNs;
    private boolean active;
    private int seconds;
    private boolean adaptive, gap;
    private Pedometer stepSensor;
    private long nextPrune;
    private Location previous;
    private String loadedPlaces;
    private java.util.List<Journey.Place> zones;
    private Sampling motion = new Sampling();
    private android.content.SharedPreferences settings;
    private void count(String name) {
        app.counters.increment(name, SystemClock.elapsedRealtime());
    }

    @Override public void onCreate() {
        super.onCreate();
        app = (WaylogApp) getApplication();
        settings=Prefs.prefs(this);
        registerReceiver(shutdownSignal,new android.content.IntentFilter(Intent.ACTION_SHUTDOWN));
        alerts=new FieldAlerts(this);
        coach=new ProgressCoach(this);ble=new BleFitness(app);
        settings.registerOnSharedPreferenceChangeListener(extrasSettings);
        stepSensor=new Pedometer(this);
        gps = getSystemService(LocationManager.class);
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,
                "GPS recording", NotificationManager.IMPORTANCE_LOW));
    }

    private Notification notification(Status state) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, TrackingService.class)
                .setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        String text = app.inPrivateZone ? "Private zone · no points saved" : switch (state) {
            case NO_GPS -> "Location is off. Turn it on to resume.";
            case WAITING -> smart && !gate.moving ? "Armed · waiting for movement" : "Waiting for a GPS signal";
            default -> "GPS interval · " + PowerLog.label(seconds);
        };
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_route).setContentTitle(smart ? "Waylog smart recording" : "Waylog tracking is on")
                .setContentText(text).setContentIntent(open).setOngoing(true)
                .setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE)
                .setColor(getColor(R.color.waylog_blue)).setShowWhen(false)
                .addAction(new Notification.Action.Builder(null, "Stop tracking", stop).build());
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return builder.build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            shutdown();
            return START_NOT_STICKY;
        }
        if (!active) {
            // A config refresh, system sticky restart or stale pending intent is not user consent.
            if (intent==null || (!ARM.equals(intent.getAction()) && !START.equals(intent.getAction()))) {
                shutdown();return START_NOT_STICKY;
            }
            smart=ARM.equals(intent.getAction());
            extrasAllowed=!intent.getBooleanExtra("bootResume",false);
            coach.start();ble.stop(!extrasAllowed?"Off for automatic resume":ble.selected()?"Waiting for an accepted GPS fix":"Off");
            if (smart && !canShow(this)) {shutdown();return START_NOT_STICKY;}
            settings.edit().remove("resumeFromBoot").apply();
        }
        int requested = smart && !gate.moving ? SmartGate.IDLE_SECONDS : Prefs.seconds(this);
        boolean auto = !smart && settings.getBoolean("adaptive",false);
        if (active && seconds == requested && adaptive == auto) {
            if (app.counting!=Pedometer.enabled(this)) foreground(app.status);
            return START_NOT_STICKY;
        }
        adaptive=auto;
        previous=null;
        motion=new Sampling();
        if (active) {
            app.main.removeCallbacks(signalTimeout);
            gps.removeUpdates(this);
            app.power.stop();
        }
        seconds = requested;

        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            app.message("Precise location is required to record a track.");
            shutdown();
            return START_NOT_STICKY;
        }
        try {
            session = System.currentTimeMillis();
            startElapsedNs = SystemClock.elapsedRealtimeNanos();
            lastElapsedNs = 0;
            app.smartWaiting=smart && !gate.moving;
            foreground(Status.WAITING);
            active = true;
            app.activeSeconds=seconds;
            app.current=null;
            alerts.reset();
            app.power.checkPlan=alerts::checkBattery;
            app.power.start(seconds);
            Prefs.prefs(this).edit().putBoolean("active",true).apply();
            app.setStatus(Status.WAITING);
            requestFixes();
            if (!gps.isProviderEnabled(LocationManager.GPS_PROVIDER)) update(Status.NO_GPS);
            return START_NOT_STICKY;
        } catch (SecurityException | IllegalArgumentException | IllegalStateException e) {
            app.message("Couldn’t start GPS. Check location settings and try again.");
            shutdown();
            return START_NOT_STICKY;
        }
    }

    private void foreground(Status state) {
        boolean count=Pedometer.enabled(this);
        stepSensor.stop();
        Notification note=notification(state);
        if (Build.VERSION.SDK_INT>=29) {
            int types=ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            if (Build.VERSION.SDK_INT>=34 && count) types|=ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH;
            if(connectedForeground&&ble.wanted())types|=ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
            try {startForeground(NOTIFICATION,note,types);}
            catch (SecurityException denied) {
                count=false;connectedForeground=false;
                startForeground(NOTIFICATION,note,ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            }
        } else startForeground(NOTIFICATION,note);
        app.counting=count && stepSensor.start();
        if (count && !app.counting) app.message("Step sensor unavailable. GPS recording continues.");
    }

    private boolean activateBleForeground(){
        if(connectedForeground)return true;
        if(!ble.wanted())return false;
        try{
            if(Build.VERSION.SDK_INT>=29){
                int types=ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION|ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
                if(Build.VERSION.SDK_INT>=34&&app.counting)types|=ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH;
                startForeground(NOTIFICATION,notification(app.status),types);
            }
            connectedForeground=true;return true;
        }catch(RuntimeException denied){ble.stop("Bluetooth foreground access unavailable");return false;}
    }

    @androidx.annotation.RequiresApi(31)
    static LocationRequest preciseRequest(int seconds) {
        long interval = seconds * 1000L;
        return new LocationRequest.Builder(interval)
                .setMinUpdateIntervalMillis(interval)
                .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                .setMinUpdateDistanceMeters(0)
                .setMaxUpdateDelayMillis(0)
                .build();
    }

    @SuppressLint("MissingPermission")
    private void requestFixes() {
        if (Build.VERSION.SDK_INT >= 31) {
            LocationRequest request=smart && !gate.moving
                    ? new LocationRequest.Builder(seconds*1000L).setMinUpdateIntervalMillis(seconds*1000L)
                      .setQuality(LocationRequest.QUALITY_LOW_POWER).build() : preciseRequest(seconds);
            gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, request, getMainExecutor(), this);
        } else {
            gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, seconds * 1000L, 0f, this,
                    Looper.getMainLooper());
        }
    }

    private void smartRate() {
        app.smartWaiting=!gate.moving;
        int next=gate.moving ? Prefs.seconds(this) : SmartGate.IDLE_SECONDS;
        if (next!=seconds) {
            try {
                gps.removeUpdates(this);seconds=next;app.activeSeconds=next;
                app.power.changeInterval(next);requestFixes();
            } catch (RuntimeException e) {shutdown();return;}
        }
        refreshNotification();app.setStatus(app.status);
    }

    private void adapt(double speed,long now) {
        if (!adaptive) return;
        int desired=motion.recommend(seconds,speed,now);
        if (desired==seconds) return;
        try {
            gps.removeUpdates(this);
            seconds = desired;
            app.activeSeconds = seconds;
            app.power.changeInterval(seconds);
            requestFixes();
            refreshNotification();
            app.setStatus(app.status);
        } catch (RuntimeException e) {
            app.message("GPS stopped. Check location permissions.");
            shutdown();
        }
    }

    @SuppressLint("MissingPermission")
    private void refreshNotification() {
        if (notifications.areNotificationsEnabled()) notifications.notify(NOTIFICATION,notification(app.status));
    }

    private final Runnable signalTimeout = () -> {
        if (active && app.status == Status.RECORDING) {
            count("outages");
            pauseExtras("Waiting for GPS");
            update(Status.WAITING);
        }
    };

    @Override public void onLocationChanged(Location location) {
        long elapsed = location.getElapsedRealtimeNanos();
        // Do not backfill a new session with a stale location, or duplicate a delivered fix.
        if (!active || elapsed < startElapsedNs || elapsed <= lastElapsedNs ||
                location.getTime() <= 0 || !Double.isFinite(location.getLatitude()) ||
                !Double.isFinite(location.getLongitude())) return;
        if (smart && !canShow(this)) {shutdown();return;}
        lastElapsedNs = elapsed;
        long now=SystemClock.elapsedRealtime();
        boolean hidden;
        try {
            String places = settings.getString("places", "[]")+"\n"+settings.getString(Prefs.HOME,"");
            if (!places.equals(loadedPlaces)) {
                zones = Prefs.places(settings);
                loadedPlaces = places;
            }
            hidden = !zones.isEmpty() && Sampling.blocked(location.getLatitude(), location.getLongitude(), zones);
        } catch (RuntimeException invalidSettings) { hidden = true; }
        if (app.inPrivateZone!=hidden) {
            app.inPrivateZone=hidden;
            refreshNotification();
            app.setStatus(app.status);
        }
        app.main.removeCallbacks(signalTimeout);
        if (hidden) {
            app.current=null;
            pauseExtras("Private zone · sensors paused");
            stepSensor.reset();
            if (app.guidance!=null) app.guidance.reset();
            alerts.reset();
            previous=null;
            if (smart) {observed=null;gate.reset();smartRate();}
            gap=true;
            update(Status.WAITING);
            return;
        }
        if (smart) {
            boolean was=gate.moving;
            if (observed==null || !location.hasAccuracy() || location.getAccuracy()>30) {
                gate.reset();observed=location.hasAccuracy() && location.getAccuracy()<=30 ? new Location(location):null;
            } else {
                double dt=(elapsed-observed.getElapsedRealtimeNanos())/1e9;
                // Compare a window, not adjacent one-second fixes: otherwise a
                // slow, continuous walk can look stationary at every callback.
                if (!was || dt>=20) {
                    gate.accept(observed.distanceTo(location),dt,observed.getAccuracy()+location.getAccuracy(),
                            location.hasSpeed()?location.getSpeed():Double.NaN,now);
                    observed=new Location(location);
                }
            }
            if (was!=gate.moving) {
                pauseExtras("Smart recording paused");
                if(gate.moving)coach.start();
                previous=null;gap=true;stepSensor.reset();alerts.reset();app.current=null;
                if (app.guidance!=null) app.guidance.reset();
                if (gate.moving) session=System.currentTimeMillis();
                smartRate();if (!active) return;
            }
            if (!gate.moving) {update(Status.WAITING);return;}
        }
        // Only use the motion model for adaptive sampling and optional filtering.
        boolean filter = settings.getBoolean("filter", false);
        Location sample = new Location(location);
        double speed = location.hasSpeed() ? location.getSpeed() : Double.NaN;
        if (adaptive || filter) {
            double dt = previous == null ? 0 : (elapsed - previous.getElapsedRealtimeNanos()) / 1e9;
            double distance = previous == null ? 0 : previous.distanceTo(location);
            Sampling.Quality quality = Sampling.quality(location.getAccuracy(),
                    previous == null ? 0 : previous.getAccuracy(), dt, distance, speed);
            if (filter) {
                if (quality == Sampling.Quality.INACCURATE || quality == Sampling.Quality.JUMP) {
                    count(quality == Sampling.Quality.JUMP ? "jumps" : "inaccurate");
                    if (dt > Math.max(120, 3 * seconds)) { previous = null; gap = true; }
                    scheduleTimeout();
                    return;
                }
                if (quality == Sampling.Quality.DRIFT) {
                    count("drift");
                    sample.setLatitude(previous.getLatitude());
                    sample.setLongitude(previous.getLongitude());
                    sample.setSpeed(0);
                }
            }
            if (adaptive && (!Double.isFinite(speed) || (speed == 0 && distance > Math.max(10, location.getAccuracy() * 2))))
                speed = dt > 0 && quality != Sampling.Quality.DRIFT ? distance / dt : 0;
        }
        previous = sample;
        app.power.fix(elapsed, sample.hasAccuracy() ? sample.getAccuracy() : Float.NaN, gap);
        int interval = seconds;
        long recording = session;
        boolean split = gap;
        Track.Fix reading = new Track.Fix(0,recording,sample.getTime(),sample.getLatitude(),
                sample.getLongitude(),app.power.accuracy,(float)speed,seconds);
        reading.breakBefore=split;
        int steps=stepSensor.sample(reading,elapsed);
        if (app.guidance!=null) app.guidance.update(reading);
        app.power.position(reading);
        app.current=reading;
        alerts.fix(reading);
        gap = false;
        if (adaptive) adapt(speed, now);
        scheduleTimeout();
        final long extraGeneration=extrasEpoch;
        final boolean extraOutput=extrasAllowed&&(coach.enabled()||ble.selected());
        app.writes.execute(() -> {
            try {
                if (sample.getTime()>nextPrune) {
                    nextPrune=sample.getTime()+86400000L;
                    Health.prune(app);
                }
                Track.Fix fix = app.store.save(recording, sample, interval,split,steps);
                // A stopped activity reloads from the database. Only wake the UI
                // for a visible map or the first saved fix after signal acquisition.
                if (app.observer == null && app.status == Status.RECORDING && !extraOutput) return;
                app.main.post(() -> {
                    if(extraOutput&&active&&recording==session&&extraGeneration==extrasEpoch&&!app.inPrivateZone&&app.status!=Status.NO_GPS){
                        coach.accept(reading,now);
                        if(ble.selected()){
                            if(!ble.wanted())ble.stop("Bluetooth permission unavailable");
                            else if(activateBleForeground())ble.tick();
                        }
                    }
                    if (active && recording == session && !app.inPrivateZone && !app.smartWaiting && app.status != Status.NO_GPS) update(Status.RECORDING);
                    if (app.observer != null) app.observer.onNewFix(fix);
                });
            } catch (RuntimeException e) {
                app.main.post(() -> {
                    if(extraOutput&&active&&recording==session&&extraGeneration==extrasEpoch&&!app.inPrivateZone&&app.status!=Status.NO_GPS){
                        coach.accept(reading,now);
                        if(ble.selected()){
                            if(!ble.wanted())ble.stop("Bluetooth permission unavailable");
                            else if(activateBleForeground())ble.tick();
                        }
                    }
                    if (active && recording == session) {
                        app.message("Couldn’t save GPS points. Check storage. Tracking stopped.");
                        shutdown();
                    }
                });
            }
        });
    }

    private void scheduleTimeout() {
        if (active) app.main.postDelayed(signalTimeout, Math.max(Track.MAX_GAP_MS, seconds * 2500L));
    }

    @SuppressLint("MissingPermission") // Android still permits a location FGS if notifications are denied.
    private void update(Status state) {
        if (!active || state == app.status) return;
        app.setStatus(state);
        if (notifications.areNotificationsEnabled()) notifications.notify(NOTIFICATION, notification(state));
    }

    @Override public void onProviderDisabled(String provider) { pauseExtras("GPS unavailable"); update(Status.NO_GPS); }
    @Override public void onProviderEnabled(String provider) { update(Status.WAITING); }
    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }

    private void shutdown() {
        if (active) gps.removeUpdates(this);
        extrasAllowed=false;connectedForeground=false;extrasEpoch++;coach.stop();ble.stop("Off");
        active = false;app.smartWaiting=false;observed=null;gate.reset();
        app.activeSeconds=0;
        stepSensor.stop();
        app.counting=false;
        if (app.guidance!=null) app.guidance.reset();
        app.current=null;
        app.power.checkPlan=null;
        app.inPrivateZone=false;
        app.counters.flush();
        app.power.stop();
        Prefs.prefs(this).edit().putBoolean("active",false).apply();
        app.main.removeCallbacks(signalTimeout);
        app.setStatus(Status.OFF);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (active) shutdown();
        unregisterReceiver(shutdownSignal);
        settings.unregisterOnSharedPreferenceChangeListener(extrasSettings);
        coach.stop();ble.stop("Off");
        alerts.close();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
