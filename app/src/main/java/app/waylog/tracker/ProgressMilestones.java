package app.waylog.tracker;

/** Monotonic progress within connected, accepted recording intervals. */
final class ProgressMilestones {
    private Track.Fix previous;
    private long previousElapsed, elapsed, timeBucket, distanceBucket;
    private double meters;
    void pause(){previous=null;}
    void reset(){pause();previousElapsed=elapsed=timeBucket=distanceBucket=0;meters=0;}
    String accept(Track.Fix p,long monotonicMs,int minutes,int distanceMeters) {
        if(previous!=null&&Track.joins(previous,p)&&monotonicMs>previousElapsed
                &&Track.withinInterval(monotonicMs-previousElapsed,previous.interval,p.interval)) {
            elapsed+=monotonicMs-previousElapsed; meters+=Track.meters(previous,p);
        }
        previous=p; previousElapsed=monotonicMs;
        long t=minutes>0?elapsed/(minutes*60_000L):0;
        long d=distanceMeters>0?(long)(meters/distanceMeters):0;
        boolean reached=t>timeBucket||d>distanceBucket;
        timeBucket=t;distanceBucket=d;
        if(!reached) return null;
        return Journey.distance(meters)+" recorded. "+Journey.duration(elapsed)+" recorded time.";
    }
}
