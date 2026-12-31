package app.waylog.tracker;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;

final class TerrainPanel {
    private static final int N=40;
    private final MainActivity a;
    private final Ui ui;
    private Ui.Sheet sheet;
    private Elevation route;
    private Landscape scene;
    private SeekBar seek;
    private TextView play, caption;
    private int[][] heights;
    private double floor,relief;
    private boolean playing;
    private android.animation.ValueAnimator animation;

    TerrainPanel(MainActivity a) {this.a=a;ui=a.ui;}
    void show() {
        if (a.track.fixes.size()<2) {a.app.message("Choose a recorded trip first.");return;}
        int i=a.selected>=0?a.selected:a.track.fixes.size()-1;
        Guide segment=new Guide(Guide.Mode.GHOST,a.track.fixes,i);
        if (segment.path.size()<2) {a.app.message("Select a continuous part of a trip.");return;}
        route=new Elevation(segment.path);
        floor=route.valid>0?route.low:0;
        relief=Math.max(10,route.high-route.low);
        sheet=ui.new Sheet("3D replay",a.field::show);
        scene=new Landscape();
        scene.setContentDescription("3D route and altitude profile. Drag to rotate.");
        scene.setBackground(ui.box(0xff0b1732,18));
        sheet.content.addView(scene,ui.row(310));
        caption=sheet.line("",true);
        seek=new SeekBar(a);
        seek.setMax(1000);
        seek.setContentDescription("Flyover position");
        sheet.content.addView(seek,ui.row(46));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar b,int value,boolean user) { update(value); }
            @Override public void onStartTrackingTouch(SeekBar b) {stop();}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        play=sheet.action("Play flyover",()->{ if (playing) stop();else start(); });
        sheet.line("Drag to rotate. A 30-second pass follows the selected continuous segment. Relief is exaggerated.",false);
        if (route.valid>0) {
            sheet.line("GPS elevation  ·  "+Units.current().height(route.low)+" – "+Units.current().height(route.high),true);
            sheet.line(String.format(Locale.getDefault(),"↑ %s gained   ↓ %s lost\nSteepest sampled grades   +%.1f%%   %.1f%%",
                    Units.current().height(route.gain),Units.current().height(route.loss),route.up,route.down),false);
            sheet.line("GPS heights can be noisy. Changes under 3 m are ignored for totals. Grades need at least 20 m between height changes.",false);
        } else sheet.line("No GPS altitude for this segment. The path starts flat. Load terrain to see ground relief.",false);
        if (!Prefs.prefs(a).getBoolean("offline",false)) {
            TextView load=sheet.action("Load terrain from AWS",()->{});
            load.setOnClickListener(v->{
                if (!load.isEnabled()) return;
                load.setEnabled(false);load.setText("Loading terrain…");
                a.app.exports.execute(()->{
                    try {
                        int[][] terrain=fetch(route);
                        a.app.main.post(()->{
                            if (!sheet.dialog.isShowing()) return;
                            heights=terrain;
                            int min=Integer.MAX_VALUE,max=Integer.MIN_VALUE;
                            for (int[] row:terrain) for (int h:row) {min=Math.min(min,h);max=Math.max(max,h);}
                            floor=min;relief=Math.max(15,max-min);
                            load.setText("Terrain loaded · Mapzen");
                            update(seek.getProgress());
                        });
                    } catch (Exception e) {a.app.main.post(()->{
                        load.setEnabled(true);load.setText("Retry terrain");
                        if (sheet.dialog.isShowing()) a.app.message("Terrain unavailable. GPS replay still works.");
                    });}
                });
            });
            sheet.line("Optional. Requests up to four Mapzen elevation tiles from Amazon S3. Tile coordinates reveal the area. The line follows ground height on the terrain mesh.",false);
            sheet.option("Terrain credits","Mapzen · USGS · NOAA and other providers",0,false,()->{
                Ui.Sheet c=ui.new Sheet("Terrain sources");
                c.line("Mapzen Terrain Tiles via AWS Open Data. US 3DEP and global GMTED2010/SRTM courtesy of USGS. ETOPO1 from NOAA. ArcticDEM from DigitalGlobe imagery, NSF awards 1043681, 1559691 and 1542736. © Commonwealth of Australia (Geoscience Australia) 2017. © offene Daten Österreichs DGM. Open Government Licence – Canada. Europe uses Copernicus EU-DEM funded by the EU. Mexico INEGI Continental relief 2016. Copyright 2011 Crown copyright (c) Land Information New Zealand and the Government of New Zealand. All rights reserved. Norway © Kartverket. UK © Environment Agency copyright and/or database right 2015. All rights reserved.",false);
                c.show();
            });
        } else sheet.line("Terrain download is off in Cached maps only mode.",false);
        sheet.dialog.setOnDismissListener(d->{stop();a.field.terrain=null;});
        a.field.terrain=this;
        sheet.show();update(0);
    }
    private void start() {
        if (seek.getProgress()==1000) seek.setProgress(0);
        playing=true;play.setText("Pause");
        animation=android.animation.ValueAnimator.ofInt(seek.getProgress(),1000);
        animation.setDuration(30L*(1000-seek.getProgress()));
        animation.setInterpolator(new android.view.animation.LinearInterpolator());
        animation.addUpdateListener(anim->{
            int position=(int)anim.getAnimatedValue();
            seek.setProgress(position);
            if (position>=1000) {playing=false;play.setText("Play again");}
        });
        animation.start();
    }
    void stop() {
        playing=false;
        if (animation!=null) animation.cancel();
        play.setText("Play flyover");
    }
    private void update(int value) {
        int i=route.index(value/1000.0);
        scene.cursor=i;scene.invalidate();
        String h=Double.isFinite(route.h[i])?" · "+Units.current().height(route.h[i])+" GPS":"";
        String text=Journey.duration(route.elapsed[i])+" · "+Journey.distance(route.meters[i])+h;
        caption.setText(text);
    }
    private static int[][] fetch(Elevation r) throws IOException {
        int z=Math.min(14,Math.max(0,(int)Math.floor(-Math.log(r.span)/Math.log(2))));
        int count=1<<z;
        Map<Long,Bitmap> cache=new HashMap<>();
        int[][] result=new int[N+1][N+1];
        for (int y=0;y<=N;y++) for (int x=0;x<=N;x++) {
            double u=(r.west+r.span*x/N)*count,v=Math.min(count-.000001,(r.north+r.span*y/N)*count);
            int tx=Math.floorMod((int)Math.floor(u),count),ty=(int)v;
            long key=tx*65536L+ty;
            Bitmap bmp=cache.get(key);
            if (bmp==null) {
                if (cache.size()>=4) throw new IOException();
                HttpsURLConnection c=(HttpsURLConnection)new URL("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/"+
                        z+"/"+tx+"/"+ty+".png").openConnection();
                c.setConnectTimeout(6000);c.setReadTimeout(8000);
                try (InputStream in=c.getInputStream()) {
                    bmp=BitmapFactory.decodeStream(in);
                    if (bmp==null || bmp.getWidth()!=256 || bmp.getHeight()!=256) throw new IOException();
                    cache.put(key,bmp);
                } finally {c.disconnect();}
            }
            result[y][x]=(int)Math.round(Elevation.decode(bmp.getPixel((int)((u-Math.floor(u))*256),(int)((v-ty)*256))));
        }
        return result;
    }

    private static int grid(double value) {return Math.max(0,Math.min(N,(int)Math.round(value*N)));}
    final class Landscape extends View {
        final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        int cursor;
        double angle=-.42,cos,sin;
        float start,px,py,unit;
        Landscape() {super(a);}
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked()==MotionEvent.ACTION_DOWN) {
                start=event.getX();getParent().requestDisallowInterceptTouchEvent(true);
            } else if (event.getActionMasked()==MotionEvent.ACTION_MOVE) {
                angle+=(event.getX()-start)*.012;start=event.getX();invalidate();
            } else if (event.getActionMasked()==MotionEvent.ACTION_UP) performClick();
            return true;
        }
        @Override public boolean performClick() {super.performClick();return true;}
        private void project(double x,double y,double z) {
            x-=.5;y-=.5;
            double depth=x*sin+y*cos;
            double size=unit/(1-depth*.26);
            px=(float)(getWidth()*.5+size*(x*cos-y*sin));
            py=(float)(getHeight()*.405+size*(depth*.48-(z-floor)/relief*.24));
        }
        private void stroke(Canvas c,int color,float width) {
            brush.setStyle(Paint.Style.STROKE);brush.setStrokeWidth(width);brush.setColor(color);
            c.drawPath(path,brush);
        }
        @Override protected void onDraw(Canvas c) {
            double heading=angle+cursor*1.3/route.size;
            cos=Math.cos(heading);sin=Math.sin(heading);
            unit=Math.min(getWidth()*.63f,getHeight()*.78f);
            path.rewind();
            for (int i=0;i<=N;i++) for (int k=0;k<2;k++) for (int j=0;j<=N;j++) {
                int x=k==0?i:j,y=k==0?j:i;
                project(x/(double)N,y/(double)N,heights==null?floor:heights[y][x]);
                if (j==0) path.moveTo(px,py);else path.lineTo(px,py);
            }
            stroke(c,ui.retro?0x907d49bd:0x78428ec0,ui.density*.6f);
            path.rewind();
            float cx=0,cy=0;
            for (int i=0;i<route.size;i++) {
                double z=heights!=null?heights[grid(route.y[i])][grid(route.x[i])]:
                        Double.isFinite(route.h[i])?route.h[i]:floor;
                project(route.x[i],route.y[i],z);
                if (i==0) path.moveTo(px,py);else path.lineTo(px,py);
                if (i==cursor) {cx=px;cy=py;}
            }
            stroke(c,0xff05122a,ui.dp(5));stroke(c,ui.retro?0xffff5dba:0xff54e4ff,ui.dp(2));
            brush.setStyle(Paint.Style.FILL);brush.setColor(Color.WHITE);c.drawCircle(cx,cy,ui.dp(6),brush);
            brush.setColor(0xffff8c5c);c.drawCircle(cx,cy,ui.dp(4),brush);
            brush.setTextSize(ui.dp(12));brush.setColor(0xffbadeff);
            c.drawText(heights==null?"GPS  /  3D":"MAPZEN  /  TERRAIN",ui.dp(15),ui.dp(24),brush);
            if (route.valid==0) return;
            path.rewind();
            float w=getWidth()-ui.dp(32);
            boolean connected=false;
            for (int i=0;i<route.size;i++) {
                if (!Double.isFinite(route.h[i])) {connected=false;continue;}
                float x=ui.dp(16)+i*w/(route.size-1);
                float y=(float)(getHeight()-ui.dp(19)-(route.h[i]-route.low)/Math.max(1,route.high-route.low)*ui.dp(43));
                if (connected) path.lineTo(x,y);else path.moveTo(x,y);
                connected=true;
            }
            stroke(c,0xff71edc8,ui.dp(2));
            float x=ui.dp(16)+cursor*w/(route.size-1);
            brush.setColor(Color.WHITE);c.drawLine(x,getHeight()-ui.dp(66),x,getHeight()-ui.dp(12),brush);
        }
    }
}
