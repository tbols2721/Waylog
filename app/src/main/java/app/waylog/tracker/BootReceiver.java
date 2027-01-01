package app.waylog.tracker;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;

public final class BootReceiver extends BroadcastReceiver {
    static int boot(Context c) {
        return android.provider.Settings.Global.getInt(c.getContentResolver(),android.provider.Settings.Global.BOOT_COUNT,-1);
    }
    @Override public void onReceive(Context c, Intent intent) {
        // The receiver is non-exported; also validate the protected system action
        // before touching the persisted resume state or starting the service.
        if (intent == null || intent.getAction() == null) return;
        if (!intent.getAction().equals(Intent.ACTION_BOOT_COMPLETED)) return;
        SharedPreferences p = Prefs.prefs(c);
        int prior=p.getInt("resumeFromBoot",-1),current=boot(c);
        // Android 15+ can send BOOT_COMPLETED when a force-stopped app is opened.
        // Resume only after a live manual session actually observed orderly shutdown.
        if (prior<0 || current<=0 || current-1!=prior || !p.getBoolean("resume",false)) return;
        if (!p.edit().remove("resumeFromBoot").commit()) return;
        if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
                (Build.VERSION.SDK_INT >= 29 && c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        != PackageManager.PERMISSION_GRANTED)) return;
        if (!c.getSystemService(LocationManager.class).isProviderEnabled(LocationManager.GPS_PROVIDER)) return;
        try { c.startForegroundService(new Intent(c,TrackingService.class).setAction(TrackingService.START).putExtra("bootResume",true)); }
        catch (RuntimeException unavailable) { p.edit().putBoolean("active",false).apply(); }
    }
}
