package app.waylog.tracker;

import android.app.Application;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.osmdroid.config.Configuration;
import org.osmdroid.config.IConfigurationProvider;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class WaylogApp extends Application {
    enum Status { OFF, WAITING, RECORDING, NO_GPS }
    interface Observer {
        void onStateChanged();
        void onNewFix(Track.Fix fix);
    }

    // Keep recording independent of potentially large queries and exports.
    final ExecutorService writes = Executors.newSingleThreadExecutor();
    final ExecutorService reads = Executors.newSingleThreadExecutor();
    // Opening a map period should not wait behind a full year of analytics.
    final ExecutorService analytics = Executors.newSingleThreadExecutor();
    final ExecutorService exports = Executors.newSingleThreadExecutor();
    final Handler main = new Handler(Looper.getMainLooper());
    TrackStore store;
    PowerLog power;
    HealthCounters counters;
    volatile Observer observer;
    volatile Status status = Status.OFF;
    boolean exporting;
    TripReport.Pending reportPending; // Approved in-memory preview; never persisted.
    int activeSeconds;
    Track.Fix current;
    Guide guidance;
    long referenceChoice; // main-thread token rejects old picker/save callbacks after newer choices
    boolean counting;
    boolean smartWaiting;
    boolean inPrivateZone;
    String fitnessLive="Off · no live sensor data";
    long fitnessLiveAt;

    @Override public void onCreate() {
        super.onCreate();
        Units.select(Units.parse(Prefs.prefs(this).getString("units",null)));
        power = new PowerLog(this);
        power.baseline.resume();
        counters = new HealthCounters(Prefs.prefs(this), getSharedPreferences("health", MODE_PRIVATE));
        store = new TrackStore(this, "waylog.db");
        exports.execute(()->{try{HistoryEdit.drainMetadata(store,Prefs.prefs(this));}catch(RuntimeException ignored){}});
        IConfigurationProvider maps = Configuration.getInstance();
        maps.setUserAgentValue("Waylog/2.1.0 (" + getPackageName() + ")");
        maps.setOsmdroidBasePath(new File(getCacheDir(), "map"));
        maps.setOsmdroidTileCache(new File(getCacheDir(), "map/tiles"));
        maps.setTileDownloadThreads((short) 2);
        maps.setTileFileSystemCacheMaxBytes(128L * 1024 * 1024);
        maps.setTileFileSystemCacheTrimBytes(96L * 1024 * 1024);
    }

    void setStatus(Status value) {
        status = value;
        if (observer != null) observer.onStateChanged();
    }

    void message(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    void export(Uri uri, TimeRange range, Exchange.Format format) {
        exporting = true;
        if (observer != null) observer.onStateChanged();
        exports.execute(() -> {
            final long count;
            try (OutputStream stream = getContentResolver().openOutputStream(uri, "wt")) {
                if (stream == null) throw new IOException("No output stream");
                try (BufferedWriter writer = new BufferedWriter(
                        new OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
                    count = Exchange.write(store,range,writer,format,Prefs.places(this),Prefs.prefs(this));
                }
            } catch (IOException | RuntimeException e) {
                main.post(() -> finishExport("Export failed. Check free space or choose another folder."));
                return;
            }
            main.post(() -> finishExport(String.format(java.util.Locale.getDefault(),
                    "Saved %,d rows · %s", count,format.label)));
        });
    }

    private void finishExport(String message) {
        exporting = false;
        message(message);
        if (observer != null) observer.onStateChanged();
    }
}
