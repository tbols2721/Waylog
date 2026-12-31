package app.waylog.tracker;

import java.util.List;

/** Distance to the nearest point on a finite great-circle arc (not its infinite extension).
 * Compare Cartesian unit vectors: antimeridian and polar paths need no special longitude handling. */
final class ReferenceRoute {
    static final int MAX=8192;
    static final double WIDTH=100, MAX_ERROR=50;
    private static final double R=6371008.8;
    private final double[][] points, normals;
    private final double[] cosArc;
    private long outsideSince=-1;
    private boolean alerted;
    double distance=Double.NaN;
    int nearest;
    ReferenceRoute(List<Track.Fix> path) {
        int n=path.size(); if(n<2||n>MAX) throw new IllegalArgumentException("Route requires 2–8192 points");
        points=new double[n][]; normals=new double[n-1][];cosArc=new double[n-1];
        for(int i=0;i<n;i++){
            var p=path.get(i);
            if(!(Math.abs(p.lat)<=90 && Math.abs(p.lon)<=180)) throw new IllegalArgumentException("Invalid position");
            points[i]=unit(p.lat,p.lon);
            if(i==0)continue;
            var a=points[i-1];var b=points[i];
            double[] v={a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]};
            double len=Math.sqrt(dot(v,v));
            if(len>1e-10){ for(int k=0;k<3;k++)v[k]/=len; normals[i-1]=v; }
            cosArc[i-1]=dot(a,b);
        }
    }
    private static double[] unit(double lat,double lon){
        double x=Math.toRadians(lat),y=Math.toRadians(lon),c=Math.cos(x);
        return new double[]{c*Math.cos(y),c*Math.sin(y),Math.sin(x)};
    }
    private static double dot(double[] a,double[] b){return a[0]*b[0]+a[1]*b[1]+a[2]*b[2];}
    double meters(double lat,double lon){
        var p=unit(lat,lon);
        double prev=dot(points[0],p),best=prev;nearest=0;
        for(int i=0;i<normals.length;i++){
            double next=dot(points[i+1],p);
            if(next>best){best=next;nearest=i+1;}
            // Both tangents towards the other endpoint must have positive projection.
            if(normals[i]!=null && next>=cosArc[i]*prev && prev>=cosArc[i]*next){
                double s=dot(p,normals[i]);
                double cos=Math.sqrt(Math.max(0,1-s*s));
                if(cos>best){best=cos; nearest=prev>=next?i:i+1;}
            }
            prev=next;
        }
        return R*Math.acos(Math.max(-1,Math.min(1,best)));
    }
    void reset(){outsideSince=-1;alerted=false;distance=Double.NaN;}
    boolean sample(Track.Fix p){
        if(!Float.isFinite(p.accuracy)||p.accuracy<0||p.accuracy>MAX_ERROR){
            outsideSince=-1;distance=Double.NaN;return false;
        }
        distance=meters(p.lat,p.lon);
        if(distance+p.accuracy<WIDTH*.6){alerted=false;outsideSince=-1;return false;}
        if(distance-p.accuracy<=WIDTH){outsideSince=-1;return false;}
        if(outsideSince<0 || p.time<outsideSince)outsideSince=p.time;
        if(!alerted && p.time-outsideSince>=5000) {alerted=true;return true;}
        return false;
    }
}
