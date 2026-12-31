package app.waylog.tracker;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;
import android.widget.EditText;
import android.widget.ImageView;
import java.io.*;
import java.util.ArrayList;
import java.util.List;

/** A sparse edit layer keyed by recording and timestamp, independent of the original fixes. */
final class Journal {
    static final int PHOTO=64;
    private final MainActivity a;
    private final SharedPreferences prefs;
    String pending;
    Journal(MainActivity a) { this.a=a; prefs=Prefs.prefs(a); }
    static String key(Journey.Leg leg,String field) { return "journal."+leg.key()+"."+field; }
    static String mode(SharedPreferences p,Journey.Leg leg) { return p.getString(key(leg,"mode"),leg.evidence.classify(leg.stop,leg.meters).mode); }
    static String mark(Track.Fix fix) { return "split."+fix.session+"."+fix.time; }
    static boolean canJoin(Journey.Leg x,Journey.Leg y) {
        return x.end.time==y.start.time && x.end.session==y.start.session;
    }
    static void join(List<Journey.Leg> legs, SharedPreferences p) {
        // Compact from the end so a chain of joins keeps the same boundaries.
        if (p == null) return;
        if (legs.size() < 2) return;
        int write = legs.size() - 1;
        for (int i = write - 1; i >= 0; i--) {
            Journey.Leg before = legs.get(i), after = legs.get(write);
            if (canJoin(before, after) && p.contains("join." + before.key())) {
                Journey.Leg merged = new Journey.Leg(before.start, false);
                merged.end = after.end;
                merged.meters = before.meters + after.meters;
                merged.evidence.merge(before.evidence);
                merged.evidence.merge(after.evidence);
                legs.set(write, merged);
            } else legs.set(--write, before);
        }
        if (write > 0) legs.subList(0, write).clear();
        learnModes(legs,p);
    }
    // Learn only from explicit corrections to comparable earlier trips. Keep the index bounded
    // and never write inferred labels or extra location data to preferences.
    static void learnModes(List<Journey.Leg> legs,SharedPreferences prefs) {
        ArrayList<Journey.Leg> examples=new ArrayList<>();
        for(Journey.Leg leg:legs) {
            String mode=prefs.getString(key(leg,"mode"),"");
            if(!mode.isEmpty() && ActivityEstimate.valid(mode) && !mode.equals("Unknown") && !mode.equals("Other")) {
                if(examples.size()==250) examples.remove(0);
                examples.add(leg);
                continue;
            }
            if(leg.stop || !leg.mode().equals("Unknown") && !leg.estimate().confidence.equals("low")) continue;
            String vote=null; int matches=0; boolean conflict=false;
            for(Journey.Leg example:examples) {
                if(!ActivityEstimate.similar(leg,example)) continue;
                String actual=prefs.getString(key(example,"mode"),"");
                if(vote==null) vote=actual; else if(!vote.equals(actual)) conflict=true;
                matches++;
            }
            if(matches>=2&&!conflict) leg.learned=new ActivityEstimate.Result(vote,"low","Suggested from "+matches+" comparable trips you corrected; review before using.");
        }
    }
    void edit(Journey.Leg leg,Journey.Leg next,Track.Fix selected) {
        Ui.Sheet s=a.ui.new Sheet("Trip journal");
        EditText title=s.input("Trip name",prefs.getString(key(leg,"name"),""),false);
        EditText category=s.input("Category",prefs.getString(key(leg,"category"),""),false);
        EditText note=s.input("Notes",prefs.getString(key(leg,"note"),""),false);
        note.setSingleLine(false);
        String photo=key(leg,"photo");
        if (prefs.contains(photo)) {
            byte[] bytes=Base64.decode(prefs.getString(photo,""),Base64.DEFAULT);
            ImageView preview=new ImageView(a);
            preview.setImageBitmap(BitmapFactory.decodeByteArray(bytes,0,bytes.length));
            s.content.addView(preview,a.ui.row(175));
            s.option("Remove photo",null,0,false,()->prefs.edit().remove(photo).apply());
        }
        Runnable save=()->prefs.edit().putString(key(leg,"name"),title.getText().toString().trim())
                .putString(key(leg,"category"),category.getText().toString().trim())
                .putString(key(leg,"note"),note.getText().toString()).apply();
        s.action("Save changes",()->{save.run();s.dialog.dismiss();a.app.message("Journal saved");});
        s.option("Attach a photo","Save a reduced copy without original file metadata",0,false,()->{
            save.run();
            pending=photo;
            try { a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
                    .addCategory(Intent.CATEGORY_OPENABLE),PHOTO); }
            catch (android.content.ActivityNotFoundException e) {a.app.message("Enable Files to choose a photo.");}
        });
        s.line("Correct activity",true);
        s.line(leg.estimate().label()+". "+leg.estimate().reason,false);
        for (String mode:ActivityEstimate.MODES) {
            s.option(mode,null,0,mode.equals(mode(prefs,leg)),()->{
                save.run();prefs.edit().putString(key(leg,"mode"),mode).apply();
            });
        }
        if (leg.duration()>0) {
            long at=selected!=null && selected.session==leg.start.session && selected.time>leg.start.time &&
                    selected.time<leg.end.time?selected.time:leg.start.time+leg.duration()/2;
            s.option("Split trip","At the nearest fix to "+a.screen.time(at,true)+". Select a point before opening Timeline to set the split.",0,false,()->{
                save.run();
                a.app.reads.execute(()->{
                    Track t=a.app.store.load(TimeRange.custom(leg.start.time,leg.end.time+1),null);
                    if (t.fixes.size()<3) { a.app.main.post(()->a.app.message("A split needs three fixes."));return; }
                    Track.Fix split=t.fixes.get(Math.max(1,Math.min(t.fixes.size()-2,Replay.nearest(t.fixes,at))));
                    prefs.edit().putString(mark(split),"1").remove("join."+leg.key()).apply();
                    a.app.main.post(()->a.app.message("Trip split. Reopen Timeline to review."));
                });
            });
        }
        if (next!=null && canJoin(leg,next)) {
            s.option("Merge with next segment","Keep original GPS points",0,false,()->{
                save.run();
                prefs.edit().putString("join."+leg.key(),"1").apply();
                a.changeRange(TimeRange.custom(leg.start.time,next.end.time+1));
                a.app.message("Segments merged");
            });
        }
        s.option("Reset segment edits","Restore automatic boundaries and activity for this trip",0,false,()->{
            SharedPreferences.Editor e=prefs.edit().remove(key(leg,"mode"));
            for(String k:prefs.getAll().keySet()) {
                String prefix=k.startsWith("split.")?"split."+leg.start.session+".":"join.trip."+leg.start.session+".";
                if (k.startsWith(prefix)) {
                    long stamp=Long.parseLong(k.substring(prefix.length()));
                    if (stamp>=leg.start.time && stamp<=leg.end.time) e.remove(k);
                }
            }
            e.apply();
        });
        s.show();
    }
    void photo(Uri uri) {
        String key=pending;
        pending=null;
        if (key==null) return;
        a.app.exports.execute(()->{
            try {
                BitmapFactory.Options options=new BitmapFactory.Options();
                options.inJustDecodeBounds=true;
                try(InputStream in=a.getContentResolver().openInputStream(uri)) {BitmapFactory.decodeStream(in,null,options);}
                options.inJustDecodeBounds=false;
                options.inSampleSize=1;
                while (Math.max(options.outWidth,options.outHeight)/options.inSampleSize>640) options.inSampleSize*=2;
                Bitmap image;
                try(InputStream in=a.getContentResolver().openInputStream(uri)) { image=BitmapFactory.decodeStream(in,null,options); }
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                if (image==null || !image.compress(Bitmap.CompressFormat.JPEG,80,out)) throw new IOException();
                image.recycle();
                prefs.edit().putString(key,Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP)).apply();
                a.app.main.post(()->a.app.message("Photo saved"));
            } catch (Exception e) { a.app.main.post(()->a.app.message("Could not read this image.")); }
        });
    }
    void discover(Journey journey,List<Journey.Place> known) {
        a.app.analytics.execute(() -> {
            ArrayList<Journey.Leg> anchors = new ArrayList<>();
            ArrayList<Integer> counts = new ArrayList<>();
            java.util.Map<Integer,List<Integer>> bands = new java.util.HashMap<>();
            for (Journey.Leg leg : journey.legs) {
                if (!leg.stop) continue;
                boolean named = false;
                for (Journey.Place p : known) if (p.contains(leg.start)) { named = true; break; }
                if (named) continue;
                // A band spans about 139 m. Check adjacent bands as well,
                // retaining the earliest matching anchor, even near the date line.
                int band = (int) Math.floor(leg.start.lat * 800);
                int index = anchors.size();
                for (int key = band - 1; key <= band + 1; key++) {
                    List<Integer> nearby = bands.get(key);
                    if (nearby == null) continue;
                    for (int candidate : nearby) {
                        if (candidate >= index) break;
                        if (Track.meters(anchors.get(candidate).start, leg.start) <= 120) {
                            index = candidate;
                            break;
                        }
                    }
                }
                if (index == anchors.size()) {
                    bands.computeIfAbsent(band, k -> new ArrayList<>()).add(index);
                    anchors.add(leg);
                    counts.add(1);
                } else counts.set(index, counts.get(index) + 1);
            }
            a.app.main.post(() -> {
                if (a.guard.visible()) suggestions(known, anchors, counts);
            });
        });
    }

    private void suggestions(List<Journey.Place> known, List<Journey.Leg> anchors, List<Integer> counts) {
        Ui.Sheet s=a.ui.new Sheet("Suggested places");
        s.line("Repeated stops within 120 m. Tap a suggestion to edit and save it. Nothing is named automatically.",false);
        int shown=0;
        for (int i=0;i<anchors.size() && shown<50;i++) {
            if (counts.get(i)<2) continue;
            Track.Fix f=anchors.get(i).start;
            int hour=java.time.Instant.ofEpochMilli(f.time).atZone(java.time.ZoneId.systemDefault()).getHour();
            String label=(hour<6 || hour>=20?"Evening stop ":"Frequent stop ")+(++shown);
            s.option(label,counts.get(i)+" visits · "+Journey.near(f,known),0,false,
                    ()->a.explore.editPlace(null,f.lat,f.lon,label));
        }
        if (shown==0) s.line("No new places with at least two stops yet.",true);
        s.show();
    }
}
