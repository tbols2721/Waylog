package app.waylog.tracker;

import android.os.SystemClock;
import android.view.View;
import android.widget.SeekBar;
import java.util.List;

final class Replay {
    private final MainActivity a;
    private final TrackerView view;
    private final int[] rates={1,5,10,30,60,300};
    private int rate=2;
    private long last, position;
    private boolean playing;
    Replay(MainActivity activity) {
        a=activity; view=a.screen;
        view.done.setOnClickListener(v->a.select(-1));
        view.play.setOnClickListener(v->{if (playing) pause(); else play();});
        view.rate.setOnClickListener(v->{
            rate=(rate+1)%rates.length;
            view.rate.setText(rates[rate]+"×");
        });
        view.scrub.setMax(10000);
        view.scrub.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar,int progress,boolean user) {
                if (!user || a.track.count==0) return;
                long start=a.track.fixes.get(0).time;
                a.select(nearest(a.track.fixes,start+(a.track.last().time-start)*progress/10000));
            }
            public void onStartTrackingTouch(SeekBar bar) { pause(); }
            public void onStopTrackingTouch(SeekBar bar) { sync(); }
        });
    }
    void begin() {
        if (a.track.count<2) { a.app.message("Select a period with two or more GPS points."); return; }
        view.playback.setVisibility(View.VISIBLE);
        play();
    }
    void sync() {
        if (view.playback.getVisibility()!=View.VISIBLE) return;
        if (a.selected<0 || a.track.count<2) { end(); return; }
        long start=a.track.fixes.get(0).time;
        long stamp=a.track.fixes.get(a.selected).time;
        view.scrub.setProgress((int)((stamp-start)*10000/Math.max(1,a.track.last().time-start)));
    }
    void pause() {
        playing=false;
        a.app.main.removeCallbacks(tick);
        view.play.setText("Play");
    }
    void end() { pause(); view.playback.setVisibility(View.GONE); }
    private void play() {
        pause();
        if (a.selected<0 || a.selected>=a.track.fixes.size()-1) a.select(0);
        playing=true;
        position=a.track.fixes.get(a.selected).time;
        last=SystemClock.elapsedRealtime();
        view.play.setText("Pause");
        a.app.main.postDelayed(tick,100);
    }
    static int nearest(List<Track.Fix> points,long t) {
        int lo=0,hi=points.size()-1;
        while (lo<hi) {
            int mid=(lo+hi)/2;
            if (points.get(mid).time<t) lo=mid+1;
            else hi=mid;
        }
        if (lo>0 && t-points.get(lo-1).time<points.get(lo).time-t) lo--;
        return lo;
    }
    private final Runnable tick=new Runnable() {
        public void run() {
            if (!playing || a.selected<0 || a.selected>=a.track.fixes.size()-1) { pause(); return; }
            long now=SystemClock.elapsedRealtime();
            position+=(now-last)*rates[rate];
            last=now;
            Track.Fix next=a.track.fixes.get(a.selected+1);
            if (!next.connected) position=Math.max(position,next.time);
            int at=nearest(a.track.fixes,position);
            if (at!=a.selected) a.select(at);
            if (at>=a.track.fixes.size()-1) pause();
            else a.app.main.postDelayed(this,100);
        }
    };
}
