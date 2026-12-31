package app.waylog.tracker;

/** Bounded, duration-weighted evidence from the unthinned route. No map or sensor permissions. */
final class ActivityEstimate {
    static final String[] MODES = {"Stationary","Walking","Running","Cycling","Driving","Train","Transit","Flight","Other","Unknown"};
    static final class Result {
        final String mode, confidence, reason;
        Result(String mode,String confidence,String reason) {
            this.mode=mode; this.confidence=confidence; this.reason=reason;
        }
        String label() { return mode+" · "+confidence+" confidence"; }
    }
    static final class Evidence {
        long total, usable, low, walk, run, cycle, motor, air, stepWalk, stepRun, highAir;
        void add(Track.Fix a,Track.Fix b) {
            long dt=b.time-a.time;
            if (dt<=0 || !Track.joins(a,b)) return;
            total+=dt;
            if (!Float.isFinite(a.accuracy)||!Float.isFinite(b.accuracy)||a.accuracy>40||b.accuracy>40) return;
            double distance=Track.meters(a,b);
            double speed=distance*1000/dt;
            if (Float.isFinite(b.speed)&&b.speed>=0&&b.speed<=400) {
                // A provider speed is useful when displacement is smaller than its uncertainty.
                if (distance<=a.accuracy+b.accuracy || Math.abs(speed-b.speed)<=Math.max(3,speed*.6))
                    speed=b.speed;
            }
            if (!Double.isFinite(speed)||speed>350) return;
            usable+=dt;
            if (speed<.5) low+=dt;
            else if (speed<2.3) walk+=dt;
            else if(speed<4.8) run+=dt;
            else if(speed<9) cycle+=dt;
            else if(speed<65) motor+=dt;
            else air+=dt;
            if (speed>=65 && Double.isFinite(b.altitude) && b.altitude>=2500) highAir+=dt;
            // The step counter is a lower bound and may be unavailable.
            if (b.steps>=0) {
                double cadence=b.steps*60000.0/dt;
                if (cadence>=65&&cadence<=150&&speed>=.5&&speed<3) stepWalk+=dt;
                if(cadence>=145&&cadence<=230&&speed>=2.3&&speed<6) stepRun+=dt;
            }
        }
        void merge(Evidence other) {
            total+=other.total; usable+=other.usable; low+=other.low; walk+=other.walk; run+=other.run;
            cycle+=other.cycle; motor+=other.motor; air+=other.air; stepWalk+=other.stepWalk;
            stepRun+=other.stepRun; highAir+=other.highAir;
        }
        Result classify(boolean stop,double meters) {
            if (stop) return new Result("Stationary","moderate","Dwell detected; review if incorrect.");
            if(total<30_000||usable<total*.6) return unknown("Too few reliable continuous fixes.");
            if(low>=usable*.8 && meters<100) return new Result("Stationary","moderate","Mostly low-speed fixes.");
            if(air>=120_000&&air>=usable*.7&&highAir>=air*.7&&meters>=10_000)
                return new Result("Flight","moderate","Sustained high speed and altitude; GPS alone cannot confirm flight.");
            if(stepRun>=usable*.5) return new Result("Running","moderate","Sustained running speed and recorded step cadence.");
            if(stepWalk>=usable*.5||walk>=usable*.8) return new Result("Walking","moderate","Mostly walking-speed fixes.");
            if(cycle>=usable*.75&&stepRun<usable*.1) return new Result("Cycling","low","Sustained moderate speed; other travel modes are possible.");
            if(motor>=usable*.75) return new Result("Unknown","low","Motorized travel likely. GPS cannot reliably distinguish driving and transit.");
            if(run>=usable*.75) return unknown("Running and cycling speeds overlap; no supporting cadence.");
            return unknown("Mixed or ambiguous movement.");
        }
    }
    static Result unknown(String reason) { return new Result("Unknown","low",reason); }
    static boolean valid(String mode) {
        for(String item:MODES) if(item.equals(mode)) return true;
        return false;
    }
    static boolean similar(Journey.Leg a,Journey.Leg b) {
        if(a.stop||b.stop||a.duration()<30_000||b.duration()<30_000||a.meters<100||b.meters<100) return false;
        double ratio=a.meters/b.meters;
        double speedRatio=(a.meters/a.duration())/(b.meters/b.duration());
        return ratio>=.65&&ratio<=1.55&&speedRatio>=.6&&speedRatio<=1.7
                &&Track.meters(a.start,b.start)<=250&&Track.meters(a.end,b.end)<=250;
    }
}
