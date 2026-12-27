package app.waylog.tracker;

/** Accept step events only between consecutive, saved, walking-compatible GPS observations. */
final class Walking {
    private long after=Long.MAX_VALUE,lastEvent,baseline=-1;
    private int pending;
    private Track.Fix previous;
    void reset() {
        previous=null;pending=0;baseline=-1;lastEvent=0;after=Long.MAX_VALUE;
    }
    void sensor(long nanos,long value,boolean cumulative) {
        if (nanos<=after || nanos<=lastEvent || value<0) return;
        lastEvent=nanos;
        if (cumulative) {
            if (baseline>=0 && value>=baseline) pending+=(int)Math.min(10000,value-baseline);
            baseline=value;
        } else pending++;
    }
    int close(Track.Fix fix,long nanos) {
        if (previous==null || !Track.joins(previous,fix)) {
            reset();previous=fix;after=nanos;
            return -1;
        }
        long ms=fix.time-previous.time;
        double uncertainty=(Float.isFinite(fix.accuracy)?fix.accuracy:10)+
                (Float.isFinite(previous.accuracy)?previous.accuracy:10);
        double displacement=Track.meters(previous,fix);
        boolean walking=ms>0 && !(fix.speed>3.5f) && displacement<=ms*.0035+uncertainty;
        int result=walking && pending<=Math.ceil((ms+10000)*.005)?pending:0;
        if (!walking) {after=nanos;baseline=-1;}
        previous=fix;pending=0;
        return result;
    }
}
