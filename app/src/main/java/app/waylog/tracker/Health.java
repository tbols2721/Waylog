package app.waylog.tracker;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.text.format.Formatter;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;

final class Health {
    private final MainActivity a;
    private final SharedPreferences prefs;
    Health(MainActivity a) { this.a=a; prefs=Prefs.prefs(a); }
    static long cutoff(int days) {
        return LocalDate.now().minusDays(days-1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
    static void prune(WaylogApp app) {
        SharedPreferences p=Prefs.prefs(app);
        int days=p.getInt("retention",0);
        if (days>0 && !app.exporting) {
            long before=cutoff(days);
            app.store.getWritableDatabase().delete("fixes","time_ms < ?",new String[]{Long.toString(before)});
        }
    }
    private String when(long t) { return t==0?"None yet":a.screen.format(t,"MMM d, yyyy · HH:mm:ss"); }
    void show() {
        Ui.Sheet s=a.ui.new Sheet("Health & storage");
        android.widget.TextView last=s.line("Last saved fix · Checking…",true);
        s.line((a.app.inPrivateZone?"No recording inside this zone.\n":"")+
                prefs.getInt("outages",0)+" GPS timeouts · "+prefs.getInt("inaccurate",0)+" weak fixes dropped\n"+
                prefs.getInt("jumps",0)+" jumps rejected · "+prefs.getInt("drift",0)+" drift corrections",false);
        android.widget.TextView gaps=s.line("Checking selected period…",false);
        s.option("Encrypted backups",prefs.getString("status"+ArchiveJob.BACKUP,
                prefs.contains(ArchiveJob.TREE)?"Scheduled":"Off"),0,false,a.data::backup);
        s.option("Daily GitHub export",prefs.contains(ArchiveJob.TOKEN)&&!prefs.contains(ArchiveJob.DAILY_KEY)?"Paused · set passphrase":prefs.getString("status"+ArchiveJob.GITHUB,
                prefs.contains(ArchiveJob.TOKEN)?"Scheduled":"Off"),0,false,a.data::github);
        android.widget.TextView total=s.line("Calculating storage…",true);
        int keep=prefs.getInt("retention",0);
        s.option("Automatically delete old fixes",keep==0?"Off · keep all history":keep+" calendar days",0,false,this::retention);
        s.show();
        TimeRange range=a.range;
        a.app.reads.execute(()->{
            SQLiteDatabase db=a.app.store.getReadableDatabase();
            long latest=DatabaseUtils.longForQuery(db,"SELECT coalesce(max(time_ms),0) FROM fixes",null);
            long n=DatabaseUtils.queryNumEntries(db,"fixes");
            long bytes=DatabaseUtils.longForQuery(db,"PRAGMA page_count",null)*DatabaseUtils.longForQuery(db,"PRAGMA page_size",null);
            long recent=DatabaseUtils.queryNumEntries(db,"fixes","time_ms>=?",new String[]{Long.toString(cutoff(7))});
            long growth=n==0?0:(long)(bytes/(double)n*recent*30/7);
            long[] stats={0,0,0,0};
            Track.Fix[] previous={null};
            a.app.store.scan(range,null,java.util.Collections.emptyList(),f->{
                Track.Fix p=previous[0];
                if (p!=null && !Track.joins(p,f) && !f.breakBefore) {
                    if (f.session!=p.session) stats[3]++;
                    else {
                        stats[0]++;
                        if (f.time-p.time>stats[1]) { stats[1]=f.time-p.time;stats[2]=p.time; }
                    }
                }
                previous[0]=f;
            });
            a.app.main.post(()->{
                if (!s.dialog.isShowing()) return;
                last.setText("Last saved fix · "+when(latest));
                total.setText(String.format(Locale.getDefault(),"%,d fixes · %s database\nEstimated next 30 days · %s based on the last week",
                        n,Formatter.formatFileSize(a,bytes),Formatter.formatFileSize(a,growth)));
                gaps.setText(stats[3]+" recording breaks · "+stats[0]+" long gaps in this period"+
                        (stats[0]>0?"\nLongest gap · "+Journey.duration(stats[1])+" after "+when(stats[2]):""));
            });
        });
    }
    private void retention() {
        Ui.Sheet s=a.ui.new Sheet("History retention");
        for (int days:new int[]{0,30,90,180,365}) {
            s.option(days==0?"Keep everything":days+" days",null,0,days==prefs.getInt("retention",0),()->{
                if (days==0) { prefs.edit().remove("retention").apply();show();return; }
                AlertDialog d=new AlertDialog.Builder(a).setTitle("Keep "+days+" days?")
                        .setMessage("This permanently removes older GPS fixes on this phone, including unexported data. Notes, saved places and existing backups remain. Save an archive first.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Enable deletion",(dialog,i)->{
                            prefs.edit().putInt("retention",days).apply();
                            a.app.writes.execute(()->{
                                prune(a.app);
                                a.app.main.post(()->{ if(a.guard.visible()) a.changeRange(a.range); });
                            });
                        }).create();
                if (a.guard.show(d)) d.show();
            });
        }
        s.show();
    }
}
