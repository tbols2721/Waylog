package app.waylog.tracker;

import android.app.*;
import android.content.*;
import android.graphics.*;
import java.util.List;
import android.os.CancellationSignal;
import android.view.View;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;
import org.json.*;
import org.osmdroid.util.GeoPoint;
import static app.waylog.tracker.Track.Fix;

final class FieldPanel extends FieldLayers {
    private Fix gateStart;
    private SatellitePanel sky;
    TerrainPanel terrain;
    final ReferencePanel routes;
    private org.osmdroid.views.overlay.Polyline referenceLine;

    FieldPanel(MainActivity activity) {
        super(activity);
        routes=new ReferencePanel(a,this);
        guide=a.app.guidance;
        drawReference();
        a.screen.overlay.field=this;
    }

    void show() {
        Ui.Sheet s=ui.new Sheet("Explore");
        if (guide!=null) s.option("End guidance",guide.message,R.drawable.ic_close,false,()->guide(null));
        s.option("Fog of War",fog?"Revealing the selected period · Tap to clear":"Reveal the places you’ve explored",
                R.drawable.ic_explore,fog,()->{ fog=!fog; prefs.edit().putBoolean("fog",fog).apply(); redraw(); });
        s.option("Exploration atlas","New areas, challenges and street completion",R.drawable.ic_layers,false,this::discovery);
        s.option("Historical maps","Travel through six eras and explore events",R.drawable.ic_history,era!=null,this::history);
        s.option("’80s mode",ui.retro?"Neon on · Return to standard appearance":"Neon routes and a midnight map",
                R.drawable.ic_pulse,ui.retro,()->{prefs.edit().putBoolean("retro",!ui.retro).apply();a.recreate();});
        s.line("Movement intelligence",true);
        s.option("Steps & health","Walking and Health Connect",R.drawable.ic_walk,false,a.fitness::show);
        s.option("Weather","Conditions at the selected or latest fix",R.drawable.ic_weather,false,a.weather::show);
        s.option("Travel patterns","Commutes, bottlenecks, routines and time",R.drawable.ic_insights,false,this::travel);
        s.option("Find my car","Detect parking from the last drive",R.drawable.ic_pin,false,this::park);
        s.option("Ghost mode","Race a recorded segment from its start",R.drawable.ic_playback,
                guide!=null && guide.mode==Guide.Mode.GHOST,()->reference(Guide.Mode.GHOST));
        s.line("Advanced GPS",true);
        s.option("Reference route","Compare your GPS position to an offline planned route",R.drawable.ic_route,false,routes::show);
        s.option("Breadcrumbs","Retrace a continuous segment offline",R.drawable.ic_route,false,()->reference(Guide.Mode.BACK));
        s.option("Elevation & 3D replay","Altitude, grade, climbs and terrain",R.drawable.ic_peak,false,
                ()->new TerrainPanel(a).show());
        s.option("Satellite dashboard","Live signal levels and sky plot",R.drawable.ic_radio,false,()->{
            sky=new SatellitePanel(a);sky.show();
        });
        s.option("Checkpoints & reminders","Cross a line, enter or leave a place",R.drawable.ic_clock,false,this::rules);
        s.option("Trip planner","Arrival forecast and battery alerts",R.drawable.ic_energy,false,()->new TripPower(a).show());
        s.show();
    }
    void pause() { if (sky!=null) sky.close(); if (terrain!=null) terrain.stop(); }
    void status() {
        if (guide==null) return;
        if (a.app.inPrivateZone || a.app.status!=WaylogApp.Status.RECORDING) guide.reset();
        updateGuide();
    }
    void live(Fix f) {
        if (guide!=null) updateGuide();
        if (discoveries!=null) discoveries.accept(f);
    }
    void clear() { guide(null); discoveries=null; gateStart=null; }
    void refreshGuidance() { updateGuide(); }
    private void updateGuide() {
        a.screen.guidance.setVisibility(guide==null?View.GONE:View.VISIBLE);
        if (guide!=null) a.screen.guidance.setText(a.app.inPrivateZone?"Guidance paused in private zone":
                a.app.status==WaylogApp.Status.OFF?"Start tracking to guide · Tap for options":guide.message);
        redraw();
    }
    private void drawReference() {
        var overlays=a.screen.map.getOverlays();
        if(referenceLine!=null){overlays.remove(referenceLine);referenceLine=null;}
        if(guide==null || guide.reference==null)return;
        referenceLine=new org.osmdroid.views.overlay.Polyline(a.screen.map);
        var shape=new ArrayList<GeoPoint>(guide.path.size());
        for(var f:guide.path)shape.add(new GeoPoint(f.lat,f.lon));
        referenceLine.setPoints(shape);
        referenceLine.getOutlinePaint().setColor(0xffbd6199);
        referenceLine.getOutlinePaint().setStrokeWidth(4*dp);
        referenceLine.setOnClickListener((polyline,map,event)->false);
        overlays.add(0,referenceLine);
    }
    void guide(Guide next) {
        a.app.referenceChoice++;
        guide=a.app.guidance=next;
        drawReference();
        if (next!=null && a.app.status==WaylogApp.Status.RECORDING && a.app.current!=null)
            next.update(a.app.current);
        updateGuide();
    }
    private void reference(Guide.Mode mode) {
        if (a.track.fixes.isEmpty()) { a.app.message("Choose a recorded trip first.");return; }
        int point=a.selected<0?a.track.fixes.size()-1:a.selected;
        Guide next=new Guide(mode,a.track.fixes,point);
        if (next.path.size()<2) { a.app.message("Select a continuous trip with two or more points.");return; }
        Ui.Sheet s=ui.new Sheet(mode==Guide.Mode.GHOST?"Ghost mode":"Breadcrumbs",this::show);
        Fix start=next.path.get(0),end=next.path.get(next.path.size()-1);
        s.line(a.screen.format(start.time,"MMM d")+"  ·  "+a.screen.time(start.time,false)+" → "+
                a.screen.time(end.time,false)+"  ·  "+next.path.size()+" fixes",true);
        s.line("Uses the segment at the selected point, or the last segment. Choose a trip in Timeline to change the reference.",false);
        s.line(mode==Guide.Mode.GHOST?"Begin near its original start. The pink dot follows your earlier trip. Compare your time at the closest point.":
                "Follow the orange targets in reverse order. Bearings are relative to true north. No road routing or obstacle checks.",false);
        s.line("Start tracking for live updates. Tap the guidance bar to end. Leave tracking on only while you want new points saved.",false);
        s.action(mode==Guide.Mode.GHOST?"Enable ghost":"Retrace segment",()->{
            s.dialog.dismiss();a.player.end();guide(next); focus(start);
        });
        s.show();
    }
    private void scan(String label,TimeRange range, Consumer<MotionStudy> finish) {
        MotionStudy study=new MotionStudy(Prefs.places(a),prefs);
        analyze(label,range,study::accept,study::finish,()->finish.accept(study));
    }
    void analyze(String label,TimeRange range, Consumer<Fix> sample, Runnable finish,Runnable display) {
        CancellationSignal token=new CancellationSignal();
        Ui.Sheet loading=ui.new Sheet(label);
        loading.line("Reading saved points…",false);
        loading.dialog.setOnDismissListener(d->token.cancel());
        loading.show();
        a.app.analytics.execute(()->{
            try {
                a.app.store.scan(range,token,Collections.emptyList(),sample);
                finish.run();
                a.app.main.post(()->{
                    if (!loading.dialog.isShowing() || !a.guard.visible()) return;
                    loading.dialog.dismiss(); display.run();
                });
            } catch (android.os.OperationCanceledException ignored) {
            } catch (RuntimeException error) {
                a.app.main.post(()->{loading.dialog.dismiss();a.app.message("Unable to read this period.");});
            }
        });
    }

    private void travel() {
        TimeRange range=a.range;
        scan("Travel patterns",range,study->{
            Ui.Sheet s=ui.new Sheet("Travel patterns",this::show);
            s.line(a.screen.rangeTitle(range)+" · "+Journey.distance(study.distance)+" · "+Journey.duration(study.total),true);
            s.line("Estimated from GPS. Choose All time on the map to include every recorded trip. Gaps are excluded.",false);
            for (String mode:new String[]{"Driving","Cycling","Walking","Stationary"}) {
                long duration=study.times.getOrDefault(mode,0L);
                s.line(mode+"    "+Journey.duration(duration),true);
                ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
                bar.setProgress(study.total==0?0:(int)Math.round(100.0*duration/study.total));
                s.content.addView(bar,ui.row(8));
            }
            s.option("Commutes & routines","Fastest trips, best departure hours and changes",R.drawable.ic_history,false,()->commutes(study));
            s.option("Traffic bottlenecks",study.delays.size()+" repeated slow spots",R.drawable.ic_pin,false,()->delays(study));
            if (!study.stops.isEmpty()) {
                s.line("Visits · overlaps stationary time",true);
                study.stops.entrySet().stream().sorted(Map.Entry.<String,Long>comparingByValue().reversed())
                        .limit(12).forEach(v->s.line(v.getKey()+"   "+Journey.duration(v.getValue()),false));
            }
            s.show();
        });
    }
    private void commutes(MotionStudy report) {
        Ui.Sheet s=ui.new Sheet("Commutes & routines",this::travel);
        s.line("Trips of 100 m or more with both endpoints within 250 m. Times use your current time zone. Tap a journey for its fastest recorded route.",false);
        List<Journey.Place> places=Prefs.places(a);
        if (report.commutes.isEmpty()) s.line("Try a longer period or All time.",true);
        int n=0;
        for (MotionStudy.Commute c:report.commutes) {
            if (++n>80) { s.line("Showing the 80 most frequent journeys.",false);break; }
            long[] slot=c.hours.get(c.bestHour());
            String label=Journey.near(c.from,places)+" → "+Journey.near(c.to,places);
            String text=c.count+" trips · Fastest "+Journey.duration(c.fastest.duration())+
                    " · Average "+Journey.duration(c.total/c.count);
            if (c.count>1) text+="\nBest departure "+c.bestHour()+":00 · "+Journey.duration(slot[0]/slot[1])+" average ("+slot[1]+")";
            if (c.count>=3) text+="\n"+(c.weekdays>=c.count*.8?"Weekday routine":"Recurring trip")+
                    " · Usual hour "+c.usualHour()+":00"+(c.change().isEmpty()?"":"\n"+c.change());
            s.option(label,text,0,false,()->a.changeRange(TimeRange.custom(c.fastest.start.time,c.fastest.end.time+1)));
        }
        s.show();
    }
    private void delays(MotionStudy report) {
        Ui.Sheet s=ui.new Sheet("Traffic bottlenecks",this::travel);
        s.line("Repeated slowdowns of 15 seconds to 3 minutes near the same spot, with driving before and after. Slow time includes traffic lights and other stops.",false);
        if (report.delays.isEmpty()) s.line("No repeated delays here. Try All time.",true);
        int n=0;
        for (MotionStudy.Delay d:report.delays) {
            if (++n>50) break;
            s.option(Journey.near(d.point,Prefs.places(a)),d.count+" visits · "+Journey.duration(d.time)+
                    " slow time · "+Journey.duration(d.time/d.count)+" average",0,false,()->focus(d.point));
        }
        s.show();
    }
    private void park() {
        scan("Find my car",TimeRange.preset(TimeRange.Kind.ALL),report->{
            Ui.Sheet s=ui.new Sheet("Find my car",this::show);
            Fix f=report.parking;
            s.line("Looks for the last drive followed by walking or a long stop. Traffic or transit can look like parking.",false);
            if (f==null) s.line("No likely parking spot yet. Keep tracking after you leave the vehicle.",true);
            else {
                s.line("Likely parked · "+a.screen.format(f.time,"MMM d")+" · "+a.screen.time(f.time,false),true);
                s.line(Journey.near(f,Prefs.places(a))+" · Straight-line direction while recording.",false);
                s.action("Guide me back",()->{s.dialog.dismiss();guide(new Guide(Guide.Mode.PARK,Collections.singletonList(f),0));focus(f);});
            }
            s.show();
        });
    }
    private void rules() {
        Ui.Sheet s=ui.new Sheet("Checkpoints & reminders",this::show);
        s.line("Uses saved fixes while tracking. Crossings are approximate. Uncertain fixes, private gaps and missed updates can hide an event.",false);
        if (!a.getSystemService(NotificationManager.class).areNotificationsEnabled())
            s.option("Enable notifications","Allow trip reminders in Android settings",0,false,()->
                    a.startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,a.getPackageName())));
        s.option("Review crossings","Recalculate times for this map period",R.drawable.ic_clock,false,this::review);
        s.line("Checkpoint lines",true);
        if (gateStart==null) s.option("Start line here","Select a point first or use the map center",0,false,()->{
            gateStart=pick(); redraw();a.app.message("Pan to the other end and choose Finish line.");
        });
        else {
            s.option("Finish line","Use the map center for the second endpoint",0,false,this::finishGate);
            s.option("Cancel line",null,0,false,()->{gateStart=null;redraw();});
        }
        for (Crossings.Gate g:gates) s.option(g.name,"View or remove checkpoint",0,false,()->{
            Ui.Sheet edit=ui.new Sheet(g.name,this::rules);
            edit.option("Show on map",null,0,false,()->focus(new Fix(0,0,0,g.lat,g.lon,0)));
            edit.option("Remove checkpoint",null,0,false,()->{gates.remove(g);saveGates();});
            edit.show();
        });
        s.line("Place reminders",true);
        s.option("Manage places","Long-press the map to save a location",R.drawable.ic_pin,false,a.explore::places);
        for (Journey.Place p:Prefs.places(a)) if (!p.block)
            s.option(p.name,p.radius+" m · Arrival or departure",0,prefs.contains(Crossings.key(p)),()->reminder(p));
        s.show();
    }
    private void finishGate() {
        Fix start=gateStart,end=center();
        double d=Track.meters(start,end);
        if (d<5 || d>10000) { a.app.message("Move the map center 5 m to 10 km from the first point.");return; }
        Ui.Sheet s=ui.new Sheet("Finish line",this::rules);
        EditText name=s.input("Line name","Checkpoint "+(gates.size()+1),false);
        s.line(Journey.distance(d)+" · Notify on crossings in either direction.",false);
        s.action("Save checkpoint",()->{
            String text=name.getText().toString().trim();
            if (text.isEmpty()) {name.setError("Enter a name");return;}
            gates.add(new Crossings.Gate(text,start.lat,start.lon,end.lat,end.lon));
            gateStart=null;s.dialog.dismiss();saveGates();
        });
        s.show();
    }
    private void saveGates() {
        JSONArray list=new JSONArray();
        try {for (Crossings.Gate g:gates) list.put(g.json());}
        catch (JSONException e) {a.app.message("Invalid coordinates");return;}
        prefs.edit().putString(FieldAlerts.GATES,list.toString()).apply();redraw();
    }
    private void reminder(Journey.Place p) {
        Ui.Sheet s=ui.new Sheet(p.name,this::rules);
        String key=Crossings.key(p),rule=prefs.getString(key,"");
        EditText message=s.input("Reminder",rule.isEmpty()?"":rule.substring(1),false);
        for (String mode:new String[]{"Arrive","Leave","Both"}) {
            String code=mode.substring(0,1);
            s.option(mode,null,0,rule.startsWith(code),()->{
                prefs.edit().putString(key,code+message.getText().toString().trim()).apply();
                a.app.message("Reminder saved");
            });
        }
        if (!rule.isEmpty()) s.option("Remove reminder",null,0,false,()->prefs.edit().remove(key).apply());
        s.show();
    }
    private void review() {
        Crossings set=FieldAlerts.load(prefs,Prefs.places(a));
        ArrayDeque<String> hits=new ArrayDeque<>();
        analyze("Review crossings",a.range,f->set.accept(f,msg->{
            if (hits.size()>=100) hits.removeLast();
            hits.addFirst(java.time.Instant.ofEpochMilli(f.time).atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm:ss"))+" · "+msg);
        }),()->{},()->{
            Ui.Sheet s=ui.new Sheet("Review crossings",this::rules);
            s.line("Latest 100 matches using today’s rules. Times refer to the first fix after each transition.",false);
            if (hits.isEmpty()) s.line("No crossings in this period.",true);
            for (String hit:hits) s.line(hit,false);
            s.show();
        });
    }

    @Override Fix pendingGate() { return gateStart; }
}
