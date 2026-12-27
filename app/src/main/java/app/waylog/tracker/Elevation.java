package app.waylog.tracker;

import java.util.List;
import static app.waylog.tracker.Track.Fix;

/** Analyze only a continuous reference. Gaps in reported altitude stay gaps. */
final class Elevation {
    final double[] x,y,h,meters;
    final long[] elapsed;
    final int size;
    final double west,north,span;
    double low=Double.POSITIVE_INFINITY, high=Double.NEGATIVE_INFINITY,gain,loss,up,down;
    int valid;
    Elevation(List<Fix> path) {
        int n=path.size();
        size=Math.min(2500,n);
        x=new double[size];y=new double[size];h=new double[size];meters=new double[size];elapsed=new long[size];
        double minX=1,minY=1,maxX=-1,maxY=-1,total=0;
        double anchor=Double.NaN,anchorDistance=0;
        Fix prev=null;
        int at=0;
        for (int i=0;i<n;i++) {
            Fix p=path.get(i);
            if (prev!=null) total+=Track.meters(prev,p);
            double alt=p.altitude;
            if (Double.isFinite(alt)) {
                valid++;low=Math.min(low,alt);high=Math.max(high,alt);
                if (Double.isFinite(anchor)) {
                    double delta=alt-anchor;
                    if (Math.abs(delta)>=3) {
                        if (delta>0) gain+=delta; else loss-=delta;
                        if (total-anchorDistance>=20) {
                            double grade=100*delta/(total-anchorDistance);
                            up=Math.max(up,grade);down=Math.min(down,grade);
                        }
                        anchor=alt;anchorDistance=total;
                    }
                } else {anchor=alt;anchorDistance=total;}
            } else anchor=Double.NaN;
            if (at<size && i==(int)((long)at*(n-1)/Math.max(1,size-1))) {
                x[at]=p.x-Math.rint(p.x-path.get(0).x);y[at]=p.y;
                h[at]=alt;meters[at]=total;elapsed[at]=p.time-path.get(0).time;
                minX=Math.min(minX,x[at]);maxX=Math.max(maxX,x[at]);
                minY=Math.min(minY,y[at]);maxY=Math.max(maxY,y[at]);at++;
            }
            prev=p;
        }
        span=Math.min(1,Math.max(.000018,Math.max(maxX-minX,maxY-minY)*1.24));
        west=(minX+maxX-span)/2;
        north=Math.max(0,Math.min(1-span,(minY+maxY-span)/2));
        for (int i=0;i<size;i++) { x[i]=(x[i]-west)/span;y[i]=(y[i]-north)/span; }
    }
    static double decode(int rgb) {
        return ((rgb>>16)&255)*256+((rgb>>8)&255)+(rgb&255)/256.0-32768;
    }
    int index(double progress) {
        long target=(long)(progress*elapsed[size-1]);
        int lo=0,hi=size-1;
        while (lo<hi) {
            int m=(lo+hi)/2;
            if (elapsed[m]<target) lo=m+1;else hi=m;
        }
        return lo;
    }
}
