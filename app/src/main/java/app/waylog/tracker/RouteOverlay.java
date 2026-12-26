package app.waylog.tracker;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;

import org.osmdroid.util.GeoPoint;
import org.osmdroid.util.TileSystem;
import org.osmdroid.views.MapView;
import org.osmdroid.views.Projection;
import org.osmdroid.views.overlay.Overlay;

import java.util.function.IntConsumer;

final class RouteOverlay extends Overlay {
    private static final int BLUE = 0xff1866e5;
    private static final int INK = 0xff102e35;
    private final float dp;
    private final IntConsumer select;
    private final Runnable stopFollowing;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path();
    private final RectF labelRect = new RectF();
    private Track track = new Track();
    private int selected = -1;
    private String label;
    private float[] xs = new float[0], ys = new float[0];
    private long left, top;
    private double world;
    String mode="Route";
    java.util.function.BiConsumer<Double,Double> longPress;
    private final Path[] speeds={new Path(),new Path(),new Path()};
    private static final int[] COLORS={0xff06885a,BLUE,0xffe45c0b};
    private int lastCount;
    private final java.util.HashMap<Integer,Long> dwell=new java.util.HashMap<>();
    private int columns;
    private long peak;
    @Override public boolean onLongPress(MotionEvent event,MapView map) {
        org.osmdroid.api.IGeoPoint p=map.getProjection().fromPixels((int)event.getX(),(int)event.getY());
        longPress.accept(p.getLatitude(),p.getLongitude());
        return true;
    }

    RouteOverlay(float density, IntConsumer select, Runnable stopFollowing) {
        this.dp = density;
        this.select = select;
        this.stopFollowing = stopFollowing;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(14 * dp);
    }

    @Override public boolean onDown(MotionEvent event, MapView map) {
        stopFollowing.run();
        return false;
    }

    void display(Track data, int index, String time) {
        if (track!=data || lastCount!=data.fixes.size() || data.count!=lastCount) world=0;
        lastCount=data.fixes.size();
        track = data;
        selected = index;
        label = time;
    }

    void fit(MapView map) {
        if (track.count == 0 || map.getWidth() == 0 || map.getHeight() == 0) return;
        double xSpan = Math.max(1e-8, track.maxX - track.minX);
        double ySpan = Math.max(1e-8, track.maxY - track.minY);
        double scale = Math.min(Math.max(map.getWidth() - 128 * dp, map.getWidth() * .5) / xSpan,
                Math.max(map.getHeight() - 174 * dp, map.getHeight() * .48) / ySpan);
        double zoom = Math.log(scale / TileSystem.getTileSize()) / Math.log(2);
        double x = (track.minX + track.maxX) * 0.5;
        double lon = (x - Math.floor(x)) * 360 - 180;
        double lat = Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - track.maxY - track.minY))));
        map.getController().setZoom(Math.min(17, zoom));
        map.getController().setCenter(new GeoPoint(lat, lon));
    }

    private void project(Projection p) {
        double size = p.getWorldMapSize();
        long x0 = p.getMercatorXFromPixel(0), y0 = p.getMercatorYFromPixel(0);
        if (world == size && left == x0 && top == y0) return;
        world = size;
        left = x0;
        top = y0;
        int n = track.fixes.size();
        if (xs.length < n) {
            xs = new float[n + 512];
            ys = new float[n + 512];
        }
        line.rewind();
        for (Path path:speeds) path.rewind();
        dwell.clear();
        float cell=20*dp;
        columns=1+(int)(p.getWidth()/cell);
        peak=1;
        float drawnX = 0, drawnY = 0;
        for (int i = 0; i < n; i++) {
            Track.Fix fix = track.fixes.get(i);
            double rawX = fix.x * world - x0;
            float x = xs[i] = (float) (rawX - world * Math.rint((rawX - p.getWidth() * .5) / world));
            float y = ys[i] = (float) (fix.y * world - y0);
            if (hasLine(i)) {
                Track.Fix before=track.fixes.get(i-1);
                long elapsed=fix.time-before.time;
                double speed=Float.isNaN(fix.speed)?0:fix.speed*3.6;
                Path path=speeds[speed<9?0:speed<27?1:2];
                path.moveTo(xs[i-1],ys[i-1]);
                path.lineTo(x,y);
                if (x>=0 && y>=0 && x<p.getWidth() && y<p.getHeight()) {
                    int key=(int)(y/cell)*columns+(int)(x/cell);
                    long total=dwell.getOrDefault(key,0L)+elapsed;
                    dwell.put(key,total);
                    peak=Math.max(peak,total);
                }
            }
            if (!hasLine(i)) {
                line.moveTo(x, y);
            } else if (Math.abs(drawnX - x) + Math.abs(drawnY - y) >= 1 ||
                    i == n - 1 || !track.fixes.get(i + 1).connected) {
                line.lineTo(x, y);
            } else continue;
            drawnX = x;
            drawnY = y;
        }
    }

    private boolean hasLine(int i) {
        return i > 0 && track.fixes.get(i).connected && Math.abs(xs[i] - xs[i - 1]) <= world * .5;
    }

    @Override public void draw(Canvas canvas, Projection p) {
        int n = track.fixes.size();
        if (n == 0) return;
        project(p);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(7.5f * dp);
        paint.setColor(0xeeffffff);
        canvas.drawPath(line, paint);
        paint.setStrokeWidth(4.5f * dp);
        if ("Speed".equals(mode)) {
            for (int k=0;k<speeds.length;k++) {
                paint.setColor(COLORS[k]);
                canvas.drawPath(speeds[k],paint);
            }
        } else if ("Time heatmap".equals(mode)) {
            paint.setStyle(Paint.Style.FILL);
            for (java.util.Map.Entry<Integer,Long> entry:dwell.entrySet()) {
                float x=(entry.getKey()%columns+.5f)*20*dp;
                float y=(entry.getKey()/columns+.5f)*20*dp;
                float strength=(float)Math.sqrt((double)entry.getValue()/peak);
                int color=Color.HSVToColor(205,new float[]{190*(1-strength),.98f,.96f});
                float radius=(21+strength*16)*dp;
                paint.setShader(new android.graphics.RadialGradient(x,y,radius,color,color&0xffffff,android.graphics.Shader.TileMode.CLAMP));
                canvas.drawCircle(x,y,radius,paint);
            }
            paint.setShader(null);
        } else {
            paint.setColor(BLUE);
            canvas.drawPath(line, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < n; i++) {
            if (!track.fixes.get(i).connected && i < n - 1) {
                circle(canvas, i, 7, Color.WHITE);
                circle(canvas, i, 5.5f, INK);
                circle(canvas, i, 2.5f, Color.WHITE);
            } else if (i < n - 1 && !track.fixes.get(i + 1).connected) {
                circle(canvas, i, 6, Color.WHITE);
                circle(canvas, i, 4.5f, BLUE);
            }
        }
        circle(canvas, n - 1, 18, 0x321866e5);
        circle(canvas, n - 1, 10, Color.WHITE);
        circle(canvas, n - 1, 7, BLUE);
        if (selected >= 0 && selected < n) {
            circle(canvas, selected, 15, 0x42102e35);
            circle(canvas, selected, 10, INK);
            circle(canvas, selected, 7.5f, Color.WHITE);
            circle(canvas, selected, 5.5f, 0xffffaa39);
            float x = xs[selected], y = ys[selected];
            if (x < 0 || x > p.getWidth() || y < 0 || y > p.getHeight()) return;
            float w = paint.measureText(label) / 2 + 12 * dp;
            x = Math.max(w + dp * 6, Math.min(p.getWidth() - w - dp * 6, x));
            y += y < 112 * dp ? 34 * dp : -34 * dp;
            labelRect.set(x - w, y - 16 * dp, x + w, y + 16 * dp);
            paint.setColor(INK);
            canvas.drawRoundRect(labelRect, dp * 10, dp * 10, paint);
            paint.setColor(Color.WHITE);
            canvas.drawText(label, x, y - (paint.descent() + paint.ascent()) / 2, paint);
        }
    }

    private void circle(Canvas canvas, int i, float radius, int color) {
        paint.setColor(color);
        canvas.drawCircle(xs[i], ys[i], radius * dp, paint);
    }

    @Override public boolean onSingleTapConfirmed(MotionEvent event, MapView map) {
        project(map.getProjection());
        double x = event.getX(), y = event.getY();
        double best = 26 * dp * 26 * dp;
        int match = -1;
        for (int i = 0; i < track.fixes.size(); i++) {
            int start = hasLine(i) ? i - 1 : i;
            double distance = Track.distanceSquared(x, y, xs[start], ys[start], xs[i], ys[i]);
            if (distance <= best) {
                best = distance;
                // Report a measured location and timestamp, never an interpolated time.
                match = Math.hypot(xs[start] - x, ys[start] - y) <
                        Math.hypot(xs[i] - x, ys[i] - y) ? start : i;
            }
        }
        select.accept(match);
        return true;
    }
}
