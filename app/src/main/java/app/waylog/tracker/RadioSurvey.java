package app.waylog.tracker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local-only 2D fixed-anchor survey. Distances are uncertain, not positions. */
final class RadioSurvey {
    static final int MAX_STATIONS=32, MAX_SAMPLES=20, MIN_SAMPLES=3;
    static final long MAX_SESSION_MS=60*60*1000L, MAX_SAMPLE_AGE_MS=15_000;
    enum Method { WIFI_RSSI, BLE_RSSI, WIFI_RTT }
    record Calibration(double referenceDbm,double exponent) {
        Calibration {
            if(!Double.isFinite(referenceDbm)||referenceDbm< -100||referenceDbm> -10||
                    !Double.isFinite(exponent)||exponent<1.5||exponent>6)
                throw new IllegalArgumentException("Use a measured 1 m reference (-100 to -10 dBm) and exponent 1.5–6.");
        }
        double distance(double dbm){return Math.pow(10,(referenceDbm-dbm)/(10*exponent));}
    }
    record Sample(double value,double sigma,long measuredMs){}
    record Range(double x,double y,double distance,double sigma){}
    record Estimate(double x,double y,double uncertainty,double rms,double normalizedRms){}
    static final class Station {
        final double x,y;
        final ArrayList<Sample> samples=new ArrayList<>();
        Station(double x,double y){this.x=x;this.y=y;}
        double median(){return quantile(samples.stream().mapToDouble(Sample::value).sorted().toArray());}
        double scatter(){
            double med=median();
            return quantile(samples.stream().mapToDouble(s->Math.abs(s.value-med)).sorted().toArray())*1.4826;
        }
        Range range(Method method,Calibration calibration){
            if(samples.size()<MIN_SAMPLES)return null;
            double med=median(),spread=scatter(),d,sigma;
            double[] values=samples.stream().mapToDouble(Sample::value).sorted().toArray();
            double excursion=values[values.length-1]-values[0];
            if(method==Method.WIFI_RTT){
                d=med;double[] sd=samples.stream().mapToDouble(Sample::sigma).sorted().toArray();
                if(excursion>Math.max(3,3*quantile(sd)+.3*d))return null;
                sigma=Math.max(.35,Math.max(quantile(sd),spread));
            }else{
                if(calibration==null||excursion>20)return null;
                d=calibration.distance(med);
                // Multipath and unknown path loss dominate precision, even for stable RSSI.
                sigma=Math.max(.75,Math.max(.5*d, d*Math.log(10)*Math.max(4,spread)/(10*calibration.exponent)));
            }
            return validRange(d,sigma)?new Range(x,y,d,sigma):null;
        }
    }
    final Method method;
    final long startedMs;
    final String sessionId=java.util.UUID.randomUUID().toString();
    final ArrayList<Station> stations=new ArrayList<>();
    Calibration calibration;
    private long newest=-1;
    RadioSurvey(Method method,long now){this.method=method;startedMs=now;}
    boolean expired(long now){ return now<startedMs||now-startedMs>MAX_SESSION_MS; }
    static boolean fresh(long observed,long requested,long now){
        return observed>=requested&&observed<=now&&now-observed<=MAX_SAMPLE_AGE_MS;
    }
    static boolean coordinate(double value){return Double.isFinite(value)&&Math.abs(value)<=500;}
    static boolean validRange(double d,double sigma){return Double.isFinite(d)&&d>=.1&&d<=100&&Double.isFinite(sigma)&&sigma>0&&sigma<=100;}
    boolean canMeasure(double x,double y){
        if(!coordinate(x)||!coordinate(y))return false;
        for(Station s:stations){
            double separation=Math.hypot(s.x-x,s.y-y);
            if(separation<.05)return s.samples.size()<MAX_SAMPLES;
            if(separation<.75)return false;
        }
        return stations.size()<MAX_STATIONS;
    }
    boolean record(double x,double y,double value,double sigma,long observed,long requested,long now){
        if(expired(now)||!coordinate(x)||!coordinate(y)||!fresh(observed,requested,now)||observed<=newest)return false;
        if(method==Method.WIFI_RTT?!validRange(value,sigma):!Double.isFinite(value)||value< -120||value> -1)return false;
        Station station=null;
        for(Station s:stations) {
            if(Math.hypot(s.x-x,s.y-y)<.05){station=s;break;}
            if(Math.hypot(s.x-x,s.y-y)<.75)return false;
        }
        if(station==null){if(stations.size()>=MAX_STATIONS)return false;station=new Station(x,y);stations.add(station);}
        if(station.samples.size()>=MAX_SAMPLES)return false;
        station.samples.add(new Sample(value,sigma,observed));newest=observed;return true;
    }
    List<Range> ranges(){
        ArrayList<Range> out=new ArrayList<>();
        for(Station s:stations){Range r=s.range(method,calibration);if(r!=null)out.add(r);}
        return out;
    }
    Estimate estimate(long now){
        if(expired(now))throw new IllegalArgumentException("Survey expired; clear and start a new session.");
        if(method!=Method.WIFI_RTT&&calibration==null)throw new IllegalArgumentException("RSSI only. Calibrate this fixed device before estimating distance.");
        return solve(ranges());
    }
    private static double quantile(double[] sorted){
        int n=sorted.length;if(n==0)return Double.NaN;
        return n%2==1?sorted[n/2]:(sorted[n/2-1]+sorted[n/2])/2;
    }
    // Analytic seed from range differences followed by bounded weighted
    // nonlinear least squares. Never return an estimate on singular geometry.
    static Estimate solve(List<Range> rows){
        int n=rows.size();
        if(n<3)throw new IllegalArgumentException("Need at least 3 separated stations, each with 3 fresh samples.");
        double cx=0,cy=0;
        for(Range r:rows){if(!coordinate(r.x)||!coordinate(r.y)||!validRange(r.distance,r.sigma))throw invalid();cx+=r.x;cy+=r.y;}
        cx/=n;cy/=n;double xx=0,xy=0,yy=0,span=0;
        for(Range r:rows){double x=r.x-cx,y=r.y-cy;xx+=x*x;xy+=x*y;yy+=y*y;span=Math.max(span,Math.hypot(x,y));}
        double tr=xx+yy,det=xx*yy-xy*xy;
        if(span<.75||!Double.isFinite(det)||det<.015*tr*tr)
            throw new IllegalArgumentException("Stations must surround the area and not lie on one line.");
        Range first=rows.get(0);double a=0,b=0,c=0,e=0,f=0;
        for(int i=1;i<n;i++){
            Range r=rows.get(i);double dx=2*(r.x-first.x),dy=2*(r.y-first.y);
            double rhs=first.distance*first.distance-r.distance*r.distance+(r.x-cx)*(r.x-cx)+(r.y-cy)*(r.y-cy)-
                    (first.x-cx)*(first.x-cx)-(first.y-cy)*(first.y-cy);
            double w=1/(r.sigma*r.sigma+first.sigma*first.sigma);
            a+=w*dx*dx;b+=w*dx*dy;c+=w*dy*dy;e+=w*dx*rhs;f+=w*dy*rhs;
        }
        double d=a*c-b*b;
        double x=cx+(c*e-b*f)/d,y=cy+(a*f-b*e)/d;
        if(!Double.isFinite(x)||!Double.isFinite(y))throw invalid();
        double old=cost(rows,x,y);
        for(int k=0;k<40;k++){
            double[] h=normal(rows,x,y);d=h[0]*h[2]-h[1]*h[1];
            if(d<=1e-9||!Double.isFinite(d))throw invalid();
            double dx=(h[2]*h[3]-h[1]*h[4])/d,dy=(h[0]*h[4]-h[1]*h[3])/d;
            if(Math.hypot(dx,dy)<.001)break;
            boolean improved=false;
            for(double step=1;step>=1.0/64;step/=2){
                double nx=x-dx*step,ny=y-dy*step,next=cost(rows,nx,ny);
                if(next<old){x=nx;y=ny;old=next;improved=true;break;}
            }
            if(!improved)break;
        }
        double[] h=normal(rows,x,y);d=h[0]*h[2]-h[1]*h[1];tr=h[0]+h[2];
        if(d<.015*tr*tr||d<=1e-9||Math.hypot(x-cx,y-cy)>3*span)throw invalid();
        double rms=0,norm=0;
        for(Range r:rows){double v=Math.hypot(x-r.x,y-r.y)-r.distance;rms+=v*v;norm+=v*v/(r.sigma*r.sigma);}
        rms=Math.sqrt(rms/n);norm=Math.sqrt(norm/n);
        // Conservative residual-scaled position uncertainty; not a confidence guarantee.
        double uncertainty=2*Math.sqrt(tr/d)*Math.max(1,norm);
        if(norm>2.5||uncertainty>Math.max(10,span*3)||!Double.isFinite(uncertainty))throw invalid();
        return new Estimate(x,y,uncertainty,rms,norm);
    }
    private static double cost(List<Range> rows,double x,double y){
        double sum=0;for(Range r:rows){double v=(Math.hypot(x-r.x,y-r.y)-r.distance)/r.sigma;sum+=v*v;}return sum;
    }
    private static double[] normal(List<Range> rows,double x,double y){
        double[] v=new double[5];for(Range r:rows){
            double d=Math.hypot(x-r.x,y-r.y),ux=(x-r.x)/Math.max(.001,d),uy=(y-r.y)/Math.max(.001,d),w=1/(r.sigma*r.sigma),res=d-r.distance;
            v[0]+=w*ux*ux;v[1]+=w*ux*uy;v[2]+=w*uy*uy;v[3]+=w*ux*res;v[4]+=w*uy*res;
        }return v;
    }
    private static IllegalArgumentException invalid(){return new IllegalArgumentException("Ranges inconsistent or geometry uncertain. Add separated stations and repeat calibration.");}
}
