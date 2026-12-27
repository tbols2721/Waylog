package app.waylog.tracker;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.hardware.*;
import android.os.Build;

/** Low-power hardware steps only. Never polls the accelerometer or starts GPS. */
final class Pedometer implements SensorEventListener {
    static final String ENABLED="walk.sensor";
    private final SensorManager manager;
    private final Walking counts=new Walking();
    boolean listening;
    Pedometer(Context context) { manager=context.getSystemService(SensorManager.class); }
    static boolean permitted(Context context) {
        return Build.VERSION.SDK_INT<29 || context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)
                ==PackageManager.PERMISSION_GRANTED;
    }
    static boolean available(Context context) {
        PackageManager pm=context.getPackageManager();
        return pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_STEP_COUNTER) ||
                pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_STEP_DETECTOR);
    }
    static boolean enabled(Context c) {
        return Prefs.prefs(c).getBoolean(ENABLED,false) && permitted(c) && available(c);
    }
    boolean start() {
        stop();
        if (manager==null) return false;
        for (int type:new int[]{Sensor.TYPE_STEP_DETECTOR,Sensor.TYPE_STEP_COUNTER}) {
            try {
                Sensor sensor=manager.getDefaultSensor(type);
                if (sensor!=null && manager.registerListener(this,sensor,SensorManager.SENSOR_DELAY_NORMAL,1000000))
                    return listening=true;
            } catch (RuntimeException ignored) { /* Some phones advertise sensors they cannot open. */ }
        }
        return false;
    }
    @Override public void onSensorChanged(SensorEvent event) {
        if (listening && event.values.length>0 && Float.isFinite(event.values[0]))
            counts.sensor(event.timestamp,Math.round(event.values[0]),event.sensor.getType()==Sensor.TYPE_STEP_COUNTER);
    }
    @Override public void onAccuracyChanged(Sensor sensor,int accuracy) {}
    int sample(Track.Fix fix,long elapsed) {return listening?counts.close(fix,elapsed):-1;}
    void reset() {counts.reset();}
    void stop() {
        if (listening) manager.unregisterListener(this);
        listening=false;reset();
    }
}
