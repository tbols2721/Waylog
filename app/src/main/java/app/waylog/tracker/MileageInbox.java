package app.waylog.tracker;

import android.content.SharedPreferences;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ArrayAdapter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Review-only classification. Original fixes and existing mileage CSV schema are untouched. */
final class MileageInbox {
    static final String WORK="mileage.work.enabled", START="mileage.work.start", END="mileage.work.end", VEHICLES="mileage.vehicles";
    static final String[] PURPOSES={"Unclassified","Business","Personal"};
    private final MainActivity a;
    private final SharedPreferences prefs;
    MileageInbox(MainActivity a) {this.a=a; prefs=Prefs.prefs(a);}

    static boolean duringWork(long time, ZoneId zone, int start,int end) {
        if(start<0||end>24||start>=end) return false;
        ZonedDateTime t=Instant.ofEpochMilli(time).atZone(zone);
        return t.getDayOfWeek().getValue()<=5&&t.getHour()>=start&&t.getHour()<end;
    }
    static boolean sameRoute(Journey.Leg x,Journey.Leg y) {
        if(x.stop||y.stop||x.meters<300||y.meters<300) return false;
        double ratio=x.meters/y.meters;
        return ratio>=.7&&ratio<=1.4&&Track.meters(x.start,y.start)<=250&&Track.meters(x.end,y.end)<=250;
    }
    static String suggested(Journey.Leg leg,List<Journey.Leg> examples,List<Journey.Leg> personal,boolean work,int begin,int end,ZoneId zone) {
        int business=0;
        for(Journey.Leg example:personal) if (example.start.time<leg.start.time && sameRoute(leg,example))
            return "Mixed prior purposes on a comparable route. Review manually.";
        for(Journey.Leg example:examples) if(example.start.time<leg.start.time&&sameRoute(leg,example)) business++;
        if(business>=2) return "Business suggested: matches "+business+" previously confirmed business routes.";
        if(work&&duringWork(leg.start.time,zone,begin,end)) return "Review as possible business trip: starts during your configured work hours.";
        return "Review purpose manually. No automatic classification.";
    }
    static List<String> vehicles(String raw) {
        LinkedHashSet<String> result=new LinkedHashSet<>();
        for(String line:raw.split("\\n")) {
            String name=line.trim();
            if(!name.isEmpty()) {
                if(name.length()>80||name.indexOf('\r')>=0||result.size()>=30&&!result.contains(name))
                    throw new IllegalArgumentException();
                result.add(name);
            }
        }
        return new ArrayList<>(result);
    }
    static String vehicleKey(Journey.Leg leg) {return Journal.key(leg,"vehicle");}
    static String detailKey(Journey.Leg leg) {return Journal.key(leg,"mileage-purpose");}

    static void saveReview(SharedPreferences prefs,Journey.Leg leg,String tag,String detail,String vehicle) {
        if(!java.util.Arrays.asList(PURPOSES).contains(tag)||detail.length()>240||vehicle.length()>80)
            throw new IllegalArgumentException("Review values outside supported limits");
        prefs.edit().putString(leg.key(),tag).putString(detailKey(leg),detail)
                .putString(vehicleKey(leg),vehicle).apply();
    }

    void open() {
        List<Journey.Place> zones=Prefs.places(a);
        a.app.analytics.execute(()->{
            Journey route=new Journey(null,prefs);
            // Keep canonical trip keys; omit trips with private endpoints from the review list.
            a.app.store.scan(TimeRange.preset(TimeRange.Kind.ALL),null,java.util.Collections.emptyList(),route::accept);
            route.finish(); Journal.join(route.legs,prefs);
            ArrayList<Journey.Leg> examples=new ArrayList<>(), personal=new ArrayList<>(), inbox=new ArrayList<>();
            for(Journey.Leg leg:route.legs) {
                if(TrackStore.privatePoint(leg.start,zones)||TrackStore.privatePoint(leg.end,zones)) continue;
                if(leg.stop||leg.meters<100||leg.end.time>=System.currentTimeMillis()-Journey.DWELL) continue;
                if("Business".equals(prefs.getString(leg.key(),"Unclassified"))) {
                    if(examples.size()==250) examples.remove(0);
                    examples.add(leg);
                }
                else if("Personal".equals(prefs.getString(leg.key(),"Unclassified"))) {
                    if(personal.size()==250) personal.remove(0);
                    personal.add(leg);
                }
                else if("Unclassified".equals(prefs.getString(leg.key(),"Unclassified"))) {
                    if(inbox.size()==100) inbox.remove(0);
                    inbox.add(leg);
                }
            }
            java.util.Collections.reverse(inbox);
            a.app.main.post(()->{if(a.guard.visible()) show(inbox,examples,personal);});
        });
    }
    private void show(List<Journey.Leg> inbox,List<Journey.Leg> examples,List<Journey.Leg> personal) {
        Ui.Sheet s=a.ui.new Sheet("Mileage inbox");
        s.line("Review up to 100 recent unclassified completed trips. Suggestions do not change tags or determine eligibility for any tax claim.",false);
        s.option("Work hours and vehicles","Configure optional weekday time window and vehicle names",0,false,this::settings);
        if(inbox.isEmpty()) s.line("No unclassified completed trips in the local history.",true);
        for(Journey.Leg leg:inbox) {
            String hint=suggested(leg,examples,personal,prefs.getBoolean(WORK,false),prefs.getInt(START,8),prefs.getInt(END,17),ZoneId.systemDefault());
            String label=a.screen.format(leg.start.time,"MMM d, yyyy")+" · "+a.screen.time(leg.start.time,false)+" · "+Journey.distance(leg.meters);
            s.option(label,hint,0,false,()->review(leg,hint));
        }
        s.show();
    }
    void review(Journey.Leg leg,String hint) {
        Ui.Sheet s=a.ui.new Sheet("Review mileage",this::open);
        s.line(a.screen.format(leg.start.time,"MMM d, yyyy")+" · "+a.screen.time(leg.start.time,false)+
                " – "+a.screen.time(leg.end.time,false)+" · "+Journey.distance(leg.meters),true);
        List<Journey.Place> places=Prefs.places(a);
        if(!TrackStore.privatePoint(leg.start,places)&&!TrackStore.privatePoint(leg.end,places))
            s.line(Journey.near(leg.start,places)+" → "+Journey.near(leg.end,places),false);
        s.line(hint,false);
        s.option("View trip on map","Review the recorded route before assigning a purpose",0,false,
                ()->a.changeRange(TimeRange.custom(leg.start.time,leg.end.time+1)));
        s.line("Purpose",true);
        android.widget.Spinner purpose=new android.widget.Spinner(a);
        purpose.setContentDescription("Mileage classification");
        ArrayAdapter<String> tags=new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,PURPOSES);
        purpose.setAdapter(tags);
        int index=java.util.Arrays.asList(PURPOSES).indexOf(prefs.getString(leg.key(),"Unclassified"));
        purpose.setSelection(Math.max(0,index));
        s.content.addView(purpose,a.ui.row(54));
        EditText detail=s.input("Trip purpose (optional)",prefs.getString(detailKey(leg),""),false);
        ArrayList<String> names=new ArrayList<>();
        names.add("No vehicle selected");
        names.addAll(vehicles(prefs.getString(VEHICLES,"")));
        String previous=prefs.getString(vehicleKey(leg),"");
        if(!previous.isEmpty()&&!names.contains(previous)) names.add(previous);
        android.widget.Spinner vehicle=new android.widget.Spinner(a);
        vehicle.setContentDescription("Vehicle");
        vehicle.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,names));
        vehicle.setSelection(Math.max(0,names.indexOf(previous)));
        s.content.addView(vehicle,a.ui.row(54));
        s.line("Saved in the local journal. The existing mileage CSV keeps its original columns. If you enable private history backup, reviewed vehicle and purpose details are included as journal metadata.",false);
        s.action("Save reviewed trip",()->{
            String tag=PURPOSES[purpose.getSelectedItemPosition()];
            String text=detail.getText().toString().trim();
            if(text.length()>240){a.app.message("Use a purpose of 240 characters or fewer.");return;}
            try {
                saveReview(prefs,leg,tag,text,vehicle.getSelectedItemPosition()==0?"":names.get(vehicle.getSelectedItemPosition()));
            } catch(IllegalArgumentException invalid) {
                a.app.message("Choose a valid vehicle name and purpose.");return;
            }
            s.dialog.dismiss(); a.app.message("Trip review saved"); open();
        });
        s.show();
    }
    private void settings() {
        Ui.Sheet s=a.ui.new Sheet("Mileage settings",this::open);
        CheckBox work=new CheckBox(a);work.setText("Suggest trips in weekday work hours");work.setChecked(prefs.getBoolean(WORK,false));
        s.content.addView(work,a.ui.row(54));
        EditText start=s.input("Start hour (0–23)",Integer.toString(prefs.getInt(START,8)),false);
        EditText end=s.input("End hour (1–24)",Integer.toString(prefs.getInt(END,17)),false);
        EditText list=s.input("Vehicle names, one per line",prefs.getString(VEHICLES,""),false);
        list.setSingleLine(false);list.setMinLines(3);s.content.getChildAt(s.content.getChildCount()-1).setLayoutParams(a.ui.row(120));
        s.line("Hours use the phone’s current local time zone. Overnight shifts are not supported. The vehicle list is local configuration.",false);
        s.action("Save settings",()->{
            try {
                int from=Integer.parseInt(start.getText().toString().trim()),to=Integer.parseInt(end.getText().toString().trim());
                if(from<0||to>24||from>=to) throw new IllegalArgumentException();
                List<String> values=vehicles(list.getText().toString());
                if(values.contains("No vehicle selected")) throw new IllegalArgumentException();
                prefs.edit().putBoolean(WORK,work.isChecked()).putInt(START,from).putInt(END,to)
                    .putString(VEHICLES,String.join("\n",values)).apply();
                s.dialog.dismiss();open();
            }catch(IllegalArgumentException e){a.app.message("Use valid daytime hours and at most 30 distinct vehicle names (80 characters each).");}
        });
        s.show();
    }
}
