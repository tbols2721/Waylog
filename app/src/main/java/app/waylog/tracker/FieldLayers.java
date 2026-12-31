package app.waylog.tracker;

import android.content.SharedPreferences;
import android.graphics.*;
import java.util.*;
import java.util.function.Consumer;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.Projection;
import static app.waylog.tracker.Track.Fix;

abstract class FieldLayers {
    final MainActivity a;
    final Ui ui;
    final SharedPreferences prefs;
    final List<Crossings.Gate> gates;
    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Point pixel=new Point();
    private final GeoPoint geo=new GeoPoint(0.0,0.0);
    private final PorterDuffXfermode cut=new PorterDuffXfermode(PorterDuff.Mode.DST_OUT);
    final float dp;
    Guide guide;
    boolean fog;
    HistoricalMap era;
    Discovery discoveries;

    FieldLayers(MainActivity activity) {
        a=activity;ui=a.ui;dp=ui.density;prefs=Prefs.prefs(a);
        fog=prefs.getBoolean("fog",false);
        gates=Crossings.gates(prefs.getString(FieldAlerts.GATES,"[]"));
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
    }
    abstract Fix pendingGate();
    abstract void show();
    abstract void analyze(String label,TimeRange range,Consumer<Fix> sample,Runnable finish,Runnable display);
    void redraw() { a.screen.map.invalidate(); }
    void focus(Fix f) { locate(f,16.5); }
    void locate(Fix f,double zoom) {
        a.browseMap();
        a.screen.map.getController().setZoom(zoom);
        a.screen.map.getController().setCenter(new GeoPoint(f.lat,f.lon));redraw();
    }
    Fix center() {
        var p=a.screen.map.getMapCenter();
        return new Fix(0,0,0,p.getLatitude(),p.getLongitude(),0);
    }
    Fix pick() { return a.selected>=0 && a.selected<a.track.fixes.size()?a.track.fixes.get(a.selected):center(); }

    void discovery() {
        Discovery atlas=new Discovery(a,center(),a.range);
        boolean[] initialized={false};
        analyze("Exploration atlas",TimeRange.preset(TimeRange.Kind.ALL),f->{
            if (!initialized[0]) {atlas.load(a);initialized[0]=true;}
            atlas.accept(f);
        },()->atlas.streets.measure(atlas.region),()->{
            Ui.Sheet s=ui.new Sheet("Exploration atlas",this::show);
            s.line(atlas.first.size()+(atlas.capped?"+":"")+" areas  ·  "+Journey.distance(atlas.distance)+" all time",true);
            s.line(atlas.additions+" first visits · "+a.screen.rangeTitle(atlas.period)+
                    ". Counts approximately 110 m cells containing a saved fix.",false);
            if (atlas.capped) s.line("First visits and cities use the first "+Discovery.LIMIT+" areas.",false);
            s.option("First visits",discoveries==null?"Mark first arrivals in green":"Hide first arrivals",0,discoveries!=null,()->{
                discoveries=discoveries==null?atlas:null;redraw();
            });
            s.line("Street completion",true);
            Discovery.Streets roads=atlas.streets;
            if (roads.length>0) {
                s.line(Math.round(roads.covered*100/roads.length)+"%  ·  "+Journey.distance(roads.covered)+" of "+
                        Journey.distance(roads.length),true);
                s.line("Streets and paths within the map center’s zoom 15 tile. A route passing within about 25 m counts. Nearby parallel roads may overlap.",false);
                s.option("Show tile","Orange outline · © OpenStreetMap contributors",0,false,()->{
                    region=roads;locate(new Fix(0,0,0,(roads.north+roads.south)/2,(roads.east+roads.west)/2,0),13.5);
                });
            } else s.option("Offline streets",atlas.region!=null && atlas.region.isFile()?"No streets at the map center. Try another region.":
                    "Install a regional map to measure completion",0,false,a.offline::options);
            if (region!=null) s.option("Hide tile",null,0,false,()->{region=null;redraw();});
            s.line("Challenges · all time",true);
            goal(s,"Scout",atlas.first.size(),25,"areas");
            goal(s,"Trailblazer",atlas.first.size(),500,"areas");
            goal(s,"Century",(int)(atlas.distance/1000),100,"km");
            goal(s,"City hopper",atlas.cities.size(),5,"cities");
            s.line("Travel atlas · "+atlas.cities.size()+(atlas.cities.size()==1?" city":" cities")+
                    " · "+atlas.countries.size()+(atlas.countries.size()==1?" country":" countries"),true);
            s.line("Approximate. Nearest Natural Earth city within 15 km. Tap to see your first visit. The desktop atlas also checks regional boundaries.",false);
            atlas.cities.entrySet().stream().limit(80).forEach(row->s.option(row.getKey(),
                    a.screen.format(row.getValue().time,"MMM d, yyyy"),0,false,()->focus(row.getValue())));
            if (atlas.cities.size()>80) s.line("Showing the first 80 cities alphabetically.",false);
            s.show();
        });
    }
    private Discovery.Streets region;
    private void goal(Ui.Sheet sheet,String name,int count,int goal,String units) {
        sheet.line((count>=goal?"✓  ":"")+name+"   "+Math.min(count,goal)+" / "+goal+" "+units,false);
    }
    void history() {
        Ui.Sheet s=ui.new Sheet("Historical maps",this::show);
        if (era!=null) s.option("Clear historical layer",null,0,false,()->{era=null;redraw();});
        s.option("Explore events","Games, earthquakes and landmarks by distance",R.drawable.ic_pin,false,()->open(0));
        s.line("World borders",true);
        s.line("Approximate boundaries over today’s map. Zoom out to see more. Select an era to view its events.",false);
        for (int year:HistoricalMap.YEARS) s.option(String.valueOf(year),null,0,era!=null&&year==era.year,()->open(year));
        s.line("Historical Basemaps © A. Ourednik & contributors · GPL-3.0. Events include USGS ComCat earthquakes of magnitude 7.9+ from 1900–2025. Locations are approximate. Credits and data licenses ship with Waylog.",false);
        s.show();
    }
    private void open(int year) {
        Fix origin=center();
        HistoricalMap next=new HistoricalMap(year);
        Ui.Sheet loading=ui.new Sheet("Historical maps");
        loading.line("Reading offline map…",false);loading.show();
        a.app.analytics.execute(()->{
            try {
                next.read(a);
                next.events.sort(Comparator.comparingDouble(e->Track.meters(origin,e.fix)));
            } catch (java.io.IOException|org.json.JSONException ex) {
                a.app.main.post(()->{loading.dialog.dismiss();a.app.message("Couldn’t load this map.");});return;
            }
            a.app.main.post(()->{
                if (!loading.dialog.isShowing() || !a.guard.visible()) return;
                loading.dialog.dismiss();
                era=next;
                if (year!=0) locate(origin,Math.min(4.5,a.screen.map.getZoomLevelDouble()));
                redraw();
                Ui.Sheet s=ui.new Sheet(year==0?"Historical events":year+" · Events",this::history);
                if (year!=0) s.option("View "+year+" borders","Events shown within 10 years of this map",0,false,this::redraw);
                s.line("Nearest to the original map center",true);
                int n=0;
                for (HistoricalMap.Event e:next.events) {
                    if (year!=0 && Math.abs(e.year-year)>10) continue;
                    n++;
                    s.option(e.year+" · "+e.title,Journey.distance(Track.meters(origin,e.fix)),0,false,()->{
                        next.selected=e;locate(e.fix,6.5);
                    });
                }
                if (n==0) s.line("No catalogued events in this era.",false);
                s.show();
            });
        });
    }

    void background(Canvas c,Projection p) {
        if (era!=null) {
            era.draw(c,p,pen,dp);
            for (HistoricalMap.Event event:era.events) {
                if (era.year!=0 && Math.abs(event.year-era.year)>10) continue;
                dot(c,p,event.fix,event==era.selected?0xffdd2360:0xffa64b15,event==era.selected?8:3);
            }
        }
        if (a.track.fixes.isEmpty()) highlight(c,p,null,null,null);
    }
    void mask(Canvas c,Projection p,Path line,float[] xs,float[] ys,Track track) {
        if (!fog) return;
        int saved=c.saveLayer(0,0,p.getWidth(),p.getHeight(),null);
        c.drawColor(ui.retro?0xef130826:0xe2162944);
        pen.setXfermode(cut);
        for (int k=2;k>=0;k--) {
            pen.setColor(k==0?Color.BLACK:0x55000000);
            pen.setStyle(Paint.Style.STROKE);
            float radius=(35+k*9)*dp;
            pen.setStrokeWidth(radius*2);
            c.drawPath(line,pen);
            pen.setStyle(Paint.Style.FILL);
            for (int i=0;i<track.fixes.size();i++) if (!track.fixes.get(i).connected)
                c.drawCircle(xs[i],ys[i],radius,pen);
        }
        pen.setXfermode(null);
        c.restoreToCount(saved);
    }
    void highlight(Canvas c,Projection p,float[] xs,float[] ys,Track track) {
        if (track!=null && discoveries!=null) {
            float xx=Float.NaN,yy=Float.NaN;
            for (int i=0;i<track.fixes.size();i++) {
                if (xs[i]<0 || ys[i]<0 || xs[i]>p.getWidth() || ys[i]>p.getHeight() ||
                        Math.abs(xx-xs[i])+Math.abs(yy-ys[i])<10*dp) continue;
                Fix f=track.fixes.get(i);
                Long first=discoveries.first.get(Discovery.cell(f));
                if (first!=null && f.time==first) pin(c,xx=xs[i],yy=ys[i],0xff058754,4);
            }
        }
        if (region!=null) {
            project(p,region.north,region.west);
            int x=pixel.x,y=pixel.y;
            project(p,region.south,region.east);
            pen.setColor(0xffea7815);pen.setStrokeWidth(2*dp);pen.setStyle(Paint.Style.STROKE);
            c.drawRect(x,y,pixel.x,pixel.y,pen);
        }
        for (Crossings.Gate gate:gates) {
            project(p,gate.lat,gate.lon);
            int x=pixel.x,y=pixel.y;
            project(p,gate.endLat,gate.endLon);
            if (Math.abs(pixel.x-x)>p.getWorldMapSize()/2) continue;
            pen.setColor(0xffef5412);pen.setStrokeWidth(dp*3);c.drawLine(x,y,pixel.x,pixel.y,pen);
            pin(c,x,y,0xffef5412,4);pin(c,pixel.x,pixel.y,0xffef5412,4);
        }
        if (pendingGate()!=null) {
            dot(c,p,pendingGate(),0xffef5412,6);
            pin(c,p.getWidth()/2f,p.getHeight()/2f,0xffef5412,3);
        }
        if (guide!=null) {
            dot(c,p,guide.target,0xffe36b0a,7);
            dot(c,p,guide.live,0xff039b70,6);
            dot(c,p,guide.ghost,0xffff297e,6);
        }
    }
    private void project(Projection p,double lat,double lon) {
        geo.setCoords(lat,lon);p.toPixels(geo,pixel);
    }
    private void dot(Canvas c,Projection p,Fix fix,int color,int r) {
        if (fix==null) return;
        project(p,fix.lat,fix.lon);pin(c,pixel.x,pixel.y,color,r);
    }
    private void pin(Canvas c,float x,float y,int color,int r) {
        pen.setStyle(Paint.Style.FILL);
        pen.setColor(Color.WHITE);c.drawCircle(x,y,(r+1.6f)*dp,pen);
        pen.setColor(color);c.drawCircle(x,y,r*dp,pen);
    }
}
