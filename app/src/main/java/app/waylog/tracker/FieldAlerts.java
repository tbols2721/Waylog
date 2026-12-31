package app.waylog.tracker;

import android.app.*;
import android.content.*;
import java.util.*;

final class FieldAlerts implements SharedPreferences.OnSharedPreferenceChangeListener {
    static final String GATES="checkpointLines", DEADLINE="arrivalDeadline";
    private final TrackingService service;
    private final SharedPreferences prefs;
    private Crossings rules;
    private int nextId=120;
    FieldAlerts(TrackingService service) {
        this.service=service;
        prefs=Prefs.prefs(service);
        prefs.registerOnSharedPreferenceChangeListener(this);
        reload();
    }

    static Crossings load(SharedPreferences prefs,List<Journey.Place> places) {
        Crossings set=new Crossings(Crossings.gates(prefs.getString(GATES,"[]")));
        for (Journey.Place p:places) {
            String rule=prefs.getString(Crossings.key(p),"");
            if (p.block || rule.isEmpty()) continue;
            set.fences.add(new Crossings.Fence(p,rule.charAt(0)!='L',rule.charAt(0)!='A',rule.substring(1)));
        }
        return set;
    }

    private void reload() {
        try { rules=load(prefs,Prefs.places(service)); }
        catch (RuntimeException invalid) { rules=new Crossings(Collections.emptyList()); }
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences p,String key) {
        if (key==null || key.equals(GATES) || key.startsWith("fence.") || key.equals("places")) reload();
    }
    void close() { prefs.unregisterOnSharedPreferenceChangeListener(this); }
    void reset() { rules.reset(); }
    void fix(Track.Fix fix) {
        var guide=((WaylogApp)service.getApplication()).guidance;
        if(guide!=null && guide.deviationPending) {
            guide.deviationPending=false;
            send("You appear to be away from your reference route. Check the map when safe.");
        }
        if (!rules.lines.isEmpty() || !rules.fences.isEmpty()) rules.accept(fix,this::send);
    }
    void checkBattery(int level,int seconds) {
        long end=prefs.getLong(DEADLINE,0);
        if (end==0 || level<0) return;
        long left=end-System.currentTimeMillis();
        if (left<=0) { prefs.edit().remove(DEADLINE).apply(); return; }
        double rate=((WaylogApp)service.getApplication()).power.rate(seconds);
        if (TripPower.required(rate,left)>level-TripPower.RESERVE) {
            prefs.edit().remove(DEADLINE).apply();
            send("Your battery may fall below 10% before your planned arrival.");
        }
    }
    @android.annotation.SuppressLint("MissingPermission")
    private void send(String message) {
        NotificationManager manager=service.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return;
        String channel="travel-alerts";
        manager.createNotificationChannel(new NotificationChannel(channel,"Trip reminders",NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent intent=PendingIntent.getActivity(service,0,new Intent(service,MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
        String text=prefs.getBoolean("lock",false)?"Open Waylog to review your trip.":message;
        manager.notify(nextId,new Notification.Builder(service,channel).setSmallIcon(R.drawable.ic_route)
                .setContentTitle("Waylog · Trip reminder").setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setVisibility(Notification.VISIBILITY_SECRET).setContentIntent(intent).setAutoCancel(true).build());
        nextId=120+(nextId-119)%10;
    }
}
