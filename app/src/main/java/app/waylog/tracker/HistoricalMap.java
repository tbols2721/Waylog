package app.waylog.tracker;

import android.content.Context;
import android.graphics.*;
import org.json.*;
import java.io.*;
import java.util.*;
import static app.waylog.tracker.Track.Fix;
import org.osmdroid.views.Projection;

final class HistoricalMap {
    static final int[] YEARS={1800,1900,1914,1945,1960,2000};
    static final int UNIT=65536;
    final Path outlines=new Path();
    final int year;
    final ArrayList<Event> events=new ArrayList<>();
    final ArrayList<Label> names=new ArrayList<>();
    Event selected;
    HistoricalMap(int year) {this.year=year;}
    static final class Event {
        final Fix fix;
        final int year;
        final String title;
        Event(JSONArray row) throws JSONException {
            year=row.getInt(0); title=row.getString(3);
            fix=new Fix(0,0,0,row.getDouble(1),row.getDouble(2),0);
        }
    }
    static final class Label {
        String name;
        float x,y,span;
    }
    void read(Context context) throws IOException,JSONException {
        load(context,"historyEvents");
        if (year!=0) load(context,"world"+year);
    }
    private void load(Context context,String name) throws IOException,JSONException {
        try (BufferedReader in=new BufferedReader(new InputStreamReader(
                context.getAssets().open(name+".js"),java.nio.charset.StandardCharsets.UTF_8))) {
            String text;
            while ((text=in.readLine())!=null) {
                if (!text.startsWith("[")) continue;
                JSONArray row=new JSONArray(text.substring(0,text.length()-1));
                if (name.equals("historyEvents")) { events.add(new Event(row)); continue; }
                for (int j=1;j<row.length();j++) {
                    JSONArray ring=row.getJSONArray(j);
                    RectF bounds=new RectF();
                    float previous=0;
                    for (int k=0;k<ring.length();k+=2) {
                        float x=(float)((rowCoord(ring,k)+180)/360*UNIT);
                        double lat=Math.toRadians(Math.max(-85,Math.min(85,rowCoord(ring,k+1))));
                        float y=(float)((.5-Math.log(Math.tan(Math.PI/4+lat/2))/(2*Math.PI))*UNIT);
                        if (k==0 || Math.abs(x-previous)>UNIT/2) outlines.moveTo(x,y);
                        else outlines.lineTo(x,y);
                        if (k==0) bounds.set(x,y,x,y); else bounds.union(x,y);
                        previous=x;
                    }
                    if (j==1 && bounds.width()>40 && bounds.width()<UNIT/2) {
                        Label label=new Label();
                        label.name=row.optString(0); label.x=bounds.centerX();label.y=bounds.centerY();
                        label.span=Math.min(bounds.width(),bounds.height()*3);names.add(label);
                    }
                }
            }
        }
    }
    private static double rowCoord(JSONArray row,int i) throws JSONException {return row.getDouble(i);}
    void draw(Canvas c,Projection p,Paint pen,float dp) {
        double world=p.getWorldMapSize();
        long left=p.getMercatorXFromPixel(0),top=p.getMercatorYFromPixel(0);
        float scale=(float)(world/UNIT);
        if (year!=0 && world<=262144) {
            c.drawColor(0x30b88732);
            pen.setTextSize(11*dp);
            pen.setTextAlign(Paint.Align.CENTER);
            for (int offset=-1;offset<=1;offset++) {
                float dx=(float)(world*offset-left);
                if (dx>p.getWidth() || dx+world<0) continue;
                c.save(); c.translate(dx,-top);c.scale(scale,scale);
                pen.setStyle(Paint.Style.STROKE);
                pen.setColor(0xff713619);pen.setStrokeWidth(2.6f*dp/scale);c.drawPath(outlines,pen);
                pen.setColor(0xffffce78);pen.setStrokeWidth(1.25f*dp/scale);c.drawPath(outlines,pen);
                c.restore();
                for (Label label:names) {
                    float x=label.x*scale+dx,y=label.y*scale-top;
                    if (x<0||x>p.getWidth()||y<0||y>p.getHeight()||label.span*scale<pen.measureText(label.name)*1.15) continue;
                    pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp*3);pen.setColor(0xffffedcb);
                    c.drawText(label.name,x,y,pen);
                    pen.setStyle(Paint.Style.FILL);pen.setColor(0xff452612);
                    c.drawText(label.name,x,y,pen);
                }
            }
        }
        pen.setStyle(Paint.Style.FILL);pen.setTextAlign(Paint.Align.LEFT);pen.setTextSize(11*dp);
        String text=selected!=null?selected.year+" · "+selected.title:
                year==0?"Events · USGS & selected history":year+" · A. Ourednik"+(world>262144?" · Zoom out for borders":"");
        while (text.length()>3 && pen.measureText(text)>p.getWidth()-32*dp) text=text.substring(0,text.length()-2)+"…";
        float y=p.getHeight()-38*dp;
        pen.setColor(0xff452612);c.drawRoundRect(10*dp,y-15*dp,22*dp+pen.measureText(text),y+6*dp,6*dp,6*dp,pen);
        pen.setColor(0xffffedcb);c.drawText(text,16*dp,y,pen);
    }
}
