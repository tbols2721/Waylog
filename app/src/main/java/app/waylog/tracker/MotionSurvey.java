package app.waylog.tracker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local, relative estimates only. No absolute location, identity or clock data. */
final class MotionSurvey {
    static final int LIMIT=20_000;
    static final class Point {
        final double x,y,z,uncertainty;
        final boolean starts;
        Point(double x,double y,double z,double uncertainty,boolean starts) {
            this.x=x;this.y=y;this.z=z;this.uncertainty=uncertainty;this.starts=starts;
        }
    }
    static final class Landmark {
        final String label;
        final Point point;
        Landmark(String label,Point point) {this.label=label;this.point=point;}
    }
    private final ArrayList<Point> path=new ArrayList<>();
    private final ArrayList<Landmark> marks=new ArrayList<>();
    private double stride,headingOffset,pressureOrigin=Double.NaN,z=Double.NaN,uncertainty;
    private boolean gap;
    List<Point> path() {return Collections.unmodifiableList(path);}
    List<Landmark> landmarks() {return Collections.unmodifiableList(marks);}
    Point latest() {return path.isEmpty()?null:path.get(path.size()-1);}
    boolean full() {return path.size()>=LIMIT;}
    boolean start(double stride,double raw,double facing) {
        if (!path.isEmpty() || !Double.isFinite(stride) || stride<.2 || stride>1.5 || !heading(raw) || !heading(facing)) return false;
        this.stride=stride;
        headingOffset=facing-raw;
        path.add(new Point(0,0,Double.NaN,0,true));
        return true;
    }
    boolean anchor(double x,double y,double raw,double facing) {
        if (path.isEmpty() || full() || !bounded(x) || !bounded(y) || !heading(raw) || !heading(facing)) return false;
        headingOffset=facing-raw;
        uncertainty=0;gap=false;
        path.add(new Point(x,y,z,uncertainty,true));
        return true;
    }
    static boolean heading(double value) {return Double.isFinite(value) && value>=-360 && value<=360;}
    private static boolean bounded(double value) {return Double.isFinite(value) && Math.abs(value)<=10_000;}
    void pressure(double hpa) {
        if (!Double.isFinite(hpa)||hpa<300||hpa>1100)return;
        if (!Double.isFinite(pressureOrigin)) pressureOrigin=hpa;
        z=44330*(1-Math.pow(hpa/pressureOrigin,.190294957));
    }
    boolean step(double raw) {
        if (path.isEmpty() || full())return false;
        if (!heading(raw)) { // Don't invent a direction for a step with no reliable heading.
            gap=true;uncertainty+=stride; return false;
        }
        Point prev=latest();
        double heading=Math.toRadians(raw+headingOffset);
        uncertainty+=.2*stride; // heuristic drift allowance, NOT a confidence interval.
        double x=prev.x+Math.sin(heading)*stride,y=prev.y+Math.cos(heading)*stride;
        if (!bounded(x)||!bounded(y))return false;
        path.add(new Point(x,y,z,uncertainty,gap));
        gap=false;return true;
    }
    boolean landmark(String label) {
        if (latest()==null || marks.size()>=500 || label==null || label.trim().isEmpty() || label.length()>80)return false;
        marks.add(new Landmark(label.trim(),latest()));return true;
    }
    void clear() {path.clear();marks.clear();pressureOrigin=z=Double.NaN;uncertainty=0;gap=false;}
}
