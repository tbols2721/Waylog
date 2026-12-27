package app.waylog.tracker;

import android.content.*;
import android.net.Uri;
import java.util.*;
import static app.waylog.tracker.Track.Fix;

final class WeatherPanel {
    private final MainActivity a;
    private final Map<String,Weather.Hour[]> cache=new LinkedHashMap<>();
    private int revision;
    WeatherPanel(MainActivity owner) {a=owner;}
    void clear() {revision++;cache.clear();}
    void show() {
        Fix point=a.selected>=0&&a.selected<a.track.fixes.size()?a.track.fixes.get(a.selected):a.track.last();
        if (point==null) {a.app.message("Choose a period with a GPS point first.");return;}
        open(point,point.time);
    }
    private void open(Fix p,long when) {
        Ui.Sheet s=a.ui.new Sheet("Weather",a.field::show);
        SharedPreferences prefs=Prefs.prefs(a);
        s.line(a.screen.format(when,"MMM d, yyyy")+"  ·  "+a.screen.time(when,false),true);
        if (prefs.getBoolean("offline",false)) {
            s.line("Weather requests are off in Cached maps only mode.",false);s.show();return;
        }
        for (Journey.Place zone:Prefs.places(a)) if ((zone.block || zone.hidden) && zone.contains(p)) {
            s.line("Weather is off inside a private zone. Choose a point outside this zone.",false);s.show();return;
        }
        long now=System.currentTimeMillis();
        Weather request=new Weather(p,when,now);
        String key=request.url();
        Weather.Hour[] day=cache.get(key);
        int index=(int)((when-request.start)/3600000);
        if (day==null) {
            s.line("Choose a GPS point before opening Weather. The last visible point is used when none is selected.",false);
            s.line("Open-Meteo will receive coordinates rounded to 0.1°, a UTC date and your IP address. This can identify the area. No full track, step counts or health readings are sent.",false);
            s.line("Only requested days are loaded. They stay in memory until you leave Waylog.",false);
            int version=revision;
            var button=s.action("Load hourly weather",()->{});
            button.setOnClickListener(v->{
                button.setEnabled(false);button.setText("Checking weather…");
                a.app.analytics.execute(()->{
                    try {
                        Weather.Hour[] data=request.load();
                        a.app.main.post(()->{
                            if (version!=revision || !a.guard.visible() || !s.dialog.isShowing()) return;
                            if (cache.size()>=8) cache.remove(cache.keySet().iterator().next());
                            cache.put(key,data);s.dialog.dismiss();open(p,when);
                        });
                    } catch (Exception e) { a.app.main.post(()->{
                        if (!s.dialog.isShowing()) return;
                        button.setEnabled(true);button.setText("Try again");
                        a.app.message("Weather unavailable for this time. Check the connection or try later.");
                    });}
                });
            });
        } else {
            Weather.Hour h=day[index];
            boolean us=prefs.getBoolean("fahrenheit",Locale.getDefault().getCountry().equals("US"));
            s.line(h.degrees(h.temp,us)+"  ·  "+h.conditions(),true);
            s.line("Feels like  "+h.degrees(h.feels,us)+"\nHumidity  "+Weather.Hour.quantity(h.humidity,"%",0)+
                    "\nWind  "+h.wind(us)+"\nHourly precipitation  "+h.rain(us),false);
            s.line((request.archive?"Historical model":"Recent weather model")+" · "+a.screen.format(h.time,"MMM d, HH:mm z")+
                    ". These estimates cover the surrounding area.",false);
            s.option(us?"Switch to °C and km/h":"Switch to °F and mph",null,0,false,()->{
                prefs.edit().putBoolean("fahrenheit",!us).apply();open(p,when);
            });
            s.line("Nearby hours",true);
            for (int i=Math.max(0,index-3);i<=Math.min(index+3,23);i++) {
                Weather.Hour at=day[i];
                s.line(a.screen.format(at.time,"HH:mm")+"    "+at.degrees(at.temp,us)+"  ·  "+at.conditions(),i==index);
            }
        }
        if (when==p.time && Math.abs(when-now)>3600000) s.option("Weather now at this point",
                "Preview a lookup for today",0,false,()->open(p,now));
        s.option("Weather by Open-Meteo","CC BY 4.0 · Hourly data with unit conversions",0,false,()->{
            try {a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://open-meteo.com/")));}
            catch (ActivityNotFoundException e) {a.app.message("open-meteo.com");}
        });
        s.show();
    }
}
