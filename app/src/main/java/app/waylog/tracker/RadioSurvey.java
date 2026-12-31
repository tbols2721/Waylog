package app.waylog.tracker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local-only fixed-anchor survey. Manual station positions and uncertain radio observations. */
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
    // RTT sigma is Android's raw reported within-burst distance deviation in metres.
    // Its solver weight is derived separately by Station.range().
    record Sample(double value,double sigma,long measuredMs){}
    record Range(double x,double y,double distance,double sigma){}
    record Estimate(double x,double y,double uncertainty,double rms,double normalizedRms){}
    record Range3(double x,double y,double z,double distance,double sigma){}
    record Estimate3(double x,double y,double z,double uncertainty,double rms,double normalizedRms){}
    record Point2(double u,double v){}
    static final class Station {
        final double x,y,z;
        final int floor;
        final ArrayList<Sample> samples=new ArrayList<>();
        Station(double x,double y,double z,int floor){this.x=x;this.y=y;this.z=z;this.floor=floor;}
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
    static double rttDeviationMeters(int reportedMm){return reportedMm/1000.0;}
    private static boolean validRttObservation(double d,double reportedSigma){
        return Double.isFinite(d)&&d>=.1&&d<=100&&Double.isFinite(reportedSigma)&&reportedSigma>=0;
    }
    static boolean floor(int floor){return floor>=-100&&floor<=100;}
    static double distance3(double x,double y,double z){return Math.hypot(Math.hypot(x,y),z);}
    boolean canMeasure(double x,double y){return canMeasure(x,y,0,0);}
    boolean canMeasure(double x,double y,double z,int floor){
        if(!coordinate(x)||!coordinate(y)||!coordinate(z)||!floor(floor))return false;
        for(Station s:stations){
            double separation=distance3(s.x-x,s.y-y,s.z-z);
            if(separation<.05)return s.floor==floor&&s.samples.size()<MAX_SAMPLES;
            if(separation<.75)return false;
        }
        return stations.size()<MAX_STATIONS;
    }
    boolean record(double x,double y,double value,double sigma,long observed,long requested,long now){
        return record(x,y,0,0,value,sigma,observed,requested,now);
    }
    boolean record(double x,double y,double z,int floor,double value,double sigma,long observed,long requested,long now){
        if(expired(now)||!canMeasure(x,y,z,floor)||observed<startedMs||!fresh(observed,requested,now)||observed<=newest)return false;
        if(method==Method.WIFI_RTT?!validRttObservation(value,sigma):!Double.isFinite(value)||value< -120||value> -1)return false;
        Station station=null;
        for(Station s:stations) {
            if(distance3(s.x-x,s.y-y,s.z-z)<.05){station=s;break;}
        }
        if(station==null){if(stations.size()>=MAX_STATIONS)return false;station=new Station(x,y,z,floor);stations.add(station);}
        if(station.samples.size()>=MAX_SAMPLES)return false;
        station.samples.add(new Sample(value,method==Method.WIFI_RTT?sigma:0,observed));newest=observed;return true;
    }
    boolean singlePlane(){
        if(stations.isEmpty())return true;
        Station origin=stations.get(0);
        for(Station s:stations)if(Math.abs(s.z-origin.z)>.05||s.floor!=origin.floor)return false;
        return true;
    }
    boolean legacyXY(){
        for(Station s:stations)if(s.z!=0||s.floor!=0)return false;
        return true;
    }
    List<Range> ranges(){
        ArrayList<Range> out=new ArrayList<>();
        for(Station s:stations){Range r=s.range(method,calibration);if(r!=null)out.add(r);}
        return out;
    }
    Estimate estimate(long now){
        if(expired(now))throw new IllegalArgumentException("Survey expired; clear and start a new session.");
        if(!singlePlane())throw new IllegalArgumentException("Stations have different heights or floors; no same-plane XY estimate.");
        if(method!=Method.WIFI_RTT&&calibration==null)throw new IllegalArgumentException("RSSI only. Calibrate this fixed device before estimating distance.");
        return solve(ranges());
    }
    Estimate3 estimate3(long now){
        if(expired(now))throw new IllegalArgumentException("Survey expired; clear and start a new session.");
        if(method!=Method.WIFI_RTT)throw new IllegalArgumentException("3D RSSI displays measured stations only. 3D anchor estimates require Wi-Fi RTT.");
        ArrayList<Range3> out=new ArrayList<>();
        for(Station s:stations){Range r=s.range(method,null);if(r!=null)out.add(new Range3(s.x,s.y,s.z,r.distance,r.sigma));}
        return solve3(out);
    }

    /** Orthographic local observation view: positive Z points upwards. */
    static Point2 project(double x,double y,double z,boolean angled){
        return angled?new Point2((x-y)*.7071067811865476,(x+y)*.3535533905932738-z*.8660254037844386)
                :new Point2(x,-y);
    }

    /** Display-only color scale; RTT encodes measured range, not RSSI. */
    static int[] color(Method method,double value){
        double strength=method==Method.WIFI_RTT?1-value/20:(value+100)/60;
        strength=Math.max(0,Math.min(1,strength));
        return new int[]{(int)Math.round(220*(1-strength)),(int)Math.round(100+120*strength),100};
    }

    /** Station vertices only. No faces, interpolated walls, radio IDs or absolute times. */
    String ply(long now){
        if(expired(now))throw new IllegalArgumentException("Expired survey");
        String unit=method==Method.WIFI_RTT?"median_distance_m":"median_rssi_dbm";
        StringBuilder p=new StringBuilder("ply\nformat ascii 1.0\ncomment Waylog manual local metres; observation stations only, not surfaces\n")
                .append("element vertex ").append(stations.size()).append("\nproperty double x\nproperty double y\nproperty double z\n")
                .append("property int floor\nproperty int fresh_samples\nproperty double ").append(unit)
                .append("\nproperty uchar red\nproperty uchar green\nproperty uchar blue\nend_header\n");
        for(Station s:stations){
            int[] rgb=color(method,s.median());
            p.append(String.format(java.util.Locale.US,"%.6f %.6f %.6f %d %d %.6f %d %d %d%n",
                    s.x,s.y,s.z,s.floor,s.samples.size(),s.median(),rgb[0],rgb[1],rgb[2]));
        }
        return p.toString();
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

    // 3D estimate is offered only for actual RTT measurements. Require separated,
    // well-conditioned noncoplanar stations, stable repeated ranges and bounded residual.
    static Estimate3 solve3(List<Range3> rows){
        int n=rows.size();
        if(n<4||n>MAX_STATIONS)throw new IllegalArgumentException("Need at least 4 separated, noncoplanar stations with 3 fresh RTT samples each.");
        double[] center=new double[3];
        for(int i=0;i<n;i++){
            Range3 r=rows.get(i);
            if(!coordinate(r.x)||!coordinate(r.y)||!coordinate(r.z)||!validRange(r.distance,r.sigma))throw invalid3();
            for(int j=0;j<i;j++){Range3 q=rows.get(j);if(distance3(r.x-q.x,r.y-q.y,r.z-q.z)<.75)throw invalid3();}
            center[0]+=r.x;center[1]+=r.y;center[2]+=r.z;
        }
        for(int k=0;k<3;k++)center[k]/=n;
        double[][] geometry=new double[3][3];double span=0;
        for(Range3 r:rows){
            double[] v={r.x-center[0],r.y-center[1],r.z-center[2]};
            span=Math.max(span,distance3(v[0],v[1],v[2]));
            accumulate(geometry,v,1);
        }
        if(span<.75||!wellConditioned(geometry))
            throw new IllegalArgumentException("3D estimate requires stations spread in X, Y and Z, not on one plane.");
        // Linear range-difference seed in centered coordinates.
        Range3 first=rows.get(0);double[][] linear=new double[3][3];double[] rhs=new double[3];
        double[] f={first.x-center[0],first.y-center[1],first.z-center[2]};
        for(int i=1;i<n;i++){
            Range3 r=rows.get(i);double[] q={r.x-center[0],r.y-center[1],r.z-center[2]};
            double[] v={2*(q[0]-f[0]),2*(q[1]-f[1]),2*(q[2]-f[2])};
            double y=first.distance*first.distance-r.distance*r.distance+dot(q,q)-dot(f,f);
            double weight=1/(first.sigma*first.sigma+r.sigma*r.sigma);
            accumulate(linear,v,weight);for(int k=0;k<3;k++)rhs[k]+=weight*v[k]*y;
        }
        double[] point=solveSystem(linear,rhs);
        for(int k=0;k<3;k++)point[k]+=center[k];
        double cost=cost3(rows,point);
        for(int i=0;i<40;i++){
            double[][] h=new double[3][3];double[] gradient=new double[3];
            normal3(rows,point,h,gradient);
            double[] delta=solveSystem(h,gradient);
            if(distance3(delta[0],delta[1],delta[2])<.001)break;
            boolean improved=false;
            for(double step=1;step>=1.0/64;step/=2){
                double[] trial={point[0]-step*delta[0],point[1]-step*delta[1],point[2]-step*delta[2]};
                double next=cost3(rows,trial);
                if(Double.isFinite(next)&&next<cost){point=trial;cost=next;improved=true;break;}
            }
            if(!improved)break;
        }
        if(!coordinate(point[0])||!coordinate(point[1])||!coordinate(point[2])||
                distance3(point[0]-center[0],point[1]-center[1],point[2]-center[2])>3*span)throw invalid3();
        double[][] h=new double[3][3];normal3(rows,point,h,new double[3]);
        if(!wellConditioned(h))throw invalid3();
        double rms=0,norm=0;
        for(Range3 r:rows){
            double residual=distance3(point[0]-r.x,point[1]-r.y,point[2]-r.z)-r.distance;
            rms+=residual*residual;norm+=residual*residual/(r.sigma*r.sigma);
        }
        rms=Math.sqrt(rms/n);norm=Math.sqrt(norm/n);
        double inverseTrace=0;
        for(int k=0;k<3;k++){double[] axis=new double[3];axis[k]=1;inverseTrace+=solveSystem(h,axis)[k];}
        double uncertainty=2*Math.sqrt(inverseTrace)*Math.max(1,norm);
        if(norm>2.5||!Double.isFinite(uncertainty)||uncertainty>Math.max(10,3*span))throw invalid3();
        return new Estimate3(point[0],point[1],point[2],uncertainty,rms,norm);
    }
    private static double dot(double[] a,double[] b){return a[0]*b[0]+a[1]*b[1]+a[2]*b[2];}
    private static void accumulate(double[][] h,double[] v,double weight){
        for(int i=0;i<3;i++)for(int j=0;j<3;j++)h[i][j]+=weight*v[i]*v[j];
    }
    private static double det3(double[][] h){
        return h[0][0]*(h[1][1]*h[2][2]-h[1][2]*h[2][1])
                -h[0][1]*(h[1][0]*h[2][2]-h[1][2]*h[2][0])
                +h[0][2]*(h[1][0]*h[2][1]-h[1][1]*h[2][0]);
    }
    private static boolean wellConditioned(double[][] h){
        double average=(h[0][0]+h[1][1]+h[2][2])/3;
        double det=det3(h);
        return average>0&&Double.isFinite(det)&&det>.015*average*average*average;
    }
    private static double[] solveSystem(double[][] matrix,double[] rhs){
        double[][] a=new double[3][4];double largest=0;
        for(int i=0;i<3;i++){System.arraycopy(matrix[i],0,a[i],0,3);a[i][3]=rhs[i];for(int j=0;j<3;j++)largest=Math.max(largest,Math.abs(a[i][j]));}
        if(!(largest>0)||!Double.isFinite(largest))throw invalid3();
        for(int k=0;k<3;k++){
            int pivot=k;
            for(int i=k+1;i<3;i++)if(Math.abs(a[i][k])>Math.abs(a[pivot][k]))pivot=i;
            if(Math.abs(a[pivot][k])<largest*1e-8)throw invalid3();
            double[] swap=a[k];a[k]=a[pivot];a[pivot]=swap;
            double div=a[k][k];for(int j=k;j<4;j++)a[k][j]/=div;
            for(int i=0;i<3;i++)if(i!=k){double factor=a[i][k];for(int j=k;j<4;j++)a[i][j]-=factor*a[k][j];}
        }
        double[] result={a[0][3],a[1][3],a[2][3]};
        for(double v:result)if(!Double.isFinite(v))throw invalid3();
        return result;
    }
    private static void normal3(List<Range3> rows,double[] p,double[][] h,double[] g){
        for(Range3 r:rows){
            double[] v={p[0]-r.x,p[1]-r.y,p[2]-r.z};
            double d=distance3(v[0],v[1],v[2]),weight=1/(r.sigma*r.sigma);
            for(int i=0;i<3;i++)v[i]/=Math.max(.001,d);
            accumulate(h,v,weight);
            for(int i=0;i<3;i++)g[i]+=weight*v[i]*(d-r.distance);
        }
    }
    private static double cost3(List<Range3> rows,double[] p){
        double sum=0;
        for(Range3 r:rows){double d=(distance3(p[0]-r.x,p[1]-r.y,p[2]-r.z)-r.distance)/r.sigma;sum+=d*d;}
        return sum;
    }
    private static IllegalArgumentException invalid3(){return new IllegalArgumentException("3D RTT ranges inconsistent or geometry uncertain. Repeat at separated stations at different heights.");}
    private static IllegalArgumentException invalid(){return new IllegalArgumentException("Ranges inconsistent or geometry uncertain. Add separated stations and repeat calibration.");}
}
