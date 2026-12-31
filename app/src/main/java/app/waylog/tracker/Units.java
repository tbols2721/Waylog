package app.waylog.tracker;

import java.util.Locale;

/** Presentation only. All fixes, thresholds, saved places and exports keep SI values. */
enum Units {
    METRIC("Metric (km, km/h, m)",1000,1,"km","km/h","m",3.6),
    STANDARD("Standard (mi, mph, ft)",1609.344,0.3048,"mi","mph","ft",1/0.44704);

    final String title, largeLabel, speedLabel, smallLabel;
    final double largeMeters, smallMeters, speedFactor;
    private static volatile Units active=METRIC;
    Units(String title,double largeMeters,double smallMeters,String largeLabel,String speedLabel,String smallLabel,double speedFactor) {
        this.title=title;this.largeMeters=largeMeters;this.smallMeters=smallMeters;this.largeLabel=largeLabel;
        this.speedLabel=speedLabel;this.smallLabel=smallLabel;this.speedFactor=speedFactor;
    }
    static Units parse(String name) {
        try {return valueOf(name);} catch (IllegalArgumentException | NullPointerException e) {return METRIC;}
    }
    static Units current() {return active;}
    static void select(Units value) {active=value;}
    String distance(double meters) {
        return !Double.isFinite(meters)?"—":meters<largeMeters?height(meters):
                String.format(Locale.getDefault(),"%.2f %s",meters/largeMeters,largeLabel);
    }
    String height(double meters) {
        return Double.isFinite(meters)?Math.round(meters/smallMeters)+" "+smallLabel:"—";
    }
    String speed(double mps) {
        return Double.isFinite(mps)?String.format(Locale.getDefault(),"%.1f %s",mps*speedFactor,speedLabel):"—";
    }
    String radiusInput(int meters) {return Long.toString(Math.round(meters/smallMeters));}
    int radiusMeters(String raw) {
        double shown=Double.parseDouble(raw.trim()), meters=shown*smallMeters;
        if (!Double.isFinite(meters)||meters<9.5||meters>=100000.5) throw new IllegalArgumentException("Invalid radius");
        int result=(int)Math.round(meters);
        if(result<10||result>100000)throw new IllegalArgumentException("Invalid radius");
        return result;
    }
    String radiusRange() {return radiusInput(10)+" to "+radiusInput(100000)+" "+smallLabel;}
}
