package app.waylog.tracker;

/** Ephemeral movement evidence; never receives coordinates or writes history. */
final class SmartGate {
    static final int IDLE_SECONDS=30;
    static final long REST_MS=120_000;
    private long stillSince=-1;
    boolean moving;

    void reset() { moving=false; stillSince=-1; }

    boolean accept(double meters,double seconds,double uncertainty,double speed,long now) {
        if (!Double.isFinite(meters) || !Double.isFinite(seconds) || !Double.isFinite(uncertainty) ||
                meters<0 || uncertainty<0 || uncertainty>60 || seconds<=0 || seconds>180 || meters/seconds>100) {
            reset(); return false;
        }
        // A speed reading alone must not wake the recorder at a stationary point.
        boolean movement=meters>Math.max(20,uncertainty+5) && meters/seconds>=0.55;
        if (movement) { moving=true; stillSince=-1; }
        else if (moving && Double.isFinite(speed) && speed>=1 && meters>Math.max(2,uncertainty/3)) stillSince=-1;
        else if (moving) {
            if (stillSince<0) stillSince=now;
            if (now-stillSince>=REST_MS) reset();
        }
        return moving;
    }
}
