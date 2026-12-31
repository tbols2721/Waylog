package app.waylog.tracker;

import android.app.DatePickerDialog;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.view.Gravity;
import android.widget.*;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

/** Offline, guarded day browser. Each query is cancelled if its own sheet closes. */
final class DayExplorer {
    final MainActivity a;
    final Ui ui;
    final ZoneId zone=ZoneId.systemDefault();
    DayExplorer(MainActivity a){this.a=a;ui=a.ui;}
    private <T> void load(Ui.Sheet sheet,TextView status,Function<CancellationSignal,T> read, Consumer<T> display) {
        CancellationSignal cancel=new CancellationSignal();
        sheet.dialog.setOnDismissListener(d->cancel.cancel());
        a.app.analytics.execute(()->{
            try {
                T result=read.apply(cancel);
                a.app.main.post(()->{if(!cancel.isCanceled() && sheet.dialog.isShowing() && a.guard.visible())display.accept(result);});
            } catch(OperationCanceledException ignored) {
                // Navigation or the history lock dismissed the view.
            } catch(android.database.sqlite.SQLiteException | IllegalStateException failure) {
                a.app.main.post(()->{if(sheet.dialog.isShowing() && a.guard.visible())status.setText("Could not read local history or privacy settings. Check saved places, then retry.");});
            }
        });
    }
    void open() { day(LocalDate.now(zone)); }
    void day(LocalDate selected) {
        Ui.Sheet s=ui.new Sheet("Day explorer");
        s.line(selected.format(DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy")),true);
        HorizontalScrollView scroll=new HorizontalScrollView(a);
        LinearLayout ribbon=ui.stack(false); scroll.addView(ribbon);
        s.content.addView(scroll,ui.row(58));
        for(int i=-3;i<=3;i++) {
            LocalDate day=selected.plusDays(i);
            TextView tab=ui.text(day.format(DateTimeFormatter.ofPattern("EEE\nd")),14,i==0?Ui.BLUE:Ui.INK,i==0);
            tab.setGravity(Gravity.CENTER);tab.setSelected(i==0);tab.setContentDescription(day.toString());
            tab.setOnClickListener(v->{s.dialog.dismiss();day(day);});
            ribbon.addView(tab,new LinearLayout.LayoutParams(ui.dp(48),ui.dp(54)));
        }
        s.option("Jump to date","Choose any year, month and day",0,false,()->pick(selected));
        s.option("Search history","Find trip journal entries and saved places across all years",0,false,()->search(selected));
        TextView summary=s.line("Reading this day…",false);
        TimeRange range=DayHistory.window(selected,zone);
        s.option("View day on map",null,0,false,()->a.changeRange(range));
        s.option("Open trip timeline","Review or edit trips in the selected day",0,false,()->{a.changeRange(range);a.explore.timeline(null);});
        s.show();
        load(s,summary,signal->{
            List<Journey.Place> all=Prefs.places(a);
            return DayHistory.day(a.app.store,range,all,all,signal);
        },r->{
            long elapsed=Math.max(0,Math.min(System.currentTimeMillis(),range.end)-range.start);
            summary.setText(r.samples+" samples · "+Journey.distance(r.meters)+"\n"+
                    Journey.duration(r.observed)+" between connected samples · "+Journey.duration(Math.max(0,elapsed-r.observed))+" unknown"+
                    "\n"+r.breaks+" breaks between samples. Private zones excluded.");
            s.line("Saved-place visits",true);
            boolean any=false;
            for(DayHistory.Visit v:r.places) if(v.episodes>0) {
                any=true;s.option(v.place.name,visit(v),0,false,()->visits(v.place,Long.MAX_VALUE,selected));
            }
            if(!any)s.line("No recorded visits to visible saved places on this day.",false);
            s.line("A visit starts with a sample inside a saved radius. Time counts only between connected in-radius samples. An isolated sample adds no time. Overnight visits are split by local date.",false);
        });
    }
    private static String visit(DayHistory.Visit v) {return v.episodes+(v.episodes==1?" visit":" visits")+" · "+Journey.duration(v.dwell)+" observed"; }
    private void pick(LocalDate initial) {
        DatePickerDialog d=new DatePickerDialog(a,(picker,y,m,day)->day(LocalDate.of(y,m+1,day)),
                initial.getYear(),initial.getMonthValue()-1,initial.getDayOfMonth());
        d.setOnCancelListener(dialog->day(initial));
        if(a.guard.show(d))d.show();
    }
    private void search(LocalDate back) {
        Ui.Sheet s=ui.new Sheet("Search history",()->day(back));
        EditText query=s.input("Place, trip name, note, category or corrected activity","",false);
        query.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        query.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        s.line("Search text you saved on this device. Hidden places and deleted trip anchors do not appear.",false);
        s.action("Find matches",()->{
            String q=query.getText().toString().trim();
            if(q.isEmpty()){query.setError("Enter a search term");return;}
            s.dialog.dismiss(); results(q,0,back);
        });s.show();
    }
    static final class Matches {
        final List<DayHistory.Hit> trips=new ArrayList<>();
        final List<Journey.Place> places=new ArrayList<>();
        int next;
    }
    private void results(String q,int start,LocalDate back) {
        Ui.Sheet s=ui.new Sheet("History matches",()->search(back));
        TextView status=s.line("Searching local history…",false);s.show();
        load(s,status,signal->{
            Matches m=new Matches();List<Journey.Place> all=Prefs.places(a);
            if(start==0)for(Journey.Place p:all)if(!p.hidden && p.name.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT)))m.places.add(p);
            List<DayHistory.Hit> hits=DayHistory.matches(Prefs.prefs(a).getAll(),q);
            int i=start;
            for(;i<hits.size() && m.trips.size()<30;i++){
                signal.throwIfCanceled();
                DayHistory.Hit h=hits.get(i);
                if(DayHistory.visible(a.app.store,h,all,signal))m.trips.add(h);
            }
            m.next=i<hits.size()?i:-1;return m;
        },m->{
            status.setText(m.trips.isEmpty()&&m.places.isEmpty()?"No matching entries on this page.":"Matches for “"+q+"”");
            for(Journey.Place place:m.places)s.option(place.name,"Saved place · browse dated visits",0,false,()->visits(place,Long.MAX_VALUE,back));
            for(DayHistory.Hit h:m.trips) {
                LocalDate date=DayHistory.date(h.stamp,zone);
                s.option(h.title,date+" · "+a.screen.time(h.stamp,false),0,false,()->day(date));
            }
            if(m.next>=0)s.option("Older trip matches",null,0,false,()->results(q,m.next,back));
        });
    }
    static final class VisitPage {
        final Map<LocalDate,DayHistory.Visit> days=new LinkedHashMap<>();
        int scanned;
        long next;
        boolean more;
    }
    private void visits(Journey.Place target,long before,LocalDate back) {
        Ui.Sheet s=ui.new Sheet("Visits · "+target.name,()->day(back));
        TextView status=s.line("Checking recorded days…",false);s.show();
        load(s,status,signal->{
            List<Journey.Place> all=Prefs.places(a);long cursor=before;VisitPage page=new VisitPage();
            // Each page checks at most 14 recorded calendar days; skip empty years via fixes_time.
            for(;page.scanned<14;page.scanned++) {
                Long at=DayHistory.previousStamp(a.app.store,cursor,signal);if(at==null)break;
                LocalDate day=DayHistory.date(at,zone);TimeRange w=DayHistory.window(day,zone);cursor=w.start;
                DayHistory.Visit v=DayHistory.day(a.app.store,w,all,Collections.singletonList(target),signal).places.get(0);
                if(v.episodes>0)page.days.put(day,v);
            }
            page.next=cursor;page.more=page.scanned==14 && DayHistory.previousStamp(a.app.store,cursor,signal)!=null;
            return page;
        },p->{
            status.setText("Checked "+p.scanned+" recorded days. "+(p.days.isEmpty()?"No visits in this batch.":"Time excludes gaps and isolated samples."));
            p.days.forEach((day,v)->s.option(day.toString(),visit(v),0,false,()->day(day)));
            if(p.more)s.option("Search older recorded days",null,0,false,()->visits(target,p.next,back));
        });
    }
}
