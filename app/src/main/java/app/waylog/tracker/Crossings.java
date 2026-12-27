package app.waylog.tracker;

import java.util.*;
import org.json.*;
import static app.waylog.tracker.Track.Fix;

/** Observed transitions only. A new session or privacy gap initializes state silently. */
final class Crossings {
    static final class Gate {
        final String name;
        final double lat,lon,endLat,endLon;
        Gate(String name,double a,double b,double c,double d) {
            this.name=name; lat=a;lon=b;endLat=c;endLon=d;
        }
        double side(Fix p) {
            return wrap(endLon-lon)*(p.lat-lat)-(endLat-lat)*wrap(p.lon-lon);
        }
        boolean crosses(Fix a,Fix b) {
            double s=side(a), t=side(b);
            if (s==0 || s*t>0 || Math.abs(wrap(a.lon-lon)-wrap(b.lon-lon))>180) return false;
            double portion=s/(s-t);
            double dx=wrap(a.lon-lon)+portion*wrap(b.lon-a.lon), dy=a.lat-lat+portion*(b.lat-a.lat);
            double u=Math.abs(endLat-lat)>Math.abs(wrap(endLon-lon)) ? dy/(endLat-lat) : dx/wrap(endLon-lon);
            return u>=0 && u<=1;
        }
        static double wrap(double d) { return d-360*Math.rint(d/360); }
        JSONObject json() throws JSONException {
            return new JSONObject().put("label",name).put("a",lat).put("b",lon).put("c",endLat).put("d",endLon);
        }
    }
    static List<Gate> gates(String value) {
        List<Gate> result=new ArrayList<>();
        try {
            JSONArray all=new JSONArray(value);
            for (int i=0;i<all.length();i++) {
                JSONObject item=all.getJSONObject(i);
                result.add(new Gate(item.getString("label"),item.getDouble("a"),item.getDouble("b"),
                        item.getDouble("c"),item.getDouble("d")));
            }
        } catch (JSONException ignored) { result.clear(); }
        return result;
    }
    static final class Fence {
        final Journey.Place place;
        final boolean arrival,departure;
        final String message;
        Boolean inside;
        Fence(Journey.Place place, boolean arrival, boolean departure, String message) {
            this.place=place; this.arrival=arrival; this.departure=departure; this.message=message;
        }
        String check(Fix p) {
            double d=Track.meters(p.lat,p.lon,place.lat,place.lon);
            double margin=Math.min(place.radius*.25,Math.max(3,Float.isFinite(p.accuracy)?p.accuracy:5));
            if (Math.abs(d-place.radius)<=margin) return null;
            boolean now=d<place.radius;
            Boolean old=inside;
            inside=now;
            if (old==null || now==old || !(now?arrival:departure)) return null;
            return (now?"Arrived at ":"Left ")+place.name+(message.isEmpty()?"":" · "+message);
        }
    }
    static String key(Journey.Place p) { return "fence."+p.name+"|"+p.lat+"|"+p.lon+"|"+p.radius; }
    final List<Gate> lines;
    final List<Fence> fences=new ArrayList<>();
    private final Map<Gate,Long> times=new HashMap<>();
    private Fix previous;
    Crossings(List<Gate> gates) { lines=gates; }
    void reset() {
        previous=null;
        times.clear();
        for (Fence f:fences) f.inside=null;
    }
    void accept(Fix p, java.util.function.Consumer<String> notify) {
        if (p.accuracy>65) { reset(); return; }
        if (previous==null || !Track.joins(previous,p)) reset();
        if (previous!=null) for (Gate g:lines) {
            if (g.crosses(previous,p) && p.time-times.getOrDefault(g,-60000L)>=30000L) {
                times.put(g,p.time);
                notify.accept("Crossed "+g.name);
            }
        }
        for (Fence f:fences) {
            String msg=f.check(p);
            if (msg!=null) notify.accept(msg);
        }
        previous=p;
    }
}
