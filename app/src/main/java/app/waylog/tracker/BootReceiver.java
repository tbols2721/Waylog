package app.waylog.tracker;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;

public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) return;
        SharedPreferences p = Prefs.prefs(c);
        if (!p.getBoolean("resume",false) || !p.getBoolean("active",false)) return;
        if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
                (Build.VERSION.SDK_INT >= 29 && c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        != PackageManager.PERMISSION_GRANTED)) return;
        if (!c.getSystemService(LocationManager.class).isProviderEnabled(LocationManager.GPS_PROVIDER)) return;
        try { c.startForegroundService(new Intent(c,TrackingService.class)); }
        catch (RuntimeException unavailable) { p.edit().putBoolean("active",false).apply(); }
    }
}
