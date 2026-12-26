package app.waylog.tracker;

/** Pure motion and quality policy. No coordinates leave the recording process. */
final class Sampling {
    enum Quality { GOOD, INACCURATE, JUMP, DRIFT }
    static Quality quality(double accuracy, double previousAccuracy, double seconds, double distance, double speed) {
        if (accuracy > 75) return Quality.INACCURATE;
        if (seconds <= 0) return Quality.GOOD;
        double error = Math.max(5, accuracy) + Math.max(5, previousAccuracy);
        if (distance > 100 * seconds + error) return Quality.JUMP;
        if (distance < Math.min(25, error * .65) && (Double.isNaN(speed) || speed < .5))
            return Quality.DRIFT;
        return Quality.GOOD;
    }

    private int proposed;
    private long since;
    int recommend(int current, double speed, long now) {
        int target = speed < .5 ? 60 : speed < 2.4 ? 15 : speed < 7.5 ? 5 : 3;
        if (target != proposed) {
            proposed = target;
            since = now;
        }
        // Speed up promptly on movement. Wait before reducing precision at a light.
        return target < current || now - since >= (target == 60 ? 60000 : 20000) ? target : current;
    }
    static boolean blocked(double lat, double lon, Iterable<Journey.Place> zones) {
        for (Journey.Place zone : zones)
            if (zone.block && Track.meters(zone.lat,zone.lon,lat,lon)<=zone.radius) return true;
        return false;
    }
}
