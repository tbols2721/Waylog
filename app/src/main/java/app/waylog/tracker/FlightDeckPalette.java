package app.waylog.tracker;

/** Original appearance palette: purely visual, no navigation or recording semantics. */
final class FlightDeckPalette {
    static final int INK=0xffecf6e8,MUTED=0xffb5c9ad,ACCENT=0xffa9f47c;
    static final int SURFACE=0xff151b16,BACKGROUND=0xff0c110e,RAISED=0xff29382a;
    static final int RULE=0xff788c73,RED=0xffff9c9b,STATUS_GREEN=0xff7be0bf;
    static final int SPEED_BLUE=0xff96c8ff,AMBER=0xffffbe76;
    private FlightDeckPalette() {}
    // Street tiles only. Desaturation followed by this inverse luminance
    // mapping keeps light labels bright on dark charcoal-alive backgrounds.
    static float[] streets() {
        return new float[]{-.68f,0,0,0,189, 0,-.68f,0,0,204, 0,0,-.68f,0,185, 0,0,0,1,0};
    }
    static double contrast(int a,int b) {
        double x=luminance(a),y=luminance(b);
        return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);
    }
    private static double luminance(int c) {
        return .2126*linear((c>>16)&255)+.7152*linear((c>>8)&255)+.0722*linear(c&255);
    }
    private static double linear(int n) {double v=n/255.0;return v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4);}
}
