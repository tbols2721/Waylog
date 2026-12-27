package app.waylog.tracker;

import android.content.*;
import android.content.pm.PackageManager;
import android.health.connect.*;
import android.health.connect.datatypes.*;
import android.health.connect.datatypes.units.*;
import android.os.OutcomeReceiver;
import android.widget.TextView;
import java.time.*;
import java.util.*;
import static android.health.connect.HealthPermissions.*;

/** Framework API isolated from pre-34 devices. Read-only, no history or background grant. */
@androidx.annotation.RequiresApi(34)
final class HealthRead {
    private final MainActivity a;
    HealthRead(MainActivity owner) {a=owner;}
    static boolean available(Context c) {
        return c.getSystemService(HealthConnectManager.class)!=null;
    }
    private boolean allowed(String key) {return a.checkSelfPermission(key)==PackageManager.PERMISSION_GRANTED;}
    void show() {
        HealthConnectManager manager=a.getSystemService(HealthConnectManager.class);
        if (manager==null) {a.app.message("Health Connect isn’t available.");return;}
        Ui.Sheet s=a.ui.new Sheet("Health Connect",a.fitness::show);
        long now=System.currentTimeMillis(),earliest=now-30L*86400000;
        long start=Math.max(a.range.start,earliest),end=Math.min(now,a.range.end);
        s.line(a.screen.rangeTitle(a.range)+(a.range.start<earliest?" · Limited to the last 30 days":""),true);
        TextView values=s.line("",false);
        s.line("Choose the readings to view. Waylog reads only the types you approve while this summary is open. Empty readings mean no data was returned.",false);
        group(s,"Activity",READ_STEPS,READ_DISTANCE,READ_FLOORS_CLIMBED,READ_ELEVATION_GAINED,READ_ACTIVE_CALORIES_BURNED,READ_EXERCISE);
        group(s,"Heart rate",READ_HEART_RATE,READ_RESTING_HEART_RATE);
        group(s,"Sleep duration",READ_SLEEP);
        s.option("Manage or revoke access","Android Health Connect settings",0,false,this::settings);
        s.show();
        if (!s.dialog.isShowing()) return;
        if (end<=start) {values.setText("Choose a map period within the last 30 days.");return;}
        TimeInstantRangeFilter range=new TimeInstantRangeFilter.Builder().setStartTime(Instant.ofEpochMilli(start))
                .setEndTime(Instant.ofEpochMilli(end)).build();
        Map<String,AggregationType<?>> fields=new LinkedHashMap<>();
        if (allowed(READ_STEPS)) fields.put("Steps",StepsRecord.STEPS_COUNT_TOTAL);
        if (allowed(READ_DISTANCE)) fields.put("Distance",DistanceRecord.DISTANCE_TOTAL);
        if (allowed(READ_FLOORS_CLIMBED)) fields.put("Floors",FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL);
        if (allowed(READ_ELEVATION_GAINED)) fields.put("Climb",ElevationGainedRecord.ELEVATION_GAINED_TOTAL);
        if (allowed(READ_ACTIVE_CALORIES_BURNED)) fields.put("Active energy",ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL);
        if (allowed(READ_EXERCISE)) fields.put("Exercise",ExerciseSessionRecord.EXERCISE_DURATION_TOTAL);
        if (allowed(READ_HEART_RATE)) {
            fields.put("Average pulse",HeartRateRecord.BPM_AVG);
            fields.put("Low pulse",HeartRateRecord.BPM_MIN);
            fields.put("High pulse",HeartRateRecord.BPM_MAX);
        }
        if (allowed(READ_RESTING_HEART_RATE)) fields.put("Resting pulse",RestingHeartRateRecord.BPM_AVG);
        if (allowed(READ_SLEEP)) fields.put("Sleep",SleepSessionRecord.SLEEP_DURATION_TOTAL);
        if (fields.isEmpty()) {values.setText("No health permissions granted.");return;}
        values.setText("Reading approved totals…");
        try {
            AggregateRecordsRequest.Builder<Object> builder=new AggregateRecordsRequest.Builder<>(range);
            for (var metric:fields.values()) builder.addAggregationType(asObject(metric));
            manager.aggregate(builder.build(),a.getMainExecutor(),new OutcomeReceiver<AggregateRecordsResponse<Object>,HealthConnectException>(){
                @Override public void onResult(AggregateRecordsResponse<Object> result) {
                    if (!a.guard.visible() || !s.dialog.isShowing()) return;
                    StringJoiner lines=new StringJoiner("\n");
                    fields.forEach((name,metric)->lines.add(name+"   "+format(metric,result.get(asObject(metric)))));
                    values.setText(lines.toString());
                }
                @Override public void onError(HealthConnectException e) {failed(values);}
            });
        } catch (RuntimeException e) {failed(values);}
    }
    // The framework keys each result by its original aggregation type in a heterogeneous batch.
    @SuppressWarnings("unchecked")
    private static AggregationType<Object> asObject(AggregationType<?> field) {return (AggregationType<Object>)field;}
    static String format(AggregationType<?> metric,Object value) {
        if (value==null) return "—";
        if (value instanceof Length l) return Journey.distance(l.getInMeters());
        if (value instanceof Energy e) return Math.round(e.getInCalories()/1000)+" kcal";
        if (!(value instanceof Number n)) return "—";
        if (metric==SleepSessionRecord.SLEEP_DURATION_TOTAL || metric==ExerciseSessionRecord.EXERCISE_DURATION_TOTAL)
            return Journey.duration(n.longValue());
        if (metric==StepsRecord.STEPS_COUNT_TOTAL || metric==FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL)
            return String.format(Locale.getDefault(),"%,d",Math.round(n.doubleValue()));
        return n.longValue()+" bpm";
    }
    private void failed(TextView label) {
        label.setText("Couldn’t read health totals. Check access and Health Connect setup, then reopen this summary.");
    }
    private void group(Ui.Sheet s,String name,String... keys) {
        String[] missing=Arrays.stream(keys).filter(key->!allowed(key)).toArray(String[]::new);
        String detail=missing.length==0?"Access enabled · Manage":
                name.equals("Activity")?"Steps, distance, climb, active calories and exercise":
                name.equals("Heart rate")?"Pulse range and resting rate":"Total sleep";
        s.option(name,detail,0,missing.length==0,()->{
            if (missing.length==0) settings();
            else a.requestPermissions(missing,Fitness.HEALTH);
        });
    }
    private void settings() {
        try {a.startActivity(new Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS)
                .putExtra(Intent.EXTRA_PACKAGE_NAME,a.getPackageName()));}
        catch (ActivityNotFoundException|SecurityException e) {a.app.message("Open Health Connect in Android settings.");}
    }
}
