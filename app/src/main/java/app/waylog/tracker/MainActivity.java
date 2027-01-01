package app.waylog.tracker;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.provider.Settings;
import android.view.Window;
import android.widget.PopupMenu;

import org.osmdroid.util.GeoPoint;

import static app.waylog.tracker.TimeRange.Kind;
import static app.waylog.tracker.WaylogApp.Status;

public final class MainActivity extends androidx.fragment.app.FragmentActivity implements WaylogApp.Observer {
    private static final int LOCATION = 10, NOTIFY = 11, SAVE = 12;
    WaylogApp app;
    Ui ui;
    TrackerView screen;
    TimeRange range, pendingExport;
    Track track = new Track();
    int selected = -1;
    Guard guard;
    DataPanel data;
    TripReport report;
    OfflineMap offline;
    Journal journal;
    Explore explore;
    PowerPanel power;
    FieldPanel field;
    Fitness fitness;
    WeatherPanel weather;
    Replay player;
    private Exchange.Format format=Exchange.Format.JSON;
    private long restoreId = -1;
    private CancellationSignal loading;
    // Fixes committed while a window loads are applied once, after its snapshot.
    private final java.util.ArrayList<Track.Fix> pendingFixes = new java.util.ArrayList<>();
    private boolean fitOnLoad = true;
    private boolean follow;
    void browseMap() {follow=false;}

    @Override protected void onCreate(Bundle saved) {
        Appearance.applyTheme(this);
        Units.select(Units.parse(Prefs.prefs(this).getString("units",null)));
        super.onCreate(saved);
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
        pendingSmart=saved!=null && saved.getBoolean("pendingSmart");
        app = (WaylogApp) getApplication();
        ui = new Ui(this);
        screen = new TrackerView(ui, this::select, () -> follow = false);
        range = saved == null ? TimeRange.preset(Kind.TODAY) : readRange(saved, "selected");
        if (saved != null) {
            pendingExport = readRange(saved, "export");
            restoreId = saved.getLong("fixId", -1);
        }
        setContentView(screen.root);
        Appearance.bars(this,ui.dark,Ui.WHITE);
        guard=new Guard(this);
        data=new DataPanel(this);
        report=new TripReport(this);
        journal=new Journal(this);
        if (saved!=null) journal.pending=saved.getString("pendingPhoto");
        offline=new OfflineMap(this);
        explore=new Explore(this);
        power=new PowerPanel(this);
        player=new Replay(this);
        field=new FieldPanel(this);
        fitness=new Fitness(this);
        weather=new WeatherPanel(this);
        screen.expedition.setOnClickListener(v->field.show());
        screen.guidance.setOnClickListener(v->field.show());
        if (saved!=null) format=Exchange.Format.valueOf(saved.getString("format","JSON"));
        screen.timeline.setOnClickListener(v->explore.timeline(null));
        screen.insights.setOnClickListener(v->explore.stats());
        screen.battery.setOnClickListener(v->power.show());
        screen.layers.setOnClickListener(v->explore.layers());
        screen.replay.setOnClickListener(v->player.begin());
        screen.overlay.longPress=(lat,lon)->explore.editPlace(null,lat,lon);
        explore.applyLayers();
        screen.period.setOnClickListener(v -> new RangePicker(ui, screen, this::changeRange).show(range));
        screen.more.setOnClickListener(v -> menu());
        screen.record.setOnClickListener(v -> {
            if (app.status != Status.OFF) {
                startService(new Intent(this, TrackingService.class).setAction(TrackingService.STOP));
            } else if (app.exporting) app.message("Wait for the file operation to finish.");
            else {pendingSmart=false;requestTracking();}
        });
        screen.status.setOnClickListener(v -> {
            if (app.status == Status.NO_GPS) openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS, null);
            else about();
        });
        screen.export.setOnClickListener(v -> exportOptions());
        screen.fit.setOnClickListener(v -> {
            follow = false;
            select(-1);
            screen.overlay.fit(screen.map);
        });
        screen.latest.setOnClickListener(v -> {
            follow = true;
            select(-1);
            centerLast(true);
        });
        screen.attribution.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(explore.creditLink())));
            } catch (ActivityNotFoundException e) {
                app.message("© OpenStreetMap contributors · openstreetmap.org/copyright");
            }
        });
        onStateChanged();
    }

    private static void saveRange(Bundle out, String prefix, TimeRange window) {
        if (window == null) return;
        out.putString(prefix, window.kind.name());
        out.putLong(prefix + "From", window.start);
        out.putLong(prefix + "To", window.end);
    }

    private static TimeRange readRange(Bundle in, String prefix) {
        if (!in.containsKey(prefix)) return null;
        Kind kind = Kind.valueOf(in.getString(prefix));
        return kind == Kind.CUSTOM ? TimeRange.custom(in.getLong(prefix + "From"), in.getLong(prefix + "To"))
                : TimeRange.preset(kind);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putBoolean("pendingSmart",pendingSmart);
        super.onSaveInstanceState(out);
        out.putString("pendingPhoto",journal.pending);
        out.putString("format",format.name());
        saveRange(out, "selected", range);
        saveRange(out, "export", pendingExport);
        out.putLong("fixId", selected >= 0 ? track.fixes.get(selected).id : restoreId);
    }

    @Override protected void onStart() {
        super.onStart();
        app.observer = this;
        power.resume();
        IntentFilter clock = new IntentFilter(Intent.ACTION_DATE_CHANGED);
        clock.addAction(Intent.ACTION_TIME_CHANGED);
        clock.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(clockChanged, clock, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(clockChanged, clock);
        range = range.refreshed();
        if (Prefs.prefs(this).getInt("retention",0)>0) app.reads.execute(()->Health.prune(app));
        reload(true);
        onStateChanged();
        scheduleRefresh();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // The insets controller is attached by this point. Reassert the
        // selected icon contrast after configuration changes or dialogs.
        if (hasFocus && ui!=null) Appearance.bars(this,ui.dark,Ui.WHITE);
    }

    @Override protected void onResume() {
        super.onResume();
        screen.map.onResume();
        guard.requireUnlock();
    }

    @Override protected void onPause() {
        screen.map.onPause();
        super.onPause();
    }

    @Override protected void onStop() {
        weather.clear();
        field.pause();
        power.pause();
        unregisterReceiver(clockChanged);
        guard.stop();
        player.pause();
        if (follow && selected < 0) fitOnLoad = true;
        if (app.observer == this) app.observer = null;
        app.main.removeCallbacks(refreshTime);
        if (loading != null) loading.cancel();
        loading = null;
        super.onStop();
    }

    private final BroadcastReceiver clockChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (range.kind == Kind.HOUR) {
                range = range.refreshed();
                reload();
            } else refreshWindow();
            display();
        }
    };

    private final Runnable refreshTime = new Runnable() {
        @Override public void run() {
            refreshWindow();
            scheduleRefresh();
        }
    };

    private void scheduleRefresh() {
        app.main.removeCallbacks(refreshTime);
        // Calendar boundaries use Android's clock broadcasts. Only the rolling
        // hour needs an expiry check between GPS fixes.
        if (range.kind == Kind.HOUR) app.main.postDelayed(refreshTime, 15_000);
    }

    private void refreshWindow() {
        TimeRange newRange = range.refreshed();
        if (range.start != newRange.start || range.end != newRange.end) {
            range = newRange;
            if (range.kind != Kind.HOUR || (track.count > 0 && track.fixes.get(0).time < range.start)) {
                reload();
            }
        }
    }

    void changeRange(TimeRange value) {
        player.end();
        range = value;
        selected = -1;
        restoreId = -1;
        track = new Track();
        follow = false;
        fitOnLoad = true;
        if (app.observer == this) scheduleRefresh();
        reload();
    }

    private void reload() { reload(false); }

    private void reload(boolean resume) {
        if (loading != null) loading.cancel();
        pendingFixes.clear();
        CancellationSignal request = loading = new CancellationSignal();
        TimeRange query = range;
        Track displayed = track;
        display();
        app.reads.execute(() -> {
            try {
                java.util.List<Track.Fix> additions = resume ? app.store.updates(displayed, query, request) : null;
                Track loaded = additions == null ? app.store.load(query, request) : displayed;
                app.main.post(() -> {
                    if (request != loading) return;
                    long wanted = selected >= 0 ? track.fixes.get(selected).id : restoreId;
                    boolean wasEmpty = track.count == 0;
                    if (additions != null) pendingFixes.addAll(0, additions);
                    for (Track.Fix pending : pendingFixes) {
                        if (!loaded.appendLive(pending)) { reload(); return; }
                    }
                    pendingFixes.clear();
                    loading = null;
                    boolean firstFix = wasEmpty && loaded.count > 0;
                    track = loaded;
                    selected = findPoint(wanted);
                    restoreId = -1;
                    display();
                    if (fitOnLoad || firstFix) {
                        fitOnLoad = false;
                        screen.map.post(() -> {
                            screen.overlay.fit(screen.map);
                            if (selected >= 0) ensureVisible(track.fixes.get(selected));
                        });
                    } else if (follow) centerLast(false);
                });
            } catch (OperationCanceledException ignored) {
                // The user switched windows or left this screen.
            } catch (RuntimeException e) {
                app.main.post(() -> {
                    if (request != loading) return;
                    loading = null;
                    display();
                    app.message("Couldn’t load your history. Please try again.");
                });
            }
        });
    }

    private int findPoint(long id) {
        if (id > 0) {
            for (int i = 0; i < track.fixes.size(); i++) if (track.fixes.get(i).id == id) return i;
        }
        return -1;
    }

    @Override public void onNewFix(Track.Fix fix) {
        field.live(fix);
        power.fixChanged();
        if (range.kind == Kind.HOUR || (range.kind != Kind.CUSTOM && !range.contains(fix.time))) refreshWindow();
        if (!range.contains(fix.time)) return;
        if (loading != null) {
            pendingFixes.add(fix);
            return;
        }
        long focused = selected < 0 ? -1 : track.fixes.get(selected).id;
        if (!track.appendLive(fix)) { reload(); return; }
        if (selected >= 0 && (selected >= track.fixes.size() || track.fixes.get(selected).id != focused))
            selected = findPoint(focused);
        display();
        if (track.count == 1) follow = true;
        if (follow) {
            if (track.count == 1) centerLast(true);
            else followPoint(fix);
        }
    }

    @Override public void onStateChanged() {
        field.status();
        screen.setStatus(app.status, app.exporting);
        power.refresh();
        display();
    }

    private void display() {
        screen.display(track, range, selected, app.status, loading != null);
        if (player!=null) player.sync();
    }

    void select(int position) {
        if (position >= track.fixes.size()) return;
        if (position<0 && player!=null) player.end();
        boolean movingMarker = selected >= 0 && position >= 0;
        selected = position;
        if (position >= 0) {
            follow = false;
            ensureVisible(track.fixes.get(position));
        }
        if (movingMarker) {
            screen.showPoint(track, selected);
            player.sync();
        } else display();
    }

    // Keep the map still while tapping different places on the same route.
    private void ensureVisible(Track.Fix point) {
        android.graphics.Point pixel = screen.map.getProjection().toPixels(new GeoPoint(point.lat, point.lon), null);
        int inset = ui.dp(42);
        if (pixel.x < inset || pixel.x > screen.map.getWidth() - inset ||
                pixel.y < ui.dp(75) || pixel.y > screen.map.getHeight() - ui.dp(65)) {
            center(point);
        }
    }

    // Keep the exact marker moving but avoid shifting map tiles for every
    // small change of position. Explicit centering always goes to the fix.
    private void followPoint(Track.Fix fix) {
        android.graphics.Point pixel = screen.map.getProjection().toPixels(new GeoPoint(fix.lat, fix.lon), null);
        int tolerance = ui.dp(20);
        if (Math.abs(pixel.x - screen.map.getWidth() / 2) > tolerance ||
                Math.abs(pixel.y - screen.map.getHeight() / 2) > tolerance) center(fix);
    }

    private void center(Track.Fix point) {
        screen.map.getController().setCenter(new GeoPoint(point.lat, point.lon));
    }

    private void centerLast(boolean zoom) {
        if (track.last() == null) return;
        if (zoom) screen.map.getController().setZoom(16.5);
        center(track.last());
    }

    private boolean granted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestTracking() {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION);
            return;
        }
        LocationManager gps = getSystemService(LocationManager.class);
        if (!gps.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            new AlertDialog.Builder(this).setTitle("Turn on location")
                    .setMessage("Enable GPS in your phone’s location settings, then tap Start tracking again.")
                    .setPositiveButton("Location settings", (d,w) ->
                            openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS, null))
                    .setNegativeButton("Cancel", null).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS) &&
                !getPreferences(MODE_PRIVATE).getBoolean("askedForAlerts", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("askedForAlerts", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFY);
            return;
        }
        begin();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if(code==CoachPanel.PERMISSION){guard.afterUnlock(()->new CoachPanel(this).result());return;}
        if (code==Fitness.MOTION || code==Fitness.HEALTH) {
            guard.afterUnlock(()->fitness.result(code));return;
        }
        if (code == LOCATION) {
            if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) requestTracking();
            else {
                new AlertDialog.Builder(this).setTitle("Precise location needed")
                        .setMessage("Choose Precise and allow location while using the app to record GPS points. " +
                                "You can still browse and export saved tracks without it.")
                        .setPositiveButton("App settings", (d,w) -> openSettings(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())))
                        .setNegativeButton("Cancel", null).show();
            }
        } else if (code == NOTIFY) {
            if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
                app.message("Notifications are off. Reopen Waylog to stop tracking.");
            }
            begin();
        }
    }

    private void begin() {
        if (!range.contains(System.currentTimeMillis())) changeRange(TimeRange.preset(Kind.TODAY));
        select(-1);
        follow = true;
        try {
            boolean smart=pendingSmart;
            pendingSmart=false;
            if (smart && !TrackingService.canShow(this)) {
                app.message("Enable GPS recording notifications before arming smart recording.");return;
            }
            startForegroundService(new Intent(this, TrackingService.class)
                    .setAction(smart ? TrackingService.ARM : TrackingService.START));
        } catch (IllegalStateException | SecurityException e) {
            app.message("Couldn’t start tracking. Check GPS permissions and try again.");
        }
    }

    private void openSettings(String action, Uri data) {
        try { startActivity(new Intent(action, data)); }
        catch (ActivityNotFoundException e) { app.message("Open Settings on your phone to change location access."); }
    }

    private void exportOptions() {
        Ui.Sheet sheet = ui.new Sheet("Export data");
        sheet.option("Selected period", screen.rangeTitle(range) + "  ·  " +
                        String.format(java.util.Locale.getDefault(), "%,d points", track.count), R.drawable.ic_calendar, false,
                () -> data.choose(range.refreshed()));
        sheet.option("All history", "Every saved GPS point across all dates", R.drawable.ic_history,
                false, () -> data.choose(TimeRange.preset(Kind.ALL)));
        sheet.show();
    }

    void createFile(TimeRange window,Exchange.Format selectedFormat) {
        format=selectedFormat;
        pendingExport = window;
        String suffix = window.kind == Kind.ALL ? "all" : screen.format(window.start, "yyyyMMdd-HHmm");
        Intent pick = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(format.mime)
                .putExtra(Intent.EXTRA_TITLE, "waylog-" + suffix + "." + format.extension);
        try { startActivityForResult(pick, SAVE); }
        catch (ActivityNotFoundException e) {
            pendingExport = null;
            app.message("No file picker found. Enable the Files app.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request==TripReport.PDF || request==TripReport.PNG) {
            Uri uri=result==RESULT_OK&&data!=null?data.getData():null;
            if(uri==null)report.result(request,null);
            else guard.afterUnlock(()->report.result(request,uri));
            return;
        }
        if (request != SAVE) {
            if (result==RESULT_OK && data!=null && data.getData()!=null) {
                Uri uri=data.getData();
                guard.afterUnlock(()->{
                    if (request==OfflineMap.PICK) offline.install(uri);
                    else if (request==ReferencePanel.PICK) field.routes.open(uri);
                    else if (request==Journal.PHOTO) journal.photo(uri);
                    else this.data.result(request,uri);
                });
            }
            return;
        }
        if (result == RESULT_OK && pendingExport != null && data != null && data.getData() != null) {
            TimeRange chosen=pendingExport;
            Exchange.Format kind=format;
            guard.afterUnlock(()->app.export(data.getData(), chosen,kind));
        }
        pendingExport = null;
    }

    private boolean pendingSmart;
    private void offerSmart() {
        if (app.status!=Status.OFF || app.exporting) {app.message("Stop the current operation first.");return;}
        new AlertDialog.Builder(this).setTitle("Arm smart recording?")
                .setMessage("Waylog checks your position about every 30 seconds, saving nothing while waiting. " +
                    "Movement starts a trip; a two-minute rest ends it. Detection can miss short trips. " +
                    "A visible notification stays on while armed, even with the screen off. " +
                    "Stop or force-stop ends monitoring. You must arm it again after a restart.")
                .setPositiveButton("Arm", (d,w)->{pendingSmart=true;requestTracking();})
                .setNegativeButton("Cancel",null).show();
    }

    private void menu() {
        Ui.Sheet sheet=ui.new Sheet("Waylog");
        sheet.option("Help & guide","Learn how to use Waylog offline",0,false,()->new HelpGuide(this,this::menu).show(""));
        sheet.option("What's new","Versioned changes, available offline",0,false,()->Changelog.show(this,this::menu));
        sheet.option("Appearance", Appearance.selected(this).title, 0, false, this::appearance);
        sheet.option("Measurement units", Units.current().title, 0, false, this::measurementUnits);
        sheet.option("Explore","Movement, advanced GPS, history and ’80s mode",R.drawable.ic_explore,false,field::show);
        sheet.option("Spatial & safety","Indoor mapping, radio survey and personal safety",R.drawable.ic_shield,false,this::spatialSafety);
        sheet.option("Smart recording","Arm motion-based trips for this session",R.drawable.ic_record,false,this::offerSmart);
        sheet.option("GPS & battery","Tracking interval, battery use and time left",R.drawable.ic_energy,false,power::show);
        sheet.option("Steps & health","Walking and Health Connect",R.drawable.ic_walk,false,fitness::show);
        sheet.option("Weather","At the selected or latest point",R.drawable.ic_weather,false,weather::show);
        sheet.option("GPS health & storage","GPS gaps, backup status and retention",R.drawable.ic_pulse,false,()->new Health(this).show());
        sheet.option("Day explorer","Browse dates, search trip notes and review observed visits",R.drawable.ic_timeline,false,()->new DayExplorer(this).open());
        sheet.option("Saved places & visits","Search an area and manage private zones",R.drawable.ic_pin,false,explore::places);
        sheet.option("Data & privacy","GitHub, backups, import and app lock",R.drawable.ic_shield,false,data::options);
        sheet.option("Resume after restart",Prefs.prefs(this).getBoolean("resume",false) ? "On" : "Off",R.drawable.ic_history,false,power::reboot);
        sheet.line("About & history", true);
        sheet.option("Tracking & privacy",null,0,false,this::about);
        sheet.option("Delete history…",null,0,false,this::deleteAll);
        sheet.show();
    }

    private void spatialSafety() {
        Ui.Sheet sheet=ui.new Sheet("Spatial & safety", this::menu);
        sheet.option("Help for indoor labs","Steps and limitations",0,false,()->new HelpGuide(this,this::spatialSafety).show("Android beta labs"));
        sheet.line("Indoor surveys · Android beta", true);
        sheet.line("Build and inspect a private indoor map. Survey only places and fixed devices you have permission to survey. Each mode starts only when you choose it.", false);
        sheet.option("Camera scan","Capture depth and preview a local 3D point cloud",R.drawable.ic_explore,false,
                ()->openSpatial(SpatialActivity.class));
        sheet.option("Indoor motion","Estimate an indoor path without the camera",R.drawable.ic_walk,false,
                ()->openSpatial(MotionSurveyActivity.class));
        sheet.option("Radio survey","Map authorized fixed Wi-Fi and Bluetooth devices",R.drawable.ic_pin,false,
                ()->openSpatial(RadioSurveyActivity.class));
        sheet.option("Sensor Lab","Record and keep raw motion and environment readings",R.drawable.ic_pulse,false,
                ()->openSpatial(SensorLabActivity.class));
        sheet.option("Cellular Lab","Observe cells reported by this phone",R.drawable.ic_pulse,false,
                ()->openSpatial(CellularLabActivity.class));
        sheet.line("Personal safety",true);
        sheet.option("Privacy monitor","Observe nearby signals; choose a short or continuous session",R.drawable.ic_shield,false,
                ()->startActivity(new Intent(this,PrivacyMonitorActivity.class)));
        sheet.line("An estimated position is not a GPS fix. An unknown radio is not proof of tracking. No observation does not establish safety. Do not rely on these beta features for emergency navigation.",false);
        sheet.show();
    }

    private void openSpatial(Class<? extends Activity> destination) {
        if (app.status != Status.OFF) {
            app.message("Stop GPS/smart tracking before starting an indoor survey.");
            return;
        }
        startActivity(new Intent(this,destination));
    }

    private void measurementUnits() {
        Ui.Sheet sheet=ui.new Sheet("Measurement units", this::menu);
        sheet.line("Changes display values only. Saved GPS fixes, privacy zones and exports keep their original units. Weather has separate units.",false);
        for (Units mode:Units.values()) sheet.option(mode.title,null,0,mode==Units.current(),()->{
            Prefs.prefs(this).edit().putString("units",mode.name()).apply();
            Units.select(mode);
            if (app.guidance!=null) {app.guidance.refreshUnits();field.refreshGuidance();}
            display();
        });
        sheet.show();
    }

    private void appearance() {
        Ui.Sheet sheet=ui.new Sheet("Appearance", this::menu);
        Appearance current=Appearance.selected(this);
        sheet.line("Choose app colors. System follows your phone. Flight Deck uses charcoal and green; recording and map sources stay unchanged.", false);
        if (ui.retro) sheet.line("Choosing a standard appearance turns off ’80s neon mode.", false);
        for (Appearance mode:Appearance.values()) {
            sheet.option(mode.title, null, 0, !ui.retro && mode==current, () -> {
                if (mode==current && !ui.retro) return;
                Prefs.prefs(this).edit().putString("appearance",mode.name()).putBoolean("retro",false).apply();
                recreate();
            });
        }
        sheet.show();
    }

    private void about() {
        new AlertDialog.Builder(this).setTitle("Tracking & privacy")
                .setMessage("Waylog requests fixes at your selected interval, including when the screen is off. " +
                        "GPS availability and battery settings can cause gaps. Frequent GPS use consumes battery. " +
                        "Stop tracking here or in the notification. Enable resume after restart to continue after a reboot.\n\n" +
                        "Your history stays in this app unless you enable a backup or export. Your map provider receives " +
                        "requests for the map areas you view. Exported files contain precise locations.\n\n" +
                        "Times on the map use your phone’s current time zone. Tap a line for the nearest saved point. " +
                        "Distance and tracked time exclude breaks longer than 30 seconds or 2.5 sampling intervals, whichever is longer.")
                .setPositiveButton("Done", null).show();
    }

    private void deleteAll() {
        if (app.status != Status.OFF || app.exporting) {
            app.message("Stop tracking and finish any export before deleting history.");
            return;
        }
        AlertDialog confirm=new AlertDialog.Builder(this).setTitle("Delete all GPS history?")
                .setMessage("This permanently deletes every recorded point on this device, across all dates. " +
                        "Exported files won’t be affected.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete all", (dialog, which) -> app.writes.execute(() -> {
                    try {
                        app.store.delete(TimeRange.preset(Kind.ALL));
                        app.main.post(() -> {
                            if (!isDestroyed()) changeRange(TimeRange.preset(Kind.TODAY));
                            app.message("GPS history deleted");
                            field.clear();
                            weather.clear();
                        });
                    } catch (RuntimeException e) {
                        app.main.post(() -> app.message("Couldn’t delete history. Please try again."));
                    }
                })).create();
        if (guard.show(confirm)) confirm.show();
    }
}
