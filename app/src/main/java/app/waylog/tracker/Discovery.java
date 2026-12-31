package app.waylog.tracker;

import android.content.Context;
import org.json.*;
import org.mapsforge.core.model.*;
import org.mapsforge.map.reader.MapFile;
import java.io.*;
import java.util.*;
import static app.waylog.tracker.Track.Fix;

/** Lifetime discovery from a streamed scan. No extra location database. */
final class Discovery {
    static final int LIMIT=200000;
    final Map<Long,Long> first=new HashMap<>();
    final Map<String,Fix> cities=new TreeMap<>();
    final Set<String> countries=new TreeSet<>();
    final Map<Integer,List<City>> gazetteer=new HashMap<>();
    final File region;
    final Streets streets;
    final TimeRange period;
    int additions;
    double distance;
    boolean capped;
    private Fix last;
    private long previous=Long.MIN_VALUE;

    Discovery(Context context,Fix center,TimeRange period) {
        this.period=period;
        streets=new Streets(center);
        region=new RegionLibrary(context.getFilesDir()).get(Prefs.prefs(context).getString("activeOfflineRegion","region.map"));
    }
    private static final class City {
        String name,country;
        double lat,lon;
    }
    void load(Context c) {
        try (BufferedReader in=new BufferedReader(new InputStreamReader(
                c.getAssets().open("cities.txt"),java.nio.charset.StandardCharsets.UTF_8))) {
            String text;
            while ((text=in.readLine())!=null) {
                JSONArray row=new JSONArray(text);
                City city=new City();
                city.name=row.getString(0);city.country=row.getString(1);
                city.lat=row.getDouble(3);city.lon=row.getDouble(2);
                int key=band(city.lat,city.lon);
                gazetteer.computeIfAbsent(key,k->new ArrayList<>()).add(city);
            }
        } catch (IOException|JSONException ignored) { gazetteer.clear(); }
    }
    static int band(double lat,double lon) {
        return (int)Math.floor(lat)*360+Math.floorMod((int)Math.floor(lon+180),360);
    }
    static long cell(Fix f) {
        int row=(int)Math.floor((f.lat+90)*1000);
        double factor=Math.cos(Math.toRadians((row+.5)/1000-90));
        return ((long)row<<32)+(long)Math.floor((f.lon+180)*1000*factor);
    }
    private void locate(Fix f) {
        double nearest=15000;
        City found=null;
        for (int x=-1;x<=1;x++) for (int y=-1;y<=1;y++) {
            List<City> band=gazetteer.get(band(f.lat+y,f.lon+x));
            if (band==null) continue;
            for (City c:band) {
                double d=Track.meters(f.lat,f.lon,c.lat,c.lon);
                if (d<nearest) {nearest=d; found=c;}
            }
        }
        if (found!=null) {
            countries.add(found.country);
            cities.putIfAbsent(found.name+" · "+found.country,f);
        }
    }
    void accept(Fix f) {
        boolean joined=last!=null && Track.joins(last,f);
        if (joined) distance+=Track.meters(last,f);
        streets.visit(f,joined?last:null);
        last=f;
        long id=cell(f);
        if (previous==id) return;
        previous=id;
        if (first.containsKey(id)) return;
        if (first.size()>=LIMIT) {capped=true;return;}
        first.put(id,f.time);
        if (f.time>=period.start && f.time<period.end) additions++;
        locate(f);
    }

    /** Uniformly sample street length within one map tile. Count only nearby observed paths. */
    static final class Streets {
        static final int ZOOM=15, N=1<<ZOOM;
        final int tileX,tileY;
        final double west,south,east,north,scale;
        final Set<Long> visits=new HashSet<>();
        double length,covered;
        Streets(Fix center) {
            double rad=Math.toRadians(Math.max(-85,Math.min(85,center.lat)));
            tileX=Math.min(N-1,(int)((center.lon+180)/360*N));
            tileY=(int)((.5-Math.log(Math.tan(Math.PI/4+rad/2))/(2*Math.PI))*N);
            west=360.0*tileX/N-180;east=west+360.0/N;
            north=latitude(tileY);south=latitude(tileY+1);
            scale=111195*Math.cos(rad);
        }
        double latitude(int y) {return Math.toDegrees(Math.atan(Math.sinh(Math.PI*(1-2.0*y/N))));}
        boolean inside(double lat,double lon,double margin) {
            return lat>=south-margin && lat<north+margin && lon>=west-margin && lon<east+margin;
        }
        long key(double lat,double lon) {
            return Math.round((lat-south)*111195/10)*10000+Math.round((lon-west)*scale/10);
        }
        void visit(Fix p,Fix prev) {
            if (!inside(p.lat,p.lon,.003) && (prev==null || !inside(prev.lat,prev.lon,.003))) return;
            visits.add(key(p.lat,p.lon));
            if (prev==null) return;
            double d=Track.meters(prev,p);
            if (d>250) return;
            int n=(int)Math.ceil(d/10);
            for (int i=1;i<n;i++) visits.add(key(prev.lat+(p.lat-prev.lat)*i/n,prev.lon+(p.lon-prev.lon)*i/n));
        }
        boolean near(long key) {
            for (int x=-2;x<=2;x++) for (int y=-2;y<=2;y++)
                if (x*x+y*y<=5 && visits.contains(key+10000*y+x)) return true;
            return false;
        }
        void segment(double lat,double lon,double endLat,double endLon) {
            double d=Track.meters(lat,lon,endLat,endLon);
            int n=(int)Math.ceil(d/12);
            if (n>5000) return;
            for (int i=0;i<n;i++) {
                double y=lat+(endLat-lat)*(i+.5)/n,x=lon+(endLon-lon)*(i+.5)/n;
                if (!inside(y,x,0)) continue;
                length+=d/n;
                if (near(key(y,x))) covered+=d/n;
            }
        }
        void measure(File region) {
            if (region==null || !region.isFile()) return;
            MapFile map=null;
            try {
                map=new MapFile(region);
                Tile tile=new Tile(tileX,tileY,(byte)ZOOM,256);
                var result=map.readMapData(tile);
                if (result==null) return;
                for (var way:new HashSet<>(result.ways)) {
                    boolean street=false;
                    for (Tag tag:way.tags) if ("highway".equals(tag.key)) street=true;
                    if (!street) continue;
                    for (LatLong[] path:way.latLongs) for (int i=1;i<path.length;i++)
                        segment(path[i-1].latitude,path[i-1].longitude,path[i].latitude,path[i].longitude);
                }
            } catch (RuntimeException ignored) { length=covered=0; }
            finally { if (map!=null) map.close(); }
        }
    }
}
