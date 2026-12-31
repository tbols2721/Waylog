package app.waylog.tracker;

import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Parse explicit, bounded, timestamped source files locally. No network or filesystem extraction. */
final class ExternalImport {
    enum Format { GPX, KML, CSV }
    static final int MAX_POINTS=100_000, MAX_BYTES=16*1024*1024, MAX_EXPANDED=32*1024*1024;
    private static final String KML="http://www.opengis.net/kml/2.2", GX="http://www.google.com/kml/ext/2.2";
    record Point(long session,long time,double lat,double lon,Double altitude,Double accuracy,Double speed,Double bearing,int offset,Integer interval,boolean split) {}
    record Parsed(Format format,List<Point> points,int duplicateRows,long from,long through) {}
    private record Key(long time,double lat,double lon) {}
    private record Coordinate(double lat,double lon,Double altitude) {}
    private static final class Builder {
        final ArrayList<Point> points=new ArrayList<>();
        final HashSet<Key> seen=new HashSet<>();
        int duplicates,rawCount;
        long from=Long.MAX_VALUE,through=Long.MIN_VALUE;
        long session=0,last=-1;
        boolean first=true, gap=false;
        void segment() { first=true;last=-1;gap=false; }
        void add(long time,Coordinate c,Long suppliedSession,Integer interval,boolean boundary) throws IOException {
            add(time,c,suppliedSession,interval,boundary,null,null,null,0);
        }
        void add(long time,Coordinate c,Long suppliedSession,Integer interval,boolean boundary,
                 Double accuracy,Double speed,Double bearing,int offset) throws IOException {
            if (++rawCount>MAX_POINTS || time<0 || time>253402300799999L ||
                    (!first && !boundary && time<last)) throw bad();
            if (first || boundary) {session=suppliedSession==null?time:suppliedSession;first=true;}
            if (suppliedSession!=null && !first && suppliedSession!=session) throw bad();
            boolean split=first||gap;
            first=false;last=time;
            if (!seen.add(new Key(time,c.lat,c.lon))) {duplicates++;gap=true;return;}
            points.add(new Point(session,time,c.lat,c.lon,c.altitude,accuracy,speed,bearing,offset,interval,split));
            gap=false;from=Math.min(from,time);through=Math.max(through,time);
        }
        Parsed finish(Format format) throws IOException {
            if (points.isEmpty()) throw bad();
            return new Parsed(format,Collections.unmodifiableList(new ArrayList<>(points)),duplicates,from,through);
        }
    }
    private static IOException bad(){return new IOException("Unsupported, malformed or oversized route file");}
    private static byte[] bounded(InputStream in,int limit) throws IOException {
        if (in==null) throw bad();
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buffer=new byte[8192];int n;
        while ((n=in.read(buffer))!=-1) {
            if (n>limit-out.size()) throw bad();
            out.write(buffer,0,n);
        }
        return out.toByteArray();
    }
    static Parsed parse(InputStream in,Format format) throws Exception {
        byte[] bytes=bounded(in,MAX_BYTES);
        if (format==Format.CSV) return csv(bytes);
        if (format==Format.KML && bytes.length>=4 && bytes[0]=='P' && bytes[1]=='K') bytes=kmz(bytes);
        return xml(bytes,format);
    }
    private static byte[] kmz(byte[] bytes) throws IOException {
        byte[] doc=null;int count=0,total=0;
        try (ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry=zip.getNextEntry())!=null) {
                String name=entry.getName();
                if (++count>64 || name.isEmpty() || name.length()>256 || name.startsWith("/") ||
                        name.contains("\\") || name.contains(":") || Arrays.asList(name.split("/")).contains("..")) throw bad();
                byte[] expanded=bounded(zip,MAX_EXPANDED-total);
                total+=expanded.length;
                if (!entry.isDirectory() && name.toLowerCase(Locale.ROOT).endsWith(".kml")) {
                    if (doc!=null) throw bad(); // no ambiguous multi-document archives
                    doc=expanded;
                }
                zip.closeEntry();
            }
        }
        if (doc==null) throw bad();
        return doc;
    }
    private static long time(String v) throws IOException {
        try {long ms=OffsetDateTime.parse(v.trim()).toInstant().toEpochMilli();
            if (ms<0 || ms>253402300799999L) throw bad(); return ms;
        } catch (RuntimeException e) {throw bad();}
    }
    private static double finite(String s,double bound) throws IOException {
        try {double v=Double.parseDouble(s.trim());if (!Double.isFinite(v)||Math.abs(v)>bound) throw bad();return v==0?0:v;}
        catch (RuntimeException e) {throw bad();}
    }
    private static Double optional(String s,double bound,boolean nonnegative) throws IOException {
        if (s.trim().isEmpty())return null;
        double v=finite(s,bound);if(nonnegative&&v<0)throw bad();return v;
    }
    private static Coordinate coordinate(String lat,String lon,String alt) throws IOException {
        if (lat==null||lon==null) throw bad();
        return new Coordinate(finite(lat,90),finite(lon,180),alt==null||alt.trim().isEmpty()?null:finite(alt,1_000_000));
    }
    private static Coordinate kmlCoordinate(String s,boolean track) throws IOException {
        String[] parts=track?s.trim().split("\\s+"):s.trim().split(",",-1);
        if (parts.length<2||parts.length>3) throw bad();
        return coordinate(parts[1],parts[0],parts.length==3?parts[2]:null);
    }
    private static String leaf(XmlPullParser p) throws Exception {
        int depth=p.getDepth();StringBuilder value=new StringBuilder();
        for (int token=p.nextToken();token!=XmlPullParser.END_DOCUMENT;token=p.nextToken()) {
            if (token==XmlPullParser.END_TAG && p.getDepth()==depth) return value.toString().trim();
            if (token==XmlPullParser.TEXT||token==XmlPullParser.CDSECT||token==XmlPullParser.IGNORABLE_WHITESPACE) {
                value.append(p.getText());if (value.length()>256) throw bad();
            } else if (token!=XmlPullParser.COMMENT) throw bad();
        }
        throw bad();
    }
    private static Parsed xml(byte[] bytes,Format format) throws Exception {
        XmlPullParser p=Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);
        p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);
        p.setInput(new ByteArrayInputStream(bytes),null);
        Builder b=new Builder();
        boolean root=false;
        String rootNs="";
        int segment=0,point=0,track=0,placemark=0,stamp=0,kpoint=0;
        String lat=null,lon=null,alt=null,when=null;
        Coordinate loc=null;
        ArrayList<Long> times=new ArrayList<>();
        ArrayList<Coordinate> coords=new ArrayList<>();
        for (int token=p.nextToken();token!=XmlPullParser.END_DOCUMENT;token=p.nextToken()) {
            if (token==XmlPullParser.DOCDECL||token==XmlPullParser.ENTITY_REF||p.getDepth()>64) throw bad();
            if (token!=XmlPullParser.START_TAG&&token!=XmlPullParser.END_TAG) continue;
            int d=p.getDepth();String name=p.getName(),ns=p.getNamespace();
            if (token==XmlPullParser.START_TAG) {
                if (d==1) {
                    if (root || (format==Format.GPX && (!name.equals("gpx")||
                            !(ns.isEmpty()||ns.equals("http://www.topografix.com/GPX/1/1")||ns.equals("http://www.topografix.com/GPX/1/0")))) ||
                            (format==Format.KML&&(!name.equals("kml")||!ns.equals(KML)))) throw bad();
                    root=true;rootNs=ns;continue;
                }
                if (format==Format.GPX&&ns.equals(rootNs)) {
                    if (name.equals("trkseg")) {if (segment!=0) throw bad();segment=d;b.segment();}
                    else if (name.equals("trkpt")&&segment>0&&d==segment+1) {
                        if (point!=0) throw bad();point=d;lat=p.getAttributeValue(null,"lat");lon=p.getAttributeValue(null,"lon");when=alt=null;
                    } else if (point>0&&d==point+1&&name.equals("time")) {if(when!=null)throw bad();when=leaf(p);}
                    else if (point>0&&d==point+1&&name.equals("ele")) {if(alt!=null)throw bad();alt=leaf(p);}
                } else if (format==Format.KML) {
                    if (ns.equals(KML)&&name.equals("Placemark")) {if(placemark!=0)throw bad();placemark=d;loc=null;when=null;}
                    else if (ns.equals(GX)&&name.equals("Track")) {
                        if(track!=0||placemark==0)throw bad();track=d;times.clear();coords.clear();
                    } else if (track>0&&d==track+1&&ns.equals(KML)&&name.equals("when")) {
                        if (times.size()>=MAX_POINTS)throw bad();times.add(time(leaf(p)));
                    } else if (track>0&&d==track+1&&ns.equals(GX)&&name.equals("coord")) {
                        if (coords.size()>=MAX_POINTS)throw bad();coords.add(kmlCoordinate(leaf(p),true));
                    } else if (ns.equals(KML)&&name.equals("TimeStamp")&&placemark>0&&d==placemark+1) stamp=d;
                    else if (ns.equals(KML)&&name.equals("Point")&&placemark>0) {if(kpoint!=0||loc!=null)throw bad();kpoint=d;}
                    else if (stamp>0&&d==stamp+1&&ns.equals(KML)&&name.equals("when")) {if(when!=null)throw bad();when=leaf(p);}
                    else if (kpoint>0&&d==kpoint+1&&ns.equals(KML)&&name.equals("coordinates")) {if(loc!=null)throw bad();loc=kmlCoordinate(leaf(p),false);}
                    else if (ns.equals(KML)&&name.equals("NetworkLink")) throw bad();
                    else if (ns.equals(KML)&&(name.equals("LineString")||name.equals("Polygon"))) throw bad();
                }
            } else {
                if (format==Format.GPX&&ns.equals(rootNs)) {
                    if (point==d&&name.equals("trkpt")) {
                        if(when==null)throw bad();b.add(time(when),coordinate(lat,lon,alt),null,null,false);point=0;
                    } else if(segment==d&&name.equals("trkseg")) segment=0;
                } else if(format==Format.KML) {
                    if(track==d&&ns.equals(GX)&&name.equals("Track")) {
                        if(times.isEmpty()||times.size()!=coords.size())throw bad();
                        b.segment();for(int i=0;i<times.size();i++)b.add(times.get(i),coords.get(i),null,null,false);
                        track=0;
                    } else if (stamp==d&&name.equals("TimeStamp"))stamp=0;
                    else if (kpoint==d&&name.equals("Point")){if(loc==null)throw bad();kpoint=0;}
                    else if(placemark==d&&name.equals("Placemark")) {
                        if(loc!=null) {if(when==null)throw bad();b.segment();b.add(time(when),loc,null,null,false);}
                        placemark=0;
                    }
                }
            }
        }
        if (!root)throw bad();
        return b.finish(format);
    }
    private static final String WAYLOG_CSV="id,session_id,time_utc,time_local,latitude,longitude,accuracy_m,altitude_m,speed_mps,bearing_deg,interval_s,segment_start";
    private static final String SIMPLE_CSV="time_utc,latitude,longitude";
    private static Parsed csv(byte[] bytes) throws IOException {
        String text;
        try {text=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();}
        catch(java.nio.charset.CharacterCodingException e){throw bad();}
        try (BufferedReader in=new BufferedReader(new StringReader(text))) {
            String header=in.readLine();if(header==null)throw bad();
            if(header.startsWith("\uFEFF"))header=header.substring(1);
            boolean own=header.equals(WAYLOG_CSV);
            if(!own&&!header.equals(SIMPLE_CSV))throw bad();
            String line;Builder b=new Builder();long priorSession=Long.MIN_VALUE;int interval=5;
            while((line=in.readLine())!=null) {
                if(line.trim().isEmpty())continue;
                if(line.length()>2048)throw bad();
                // The supported schemas contain only scalar numeric and ISO timestamp fields.
                String[] a=line.split(",",-1);
                if(a.length!=(own?12:3))throw bad();
                try {
                    long t=time(a[own?2:0]);
                    long session=own?Long.parseLong(a[1]):0;
                    boolean split=false;
                    if(own) {
                        interval=Integer.parseInt(a[10]);
                        if(interval<1||interval>300||session<0||(!a[11].equals("true")&&!a[11].equals("false")))throw bad();
                        split=session!=priorSession||Boolean.parseBoolean(a[11]);
                    }
                    OffsetDateTime local=OffsetDateTime.parse(a[own?3:0]);
                    if(local.toInstant().toEpochMilli()!=t)throw bad();
                    b.add(t,coordinate(a[own?4:1],a[own?5:2],own?a[7]:null),own?session:null,own?interval:null,split,
                            own?optional(a[6],1_000_000,true):null,own?optional(a[8],100_000,true):null,
                            own?optional(a[9],360,true):null,local.getOffset().getTotalSeconds());
                    priorSession=session;
                } catch (RuntimeException e) {throw bad();}
            }
            return b.finish(Format.CSV);
        }
    }
}
