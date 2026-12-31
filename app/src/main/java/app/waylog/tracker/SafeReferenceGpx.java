package app.waylog.tracker;

import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import java.io.*;
import java.util.*;

/** Geometry-only reference import. Never creates history or invents fix times. */
final class SafeReferenceGpx {
    static List<double[]> read(InputStream in) throws Exception {
        if(in==null)throw bad();
        byte[] buffer=new byte[8192];ByteArrayOutputStream data=new ByteArrayOutputStream();int n;
        while((n=in.read(buffer))!=-1){if(n>16*1024*1024-data.size())throw bad();data.write(buffer,0,n);}
        XmlPullParser p=Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);
        p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);
        p.setInput(new ByteArrayInputStream(data.toByteArray()),null);
        boolean root=false,seen=false;String ns="",shape="";
        int depth=0;
        ArrayList<double[]> points=new ArrayList<>();
        for(int token=p.nextToken();token!=XmlPullParser.END_DOCUMENT;token=p.nextToken()){
            if(token==XmlPullParser.DOCDECL||token==XmlPullParser.ENTITY_REF||p.getDepth()>64)throw bad();
            if(token==XmlPullParser.START_TAG){
                String name=p.getName(),space=p.getNamespace();int d=p.getDepth();
                if(d==1){
                    if(root||!name.equals("gpx")||!(space.isEmpty()||
                            space.equals("http://www.topografix.com/GPX/1/1")||
                            space.equals("http://www.topografix.com/GPX/1/0")))throw bad();
                    root=true;ns=space;
                }else if(space.equals(ns)&&(name.equals("rte")||name.equals("trkseg"))){
                    if(seen)throw bad();seen=true;depth=d;shape=name;
                }else if(depth>0&&d==depth+1&&space.equals(ns)&&name.equals(shape.equals("rte")?"rtept":"trkpt")){
                    if(points.size()>=100_000)throw bad();
                    try {
                        double lat=Double.parseDouble(p.getAttributeValue(null,"lat"));
                        double lon=Double.parseDouble(p.getAttributeValue(null,"lon"));
                        if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)throw bad();
                        points.add(new double[]{lat,lon});
                    }catch(RuntimeException e){throw bad();}
                }
            }else if(token==XmlPullParser.END_TAG&&depth==p.getDepth())depth=0;
        }
        if(!root||points.size()<2||depth!=0)throw bad();
        return Collections.unmodifiableList(new ArrayList<>(points));
    }
    private static IOException bad(){return new IOException("Unsupported or oversized GPX reference");}
}
