package app.waylog.tracker;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.graphics.*;
import android.text.InputType;
import android.widget.*;
import org.osmdroid.api.IGeoPoint;
import org.osmdroid.tileprovider.tilesource.*;
import org.osmdroid.util.MapTileIndex;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;

final class Explore {
    private final MainActivity a;
    private final Ui ui;
    private final SharedPreferences prefs;
    private final TrackerView view;
    private final WaylogApp app;

    Explore(MainActivity a) {
        this.a=a; ui=a.ui; app=a.app; prefs=Prefs.prefs(a); view=a.screen;
    }
    private void scan(TimeRange range, Journey.Place target, Consumer<Journey> show) {
        app.analytics.execute(()->{
            Journey route=new Journey(target,target==null?prefs:null);
            app.store.scan(range,null,Collections.emptyList(),route::accept);
            route.finish();
            if (target==null) Journal.join(route.legs,prefs);
            app.main.post(()->{ if (a.guard.visible()) show.accept(route); });
        });
    }
    void timeline(Journey.Place target) {
        TimeRange range=target==null ? a.range : TimeRange.preset(TimeRange.Kind.ALL);
        scan(range,target,route->{
            List<Journey.Leg> legs=target==null ? route.legs : route.visits;
            if (legs.isEmpty()) {
                app.message(target==null?"No points recorded in this period.":"No visits found in saved history.");
                return;
            }
            ArrayList<Journey.Place> places=Prefs.places(a);
            String title=target==null ? "Timeline · "+view.rangeTitle(range) : "Visits · "+target.name;
            // Build labels only for rows the dialog actually displays.
            ArrayAdapter<Journey.Leg> items = new ArrayAdapter<>(a, android.R.layout.simple_list_item_1, legs) {
                @Override public android.view.View getView(int i, android.view.View recycled, android.view.ViewGroup parent) {
                    TextView row = recycled instanceof TextView ? (TextView) recycled : ui.text("", 16, Ui.INK, false);
                    row.setPadding(ui.dp(24), ui.dp(12), ui.dp(24), ui.dp(12));
                    Journey.Leg leg=legs.get(i);
                    String label=leg.stop ? (target==null ? "Stop · "+Journey.near(leg.start,places) : "Visit") :
                            Journal.mode(prefs,leg)+" · "+Journey.distance(leg.meters);
                    String titleEdit=prefs.getString(Journal.key(leg,"name"),"");
                    if (!titleEdit.isEmpty() && target==null) label=titleEdit+" · "+label;
                    row.setText(view.format(leg.start.time,"MMM d")+"   "+view.time(leg.start.time,false)+" – "+
                            view.time(leg.end.time,false)+"\n"+label+"  ·  "+Journey.duration(leg.duration()));
                    return row;
                }
            };
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle(title).setAdapter(items,(d,i)->{
                Journey.Leg leg=legs.get(i);
                Track.Fix selected=a.selected>=0?a.track.fixes.get(a.selected):null;
                a.changeRange(TimeRange.custom(leg.start.time,leg.end.time+1));
                Ui.Sheet s=ui.new Sheet(leg.stop ? "Visit" : Journal.mode(prefs,leg));
                s.line(view.format(leg.start.time,"MMM d, yyyy")+" · "+Journey.duration(leg.duration()),true);
                s.line("Arrived  "+view.time(leg.start.time,true)+"\nEnded  "+view.time(leg.end.time,true)+"\n"+
                        Journey.near(leg.start,places)+(leg.stop?"":"  →  "+Journey.near(leg.end,places)),false);
                if (target==null) {
                    String name=prefs.getString(Journal.key(leg,"name"),"");
                    s.option("Edit trip & notes",name.isEmpty()?"Name, photo, category, activity and boundaries":name,0,false,
                            ()->a.journal.edit(leg,i+1<legs.size()?legs.get(i+1):null,selected));
                    boolean sharedStart=i>0&&Journal.canJoin(legs.get(i-1),leg);
                    boolean sharedEnd=i+1<legs.size()&&Journal.canJoin(leg,legs.get(i+1));
                    s.option("Delete trip GPS points…","Preview this recording segment; shared endpoints retained",0,false,
                            ()->a.data.history.deleteTrip(leg,sharedStart,sharedEnd));
                }
                if (!leg.stop) {
                    s.line("Activity estimate",true);
                    s.line(leg.estimate().label()+". "+leg.estimate().reason,false);
                    s.line("Mileage purpose",true);
                    s.option("Review mileage","Business or personal, vehicle and detailed purpose",0,false,
                            ()->new MileageInbox(a).review(leg,"Confirm the details of this trip."));
                    for (String tag : new String[]{"Business","Personal","Unclassified"}) {
                        s.option(tag,null,0,tag.equals(prefs.getString(leg.key(),"Unclassified")),
                                ()->prefs.edit().putString(leg.key(),tag).apply());
                    }
                }
                s.option("Save starting place",null,0,false,()->editPlace(null,leg.start.lat,leg.start.lon));
                s.action("View on map",s.dialog::dismiss);
                s.show();
            }).setNegativeButton("Close",null).create();
            if (a.guard.show(dialog)) dialog.show();
        });
    }

    void stats() {
        Track track=a.track;
        Ui.Sheet s=ui.new Sheet("Travel insights");
        s.line(view.rangeTitle(a.range)+"  ·  "+Journey.distance(track.distance)+"  ·  "+Journey.duration(track.duration),true);
        Track.Fix latest=track.last();
        s.line("Latest  "+(latest==null?"—":Journey.speed(latest.speed))+
                "\nAverage  "+Journey.speed(track.duration==0?Double.NaN:track.distance*1000/track.duration)+
                "\nMaximum  "+Journey.speed(track.count==0?Double.NaN:track.maxSpeed),false);
        s.option("Mileage inbox","Review suggested purposes and assign vehicles",0,false,()->new MileageInbox(a).open());
        s.option("Mileage report","Tag trips in Timeline, then export business and personal miles as CSV.",0,false,
                ()->a.createFile(a.range,Exchange.Format.MILEAGE));
        s.line("Calendar totals",true);
        LocalDate today=LocalDate.now();
        ZoneId zone=ZoneId.systemDefault();
        LocalDate[] dates={today,today.minusDays(today.getDayOfWeek().getValue()-1),today.withDayOfMonth(1),today.withDayOfYear(1)};
        String[] labels={"Today","This week","This month","This year"};
        TextView[] totals=new TextView[dates.length];
        long[] starts=new long[dates.length];
        for (int i=0;i<dates.length;i++) {
            int j=i;
            starts[i]=dates[i].atStartOfDay(zone).toInstant().toEpochMilli();
            totals[i]=s.line(labels[i]+"  ·  Calculating…",false);
            totals[i].setMinHeight(ui.dp(50));
            totals[i].setOnClickListener(v->{
                s.dialog.dismiss();
                a.changeRange(TimeRange.custom(starts[j],today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()));
            });
        }
        s.line("Tap a total to see the route. Speed uses GPS or an estimate from consecutive positions when readings are missing or zero despite movement. Trip activity estimates use GPS speed, accuracy, altitude and available step cadence. Review uncertain results; GPS alone cannot distinguish driving from transit. Stops last at least 3 minutes within 60 m.",false);
        CancellationSignal request = new CancellationSignal();
        s.dialog.setOnDismissListener(dialog -> request.cancel());
        s.show();
        app.analytics.execute(() -> {
            TimeRange period = TimeRange.custom(Math.min(starts[1], starts[3]),
                    today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli());
            TrackStore.Summary result;
            try {
                result = app.store.summarize(period, request, starts);
            } catch (OperationCanceledException ignored) {
                return;
            }
            app.main.post(() -> {
                if (!s.dialog.isShowing()) return;
                for (int i = 0; i < starts.length; i++) {
                    totals[i].setText(labels[i] + "  ·  " + Journey.distance(result.meters[i]) +
                            "  ·  " + Journey.duration(result.duration[i]));
                }
            });
        });
    }

    void places() {
        Ui.Sheet s=ui.new Sheet("Places & visits");
        int index=a.selected;
        IGeoPoint center=view.map.getMapCenter();
        double lat=index>=0?a.track.fixes.get(index).lat:center.getLatitude();
        double lon=index>=0?a.track.fixes.get(index).lon:center.getLongitude();
        s.line("Search all history around a location. Long-press the map to pick any spot, or select a point on your route.",false);
        Journey.Place home=Prefs.home(prefs);
        s.option("Home",home==null?"Set home address and location":"Edit saved home",0,false,
                ()->editPlace(home,home==null?lat:home.lat,home==null?lon:home.lon,"Home",true,lat,lon));
        s.option(index>=0?"Use selected point":"Use map center",String.format(Locale.US,"%.5f, %.5f",lat,lon),0,false,()->editPlace(null,lat,lon));
        s.option("Discover frequent places","Suggest locations from repeated stops",0,false,()->
                scan(TimeRange.preset(TimeRange.Kind.ALL),null,j->a.journal.discover(j,Prefs.places(a))));
        for (Journey.Place p:Prefs.places(a)) if (!p.home()) {
            s.option(p.name,Units.current().height(p.radius)+(p.block?"  ·  No recording":p.hidden?"  ·  Private zone":""),0,false,()->editPlace(p,p.lat,p.lon));
        }
        s.show();
    }
    void editPlace(Journey.Place old,double lat,double lon) {
        editPlace(old,lat,lon,"");
    }
    void editPlace(Journey.Place old,double lat,double lon,String suggested) {
        editPlace(old,lat,lon,suggested,false,lat,lon);
    }
    private void editPlace(Journey.Place old,double lat,double lon,String suggested,boolean home,double mapLat,double mapLon) {
        Ui.Sheet s=ui.new Sheet(home?"Home":old==null?"Find or save a place":"Edit place");
        EditText name=s.input(home?"Street address (optional)":"Name",old==null?(home?"":suggested):home?old.address:old.name,false);
        if (home) {
            name.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
            name.setSaveEnabled(false);
            name.setImeOptions(name.getImeOptions()|android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            s.line("Street address is local only. No online lookup. Set the location below; Home details are excluded from backups.",false);
            s.dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        }
        s.line("Latitude, longitude",false);
        EditText point=s.input("Coordinates",home&&old==null?"":lat+", "+lon,false);
        if (home) {
            s.action("Use map point",()->point.setText(mapLat+", "+mapLon));
            s.action("Use current GPS fix",()->{
                Track.Fix fix=app.current;
                if (fix==null) app.message("No current fix. Select a map point or enter coordinates.");
                else point.setText(fix.lat+", "+fix.lon);
            });
        }
        Units units=Units.current();
        s.line("Radius ("+units.smallLabel+")",false);
        EditText radius=s.input("Radius",units.radiusInput(old==null?100:old.radius),false);
        radius.setInputType(InputType.TYPE_CLASS_NUMBER);
        CheckBox hidden=new CheckBox(a);
        hidden.setText("Private zone · exclude from exports");
        hidden.setChecked(old!=null?old.hidden:home);
        s.content.addView(hidden,ui.row(54));
        CheckBox block=new CheckBox(a);
        block.setText("Do not record inside this zone");
        block.setChecked(old!=null && old.block);
        hidden.setEnabled(!block.isChecked());
        block.setOnCheckedChangeListener((v,checked)->{
            if (checked) hidden.setChecked(true);
            hidden.setEnabled(!checked);
        });
        s.content.addView(block,ui.row(54));
        s.line("Private zones omit existing points from exports. Do not record also discards new fixes inside the zone. GPS still checks for departure. Nearby points may reveal the area.",false);
        Consumer<Boolean> use=save->{
            try {
                String[] pair=point.getText().toString().split(",");
                double x=Double.parseDouble(pair[0].trim()),y=Double.parseDouble(pair[1].trim());
                int r=units.radiusMeters(radius.getText().toString());
                String label=home?"Home":name.getText().toString().trim();
                if (pair.length!=2 || !(Math.abs(x)<=90) || !(Math.abs(y)<=180) || r<10 || r>100000)
                    throw new IllegalArgumentException();
                if (save && label.isEmpty()) { app.message("Enter a name first.");return; }
                Journey.Place p=new Journey.Place(label.isEmpty()?"Search area":label,x,y,r,hidden.isChecked(),block.isChecked(),
                        home?name.getText().toString().trim():null);
                if (save) {
                    if (home) {
                        if (!Prefs.saveHome(prefs,p)) {app.message("Could not save Home.");return;}
                        if (old!=null && (p.block || !Crossings.key(p).equals(Crossings.key(old))))
                            prefs.edit().remove(Crossings.key(old)).apply();
                        app.message("Home saved");
                        s.dialog.dismiss();
                        return;
                    }
                    ArrayList<Journey.Place> list=Prefs.places(a);
                    if (old!=null) list.removeIf(item->!item.home() && item.name.equalsIgnoreCase(old.name));
                    for (Journey.Place item:list) if (!item.home() && item.name.equalsIgnoreCase(label)) {
                        app.message("Choose a different place name.");return;
                    }
                    list.add(p);
                    if (old!=null && (p.block || !Crossings.key(p).equals(Crossings.key(old))))
                        Prefs.prefs(a).edit().remove(Crossings.key(old)).apply();
                    Prefs.save(a,list);
                    app.message("Place saved");
                } else timeline(p);
                s.dialog.dismiss();
            } catch (RuntimeException e) { app.message("Check coordinates and use a radius from "+units.radiusRange()+"."); }
        };
        s.action("Search all visits",()->use.accept(false));
        s.action(home?"Save Home":"Save place",()->use.accept(true));
        if (old!=null) s.option(home?"Remove Home":"Remove place",null,0,false,()->{
            AlertDialog confirm=new AlertDialog.Builder(a).setMessage("Remove this place and its export restrictions?")
                    .setPositiveButton("Remove",(d,w)->{
                        if (home) {
                            if (!Prefs.saveHome(prefs,null)) {app.message("Could not remove Home.");return;}
                            prefs.edit().remove(Crossings.key(old)).apply();
                            return;
                        }
                        ArrayList<Journey.Place> list=Prefs.places(a);
                        list.removeIf(p->!p.home() && p.name.equals(old.name));
                        Prefs.prefs(a).edit().remove(Crossings.key(old)).apply();
                        Prefs.save(a,list);
                    }).setNegativeButton("Cancel",null).create();
            if (a.guard.show(confirm)) confirm.show();
        });
        s.show();
    }

    private static final String[] STYLES={"Streets","Monochrome","Satellite"};
    private static final String[] LINES={"Route","Speed","Time heatmap"};
    void layers() {
        Ui.Sheet s=ui.new Sheet("Map layers");
        s.option("Explore","Fog of War, historical maps and ’80s mode",R.drawable.ic_explore,false,a.field::show);
        s.line("Base map",true);
        for (String style:STYLES) s.option(style,style.equals("Satellite")?"EOX Sentinel-2 · 2016 imagery":null,0,
                style.equals(prefs.getString("style","Streets")),()->{
                    prefs.edit().putString("style",style).apply(); applyLayers();
                });
        s.option("Offline streets","Download and install a region",0,"Offline".equals(prefs.getString("style","")),a.offline::options);
        boolean offline=prefs.getBoolean("offline",false);
        s.option("Cached maps only · "+(offline?"On":"Off"),
                "Stop requesting new street and satellite tiles. The route stays visible without a base map.",
                0,offline,()->{
                    prefs.edit().putBoolean("offline",!offline).apply();
                    applyLayers();
                });
        s.line("Track overlay",true);
        for (String line:LINES) s.option(line,line.equals("Speed")?"Green under "+Journey.speed(2.5)+" · blue to "+Journey.speed(7.5)+" · orange faster":
                line.equals("Time heatmap")?"Warmer colors show more time in an area":null,0,
                line.equals(prefs.getString("line","Route")),()->{
                    prefs.edit().putString("line",line).apply(); applyLayers();
                });
        s.show();
    }
    private boolean satellite() { return "Satellite".equals(prefs.getString("style","Streets")); }
    String creditLink() { return satellite()?"https://cloudless.eox.at/":"https://www.openstreetmap.org/copyright"; }
    void applyLayers() {
        boolean sat=satellite();
        boolean local="Offline".equals(prefs.getString("style",""));
        view.overlay.mode=prefs.getString("line","Route");
        if (a.offline.apply(local)) {
            if (ui.retro) neon(); else if (ui.flightDeck) flightDeckMap(false); else if (ui.dark) darkMap(false);
            else view.map.getMapOverlay().setColorFilter(null);
            view.applyZoomLimit();
            view.map.invalidate();return;
        }
        view.map.setUseDataConnection(!local && !prefs.getBoolean("offline",false));
        ITileSource source=sat ? new XYTileSource("EOX2016",0,14,256,".jpg",new String[]{
                "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless_3857/default/g/"},
                "© EOX · Copernicus 2016 · CC BY 4.0",
                new TileSourcePolicy(2, TileSourcePolicy.FLAG_NO_BULK | TileSourcePolicy.FLAG_NO_PREVENTIVE)) {
            @Override public String getTileURLString(long index) {
                return getBaseUrl()+MapTileIndex.getZoom(index)+"/"+MapTileIndex.getY(index)+"/"+MapTileIndex.getX(index)+".jpg";
            }
        } : TileSourceFactory.MAPNIK;
        if (!view.map.getTileProvider().getTileSource().name().equals(source.name())) view.map.setTileSource(source);
        view.applyZoomLimit();
        ColorMatrix style=new ColorMatrix();
        style.setSaturation(sat ? 1 : "Monochrome".equals(prefs.getString("style","")) ? 0 : .72f);
        view.map.getMapOverlay().setColorFilter(new ColorMatrixColorFilter(style));
        if (ui.retro) neon(); else if (ui.flightDeck) flightDeckMap(sat); else if (ui.dark) darkMap(sat);
        view.attribution.setText(sat?"© EOX · Copernicus 2016 · CC BY 4.0":"© OpenStreetMap contributors");
        view.overlay.mode=prefs.getString("line","Route");
        view.map.invalidate();
    }
    private void flightDeckMap(boolean satellite) {
        // Keep satellite images natural (no color inversion); use the existing
        // dark imagery treatment. Street/offline basemap only gets the palette.
        if (satellite) { darkMap(true); return; }
        ColorMatrix style=new ColorMatrix();
        style.setSaturation(0);
        style.postConcat(new ColorMatrix(FlightDeckPalette.streets()));
        view.map.getMapOverlay().setColorFilter(new ColorMatrixColorFilter(style));
        view.map.getMapOverlay().setLoadingBackgroundColor(0xfff5f5f5);
        view.map.getMapOverlay().setLoadingLineColor(0xffc4c4c4);
    }
    private void darkMap(boolean satellite) {
        // Only filter the tile layer: overlays, controls and route colors stay legible.
        // Keep satellite colors natural, dimming rather than inverting the imagery.
        ColorMatrix style=new ColorMatrix();
        style.setSaturation(satellite ? .8f : "Monochrome".equals(prefs.getString("style","")) ? 0 : .22f);
        style.postConcat(new ColorMatrix(satellite
                ? new float[]{.57f,0,0,0,0, 0,.57f,0,0,0, 0,0,.57f,0,0, 0,0,0,1,0}
                : new float[]{-.55f,0,0,0,171, 0,-.55f,0,0,179, 0,0,-.55f,0,190, 0,0,0,1,0}));
        view.map.getMapOverlay().setColorFilter(new ColorMatrixColorFilter(style));
        // osmdroid applies the same filter to its loading-grid bitmap. Feed
        // the inverse filter light input so the placeholder itself stays dark.
        view.map.getMapOverlay().setLoadingBackgroundColor(satellite?Ui.CLOUD:0xfff5f5f5);
        view.map.getMapOverlay().setLoadingLineColor(satellite?Ui.RULE:0xffd0d6dc);
    }
    private void neon() {
        view.map.getMapOverlay().setColorFilter(new ColorMatrixColorFilter(new float[]{
                -.26f,0,0,0,86, 0,-.30f,0,0,88, 0,0,-.46f,0,158, 0,0,0,1,0}));
        view.map.getMapOverlay().setLoadingBackgroundColor(Ui.CLOUD);
        view.map.getMapOverlay().setLoadingLineColor(Ui.RULE);
    }
}
