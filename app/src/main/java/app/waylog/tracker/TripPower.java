package app.waylog.tracker;

import android.app.NotificationManager;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.EditText;
import android.widget.TextView;
import java.util.Locale;

final class TripPower {
    static final int RESERVE=10;
    private final MainActivity a;
    private final PowerLog log;
    TripPower(MainActivity a) { this.a=a; log=a.app.power; }
    static double required(double rate,long ms) { return rate*ms/BatteryEstimate.HOUR; }
    static boolean fits(int charge,double rate,long ms) {
        return ms>0 && charge>=RESERVE && required(rate,ms)<=charge-RESERVE;
    }
    void show() {
        Ui.Sheet s=a.ui.new Sheet("Trip planner",a.power::show);
        SharedPreferences prefs=Prefs.prefs(a);
        int current=a.app.activeSeconds>0?a.app.activeSeconds:Prefs.seconds(a);
        long now=System.currentTimeMillis(), end=prefs.getLong(FieldAlerts.DEADLINE,0);
        s.line("Minutes until arrival",true);
        EditText minutes=s.input("Trip minutes",""+(end>now?(end-now+59999)/60000:60),false);
        minutes.setInputType(InputType.TYPE_CLASS_NUMBER);
        minutes.setSelectAllOnFocus(true);
        TextView result=s.line("",true);
        Runnable forecast=()->{
            long duration=duration(minutes);
            if (duration==0) return;
            int level=PowerLog.percent(PowerLog.reading(a));
            if (level<0) { result.setText("Waiting for battery data"); return; }
            double rate=log.rate(current);
            String text="At "+PowerLog.label(current)+" · "+level+"% now\n";
            if (Double.isFinite(rate)) {
                double finalLevel=level-required(rate,duration);
                text+=finalLevel<=0?"Likely to run out before arrival":
                        "About "+Math.round(finalLevel)+"% at arrival"+(finalLevel<RESERVE?" · Low reserve":"");
            } else text+="Still learning this interval";
            int pick=0;
            for (int value:log.settings()) if (fits(level,log.rate(value),duration)) { pick=value;break; }
            text+="\n"+(pick==0?"No measured setting meets a 10% reserve.":
                    "Fastest measured option with 10% left · "+PowerLog.label(pick));
            result.setText(text);
        };
        forecast.run();
        s.action("Calculate",forecast);
        s.action(end>now?"Update arrival alert":"Warn me before arrival",()->{
            long ms=duration(minutes);
            if (ms==0) return;
            if (!a.getSystemService(NotificationManager.class).areNotificationsEnabled()) {
                a.app.message("Allow Waylog notifications first.");return;
            }
            if (!Double.isFinite(log.rate(current))) {
                a.app.message("Collect 30 minutes and a 2% drop at this interval first.");return;
            }
            prefs.edit().putLong(FieldAlerts.DEADLINE,System.currentTimeMillis()+ms).apply();
            s.dialog.dismiss();
            a.app.message("Arrival alert set for "+minutes.getText()+" min");
            log.onReceive(a,PowerLog.reading(a));
        });
        s.line("Uses your ETA and past whole-phone drain. Assumes no charging and similar usage. A one-time alert checks the 10% reserve on battery updates while recording. It never changes GPS settings.",false);
        if (end>now) s.option("Cancel alert",a.screen.format(end,"MMM d")+" · "+a.screen.time(end,false),0,false,
                ()->prefs.edit().remove(FieldAlerts.DEADLINE).apply());
        s.line("Distance & GPS precision",true);
        s.line("Unplugged recordings since 2.1. Reported accuracy is a proxy for reception. Each group needs 30 min and 2% loss. Distance comparisons need 1 km and 2% loss.",false);
        for (int v:log.settings()) if (log.meters(v)>0 || v==current) {
            float meters=log.meters(v);
            String per=meters>=1000 && log.tripDrop(v)>=2 ?
                    String.format(Locale.getDefault(),"%.2f%% per %s",log.tripDrop(v)*Units.current().largeMeters/meters,Units.current().largeLabel):"Learning";
            s.line(PowerLog.label(v)+" · "+Journey.distance(meters)+" · "+per,true);
            s.line("Within 15 m  "+BatteryCard.rate(log.accuracyRate(v,true))+
                    "\nOver 15 m  "+BatteryCard.rate(log.accuracyRate(v,false)),false);
        }
        s.show();
    }
    private long duration(EditText field) {
        try {
            int n=Integer.parseInt(field.getText().toString());
            if (n>0 && n<=10080) return n*60000L;
        } catch (NumberFormatException ignored) {}
        field.setError("Enter 1 to 10080 minutes");
        return 0;
    }
}
