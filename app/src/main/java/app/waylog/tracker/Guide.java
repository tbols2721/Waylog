package app.waylog.tracker;

import java.util.*;
import static app.waylog.tracker.Track.Fix;

/** A snapshot of one continuous segment. Never guides over a hidden gap. */
final class Guide {
    enum Mode { GHOST, BACK, PARK, REFERENCE }
    final List<Fix> path;
    final Mode mode;
    final ReferenceRoute reference;
    boolean notifyDeviation, deviationPending;
    Fix live, target, ghost;
    int at;
    long started = -1;
    String message = "Waiting for your next GPS fix";

    Guide(Mode mode, List<Fix> points, int index) {
        this.mode=mode;
        int first=index, end=index;
        if (mode != Mode.PARK) {
            while (first>0 && points.get(first).connected) first--;
            while (end+1 < points.size() && points.get(end+1).connected) end++;
        }
        path = new ArrayList<>(points.subList(first,end+1));
        if (mode==Mode.BACK) Collections.reverse(path);
        reference = mode==Mode.REFERENCE?new ReferenceRoute(path):null;
        target = path.get(0);
    }
    static String direction(Fix a,Fix b) {
        double lat=Math.toRadians(a.lat), other=Math.toRadians(b.lat), dx=Math.toRadians(b.lon-a.lon);
        double bearing=Math.atan2(Math.sin(dx)*Math.cos(other),Math.cos(lat)*Math.sin(other)-
                Math.sin(lat)*Math.cos(other)*Math.cos(dx));
        int degrees=(int)Math.round(Math.toDegrees(bearing)+360)%360;
        return new String[]{"N","NE","E","SE","S","SW","W","NW"}[((degrees+22)/45)%8]+" "+degrees+"°";
    }
    void reset() {
        if(reference!=null)reference.reset();
        deviationPending=false;
        live=ghost=null;
        at=0; started=-1;
        target=path.get(0);
        message="Waiting for your next GPS fix";
    }
    void update(Fix p) {
        if (live!=null && !Track.joins(live,p)) reset();
        live=p;
        if(reference!=null){
            deviationPending=reference.sample(p) && notifyDeviation;
            target=path.get(reference.nearest);
            describeReference(p);
        } else if (mode==Mode.GHOST) race(p); else returnPath(p);
    }
    private void describeReference(Fix p) {
            if(!Double.isFinite(reference.distance)) message="GPS accuracy too low to compare";
            else if(reference.distance+p.accuracy<=ReferenceRoute.WIDTH)message="Within reference corridor";
            else if(reference.distance-p.accuracy>ReferenceRoute.WIDTH)message=Journey.distance(reference.distance)+" from reference";
            else message="Near corridor edge · GPS uncertainty";
    }
    void refreshUnits() {
        if(reference!=null && live!=null){describeReference(live);return;}
        if (live!=null) {
            int savedAt=at; long savedStarted=started; Fix savedTarget=target,savedGhost=ghost;
            if (mode==Mode.GHOST) race(live); else returnPath(live);
            at=savedAt;started=savedStarted;target=savedTarget;ghost=savedGhost;
        }
    }
    private void race(Fix p) {
        Fix start=path.get(0);
        double dist=Track.meters(start,p);
        if (started<0 && dist>45) {
            message="Start · "+Journey.distance(dist)+" "+direction(p,start);
            return;
        }
        if (started<0) started=p.time;
        long elapsed=p.time-started;
        ghost=path.get(Replay.nearest(path,start.time+elapsed));
        double nearest=Double.POSITIVE_INFINITY;
        int best=at;
        for (int i=Math.max(0,at-3);i<Math.min(path.size(),at+120);i++) {
            double d=Track.meters(path.get(i),p);
            if (d<nearest) { nearest=d; best=i; }
        }
        if (nearest>80) { message=Journey.distance(nearest)+" from reference"; return; }
        at=best;
        target=path.get(at);
        long delta=target.time-start.time-elapsed;
        message=(at==path.size()-1?"Finish · ":"Ghost · ")+(Math.abs(delta)<1000?"Together":
                Journey.duration(Math.abs(delta))+(delta>0?" ahead":" behind"));
    }
    private void returnPath(Fix p) {
        if (mode==Mode.BACK) {
            double best=40;
            for (int i=at,limit=Math.min(path.size(),at+15);i<limit;i++) {
                double d=Track.meters(p,path.get(i));
                if (d<best) { best=d;at=i; }
            }
            int limit=Math.min(path.size()-1,at+60);
            while (at<limit && Track.meters(p,path.get(at))<18) at++;
        }
        target=path.get(at);
        double d=Track.meters(p,target);
        message=(mode==Mode.PARK?"Parking":"Back "+(at+1)+"/"+path.size())+" · "+
                (d<=18 && at==path.size()-1?"Near destination":Journey.distance(d)+" "+direction(p,target));
    }
}
