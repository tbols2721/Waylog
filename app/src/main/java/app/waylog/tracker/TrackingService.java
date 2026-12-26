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
    static final String STOP = "app.waylog.tracker.STOP";
    private static final String CHANNEL = "recording";
    private static final int NOTIFICATION = 10;
    private WaylogApp app;
    private LocationManager gps;
    private NotificationManager notifications;
    private long session;
    private long startElapsedNs;
    private long lastElapsedNs;
    private boolean active;
    private int seconds;

    @Override public void onCreate() {
        super.onCreate();
        app = (WaylogApp) getApplication();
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
        String text = switch (state) {
            case NO_GPS -> "Location is off. Turn it on to resume.";
            case WAITING -> "Waiting for a GPS signal";
            default -> "GPS interval · " + PowerLog.label(seconds);
        };
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_route).setContentTitle("Waylog tracking is on")
                .setContentText(text).setContentIntent(open).setOngoing(true)
                .setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE)
                .setColor(getColor(R.color.pine)).setShowWhen(false)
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
        int requested = Prefs.seconds(this);
        if (active && seconds == requested) return START_STICKY;
        if (active) {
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
            Notification note = notification(Status.WAITING);
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else startForeground(NOTIFICATION, note);
            active = true;
            app.power.start(seconds);
            Prefs.prefs(this).edit().putBoolean("active",true).apply();
            app.setStatus(Status.WAITING);
            if (Build.VERSION.SDK_INT >= 31) {
                LocationRequest request = new LocationRequest.Builder(seconds * 1000L)
                        .setMinUpdateIntervalMillis(seconds * 1000L)
                        .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                        .setMinUpdateDistanceMeters(0).setMaxUpdateDelayMillis(0).build();
                gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, request, getMainExecutor(), this);
            } else {
                gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, seconds * 1000L, 0f, this,
                        Looper.getMainLooper());
            }
            if (!gps.isProviderEnabled(LocationManager.GPS_PROVIDER)) update(Status.NO_GPS);
            return START_STICKY;
        } catch (SecurityException | IllegalArgumentException | IllegalStateException e) {
            app.message("Couldn’t start GPS. Check location settings and try again.");
            shutdown();
            return START_NOT_STICKY;
        }
    }

    private final Runnable signalTimeout = () -> {
        if (active && app.status == Status.RECORDING) update(Status.WAITING);
    };

    @Override public void onLocationChanged(Location location) {
        long elapsed = location.getElapsedRealtimeNanos();
        // Do not backfill a new session with a stale location, or duplicate a delivered fix.
        if (!active || elapsed < startElapsedNs || elapsed <= lastElapsedNs ||
                location.getTime() <= 0 || !Double.isFinite(location.getLatitude()) ||
                !Double.isFinite(location.getLongitude())) return;
        lastElapsedNs = elapsed;
        app.power.fixes++;
        app.power.lastFix = SystemClock.elapsedRealtime();
        int interval = seconds;
        Location sample = new Location(location);
        long recording = session;
        app.main.removeCallbacks(signalTimeout);
        app.main.postDelayed(signalTimeout, Math.max(Track.MAX_GAP_MS, seconds * 2500L));
        app.writes.execute(() -> {
            try {
                Track.Fix fix = app.store.save(recording, sample, interval);
                app.main.post(() -> {
                    if (active && recording == session && app.status != Status.NO_GPS) update(Status.RECORDING);
                    if (app.observer != null) app.observer.onNewFix(fix);
                });
            } catch (RuntimeException e) {
                app.main.post(() -> {
                    if (active && recording == session) {
                        app.message("Couldn’t save GPS points. Check storage. Tracking stopped.");
                        shutdown();
                    }
                });
            }
        });
    }

    @SuppressLint("MissingPermission") // Android still permits a location FGS if notifications are denied.
    private void update(Status state) {
        if (!active || state == app.status) return;
        app.setStatus(state);
        if (notifications.areNotificationsEnabled()) notifications.notify(NOTIFICATION, notification(state));
    }

    @Override public void onProviderDisabled(String provider) { update(Status.NO_GPS); }
    @Override public void onProviderEnabled(String provider) { update(Status.WAITING); }
    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }

    private void shutdown() {
        if (active) gps.removeUpdates(this);
        active = false;
        app.power.stop();
        Prefs.prefs(this).edit().putBoolean("active",false).apply();
        app.main.removeCallbacks(signalTimeout);
        app.setStatus(Status.OFF);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (active) shutdown();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
