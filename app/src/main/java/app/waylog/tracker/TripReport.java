package app.waylog.tracker;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.ActivityNotFoundException;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Generates an offline abstract route, never a screenshot of the online map. */
final class TripReport {
    static final int PDF=180, PNG=181;
    private static final int WIDTH=1530,HEIGHT=1980;
    private static final int MAX_ROWS=100_000,MAX_CIRCLES=600;
    private final MainActivity a;
    private final WaylogApp app;
    TripReport(MainActivity activity) {a=activity;app=a.app;}

    record Circle(double lat,double lon,int radius) {
        double distance(Track.Fix p) {return Track.meters(lat,lon,p.lat,p.lon);}
    }
    record Point(double x,double y,boolean join) {}
    record Model(List<Point> points,double meters,long duration) {}
    record Privacy(String places,String home,int radius) {
        static Privacy current(SharedPreferences prefs) {
            return new Privacy(prefs.getString("places","[]"),prefs.getString(Prefs.HOME,null),
                    Math.max(250,prefs.getInt("trim",0)));
        }
    }
    record Pending(Bitmap image,Privacy privacy) {}

    static Model model(List<Track.Fix> rows,List<Journey.Place> places,int radius) {
        if(rows.size()>MAX_ROWS) throw new IllegalArgumentException("Choose a shorter period (up to 100,000 fixes).");
        ArrayList<Circle> circles=new ArrayList<>();
        for(Journey.Place p:places) if(p.hidden||p.home()){
            if(!(Math.abs(p.lat)<=90)||!(Math.abs(p.lon)<=180)||p.radius<10||p.radius>100000)
                throw new IllegalArgumentException("Check saved private zones before preparing a report.");
            circles.add(new Circle(p.lat,p.lon,p.radius));
        }
        for(int i=0;i<rows.size();i++){
            Track.Fix p=rows.get(i);
            if(i==0||!Track.joins(rows.get(i-1),p)) circles.add(new Circle(p.lat,p.lon,radius));
            if(i==rows.size()-1||!Track.joins(p,rows.get(i+1))) circles.add(new Circle(p.lat,p.lon,radius));
            if(circles.size()>MAX_CIRCLES) throw new IllegalArgumentException("Choose a shorter period with fewer recording gaps.");
        }
        ArrayList<Point> visible=new ArrayList<>();
        Track.Fix previous=null;double distance=0,lastX=Double.NaN;
        long duration=0;
        for(Track.Fix p:rows){
            boolean hide=false;
            for(Circle c:circles) if(c.distance(p)<=c.radius){hide=true;break;}
            if(hide){previous=null;continue;}
            double leg=previous==null?0:Track.meters(previous,p);
            boolean join=previous!=null&&Track.joins(previous,p);
            if(join) for(Circle c:circles)
                if(c.distance(previous)<=c.radius+leg&&c.distance(p)<=c.radius+leg){join=false;break;}
            if(join){distance+=leg;duration+=p.time-previous.time;}
            double x=(p.lon+180)/360;
            if(Double.isFinite(lastX)) x-=Math.rint(x-lastX);
            lastX=x;
            double radians=Math.toRadians(Math.max(-85.05112878,Math.min(85.05112878,p.lat)));
            double y=.5-Math.log(Math.tan(Math.PI/4+radians/2))/(2*Math.PI);
            visible.add(new Point(x,y,join));previous=p;
        }
        return new Model(java.util.Collections.unmodifiableList(visible),distance,duration);
    }

    static Bitmap render(Model model,Units units) {
        Bitmap image=Bitmap.createBitmap(WIDTH,HEIGHT,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(image);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        c.drawColor(0xfffbfaf6);
        rect(c,paint,0,0,WIDTH,260,0xff123b39);
        text(c,paint,"W A Y L O G   /   T R I P   R E P O R T",88,91,27,0xffb7ded0,true);
        text(c,paint,"Trip report",88,183,70,Color.WHITE,true);
        String[] labels={"VISIBLE DISTANCE","VISIBLE RECORDED TIME","VISIBLE FIXES"};
        String[] values={units.distance(model.meters),Journey.duration(model.duration),String.valueOf(model.points.size())};
        for(int i=0;i<3;i++){
            float x=88+i*465;
            text(c,paint,labels[i],x,332,24,0xff53635c,true);
            text(c,paint,values[i],x,400,50,0xff123b39,true);
        }
        float l=88,t=463,r=1442,b=1718;
        rect(c,paint,l,t,r,b,0xffeaf0eb);
        paint.setColor(0xffd4ded8);paint.setStrokeWidth(2);
        for(float x=l+45;x<r;x+=45)c.drawLine(x,t,x,b,paint);
        for(float y=t+45;y<b;y+=45)c.drawLine(l,y,r,y,paint);
        if(model.points.isEmpty()){
            text(c,paint,"No route remains after privacy masking.",l+50,(t+b)/2,37,0xff53635c,true);
        }else{
            double minX=Double.POSITIVE_INFINITY,maxX=Double.NEGATIVE_INFINITY,minY=minX,maxY=maxX;
            for(Point p:model.points){minX=Math.min(minX,p.x);maxX=Math.max(maxX,p.x);minY=Math.min(minY,p.y);maxY=Math.max(maxY,p.y);}
            double scale=Math.min((r-l-120)/Math.max(1e-9,maxX-minX),(b-t-120)/Math.max(1e-9,maxY-minY));
            float px=0,py=0;
            paint.setColor(0xff136b59);paint.setStrokeWidth(12);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            for(Point p:model.points){
                float x=(float)((l+r)/2+(p.x-(minX+maxX)/2)*scale);
                float y=(float)((t+b)/2+(p.y-(minY+maxY)/2)*scale);
                if(p.join)c.drawLine(px,py,x,y,paint);else c.drawCircle(x,y,7,paint);
                px=x;py=y;
            }
        }
        text(c,paint,"OFFLINE ROUTE SHAPE · NO STREET MAP OR LOCATION LABELS",88,1766,23,0xff53635c,true);
        rect(c,paint,88,1835,1442,1837,0xffd3ded7);
        text(c,paint,"Privacy-masked preview. Nearby route shapes may still reveal a location.",88,1890,25,0xff53635c,false);
        text(c,paint,"Distance and time count only displayed, connected fixes.",88,1932,25,0xff53635c,false);
        return image;
    }
    private static void rect(Canvas c,Paint p,float l,float t,float r,float b,int color){p.setColor(color);c.drawRect(l,t,r,b,p);}
    private static void text(Canvas c,Paint p,String s,float x,float y,float size,int color,boolean bold){
        p.setColor(color);p.setTextSize(size);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(s,x,y,p);
    }

    static void write(Bitmap image,OutputStream out,int kind) throws IOException {
        if(kind==PNG){if(!image.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("PNG");return;}
        if(kind!=PDF)throw new IOException("Unknown report type");
        PdfDocument pdf=new PdfDocument();
        try{
            PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(612,792,1).create());
            page.getCanvas().drawBitmap(image,null,new Rect(0,0,612,792),new Paint(Paint.FILTER_BITMAP_FLAG));
            pdf.finishPage(page);pdf.writeTo(out);
        }finally{pdf.close();}
    }

    void preview(TimeRange range){
        if(app.exporting){app.message("Wait for the file operation to finish.");return;}
        SharedPreferences prefs=Prefs.prefs(a);
        Privacy privacy=Privacy.current(prefs);
        List<Journey.Place> places;
        try{places=Prefs.places(a);}catch(RuntimeException e){app.message("Check saved private zones first.");return;}
        Units units=Units.current();app.message("Preparing privacy-masked preview…");
        app.analytics.execute(()->{
            try{
                ArrayList<Track.Fix> points=new ArrayList<>();
                app.store.scan(range,null,java.util.Collections.emptyList(),p->{
                    if(points.size()>=MAX_ROWS)throw new IllegalArgumentException("Choose a shorter period (up to 100,000 fixes).");
                    points.add(p);
                });
                Model model=model(points,places,privacy.radius);
                Bitmap image=render(model,units);
                app.main.post(()->{
                    if(!a.guard.visible()||!privacy.equals(Privacy.current(prefs))){image.recycle();return;}
                    showPreview(image,model,privacy,units);
                });
            }catch(IllegalArgumentException e){app.main.post(()->app.message(e.getMessage()));}
            catch(RuntimeException e){app.main.post(()->app.message("Unable to prepare the report."));}
        });
    }
    private void showPreview(Bitmap image,Model model,Privacy privacy,Units units){
        Ui.Sheet sheet=a.ui.new Sheet("Trip report & map poster");
        sheet.dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        sheet.line("Local preview. Home and private zones are hidden. Each segment’s endpoints hide at least "+units.height(privacy.radius)+". The output has no coordinates, times or map-provider labels. Route shapes may still identify a location.",false);
        ImageView view=new ImageView(a);view.setImageBitmap(image);view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setContentDescription("Privacy-masked trip report preview");
        sheet.content.addView(view,a.ui.row(420));
        sheet.line(model.points.size()+" visible fixes · "+units.distance(model.meters)+". Choose a local folder. Files are unencrypted.",false);
        CheckBox confirm=new CheckBox(a);confirm.setText("I reviewed this masked preview");
        sheet.content.addView(confirm,a.ui.row(54));
        TextView pdf=sheet.action("Save PDF report",()->choose(image,privacy,sheet,PDF));
        TextView png=sheet.action("Save PNG poster",()->choose(image,privacy,sheet,PNG));
        java.util.function.Consumer<Boolean> enable=checked->{
            boolean ready=checked&&!model.points.isEmpty();pdf.setEnabled(ready);png.setEnabled(ready);
            pdf.setAlpha(ready?1f:.45f);png.setAlpha(ready?1f:.45f);
        };
        enable.accept(false);confirm.setOnCheckedChangeListener((b,checked)->enable.accept(checked));
        sheet.dialog.setOnDismissListener(d->{if(app.reportPending==null||app.reportPending.image!=image)image.recycle();});
        sheet.show();
        if(!sheet.dialog.isShowing())image.recycle();
    }
    private void choose(Bitmap image,Privacy privacy,Ui.Sheet sheet,int kind){
        if(app.exporting){app.message("Wait for the file operation to finish.");return;}
        if(!privacy.equals(Privacy.current(Prefs.prefs(a)))){app.message("Privacy settings changed. Open the preview again.");sheet.dialog.dismiss();return;}
        if(app.reportPending!=null)app.reportPending.image.recycle();
        app.reportPending=new Pending(image,privacy);sheet.dialog.dismiss();
        Intent pick=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(kind==PDF?"application/pdf":"image/png")
                .putExtra(Intent.EXTRA_TITLE,kind==PDF?"waylog-trip-report.pdf":"waylog-trip-poster.png");
        try{a.startActivityForResult(pick,kind);}catch(ActivityNotFoundException e){result(kind,null);app.message("Enable the Files app to save a report.");}
    }
    void result(int kind,Uri uri){
        Pending pending=app.reportPending;app.reportPending=null;
        if(pending==null){if(uri!=null)app.message("Preview expired. Open the report again.");return;}
        if(uri==null||app.exporting||!pending.privacy.equals(Privacy.current(Prefs.prefs(a)))){
            pending.image.recycle();if(uri!=null)app.message("Preview unavailable. Open the report again.");return;
        }
        app.exporting=true;a.onStateChanged();
        app.exports.execute(()->{
            String message;
            try(OutputStream out=app.getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException("No output");
                if(!pending.privacy.equals(Privacy.current(Prefs.prefs(app))))throw new IOException("Privacy changed");
                write(pending.image,out,kind);message=kind==PDF?"PDF report saved":"PNG poster saved";
            }catch(IOException|RuntimeException e){message="Report not saved. Reopen the preview and check the destination.";}
            finally{pending.image.recycle();}
            String result=message;
            app.main.post(()->{app.exporting=false;app.message(result);if(app.observer!=null)app.observer.onStateChanged();});
        });
    }
}
