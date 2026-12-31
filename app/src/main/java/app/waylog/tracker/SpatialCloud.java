package app.waylog.tracker;

import java.io.IOException;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Collections;

/** Bounded, local-metre geometry only. No camera pixels, timestamps or geographic fields. */
final class SpatialCloud {
    static final int MAX_POINTS = 30_000, MAX_PIXELS_PER_FRAME = 3_600, MIN_CONFIDENCE = 128;
    static final float MAX_COORDINATE = 20f, VOXEL_M = .05f;
    record Point(float x, float y, float z, int confidence) {}
    private final List<Point> points = new ArrayList<>();
    private final HashSet<Long> occupied = new HashSet<>();
    private long lastTimestamp = Long.MIN_VALUE;

    int size() { return points.size(); }
    boolean full() { return size() >= MAX_POINTS; }
    List<Point> snapshot() { return Collections.unmodifiableList(new ArrayList<>(points)); }

    /** Raw D16 (little endian) is axial depth, not radial range. GPU-native intrinsics scale to depth size.
     *  Transform the camera-space point (+X right, +Y up, -Z forward) into the local anchor basis.
     *  Strictly fresh frames only; confidence is paired by dimensions and time at the call site. */
    int addFrame(long frameTime, long depthTime, long confidenceTime, int w, int h,
            ByteBuffer depth, int depthRow, int depthPixel, ByteBuffer confidence, int confRow, int confPixel,
            float fx, float fy, float cx, float cy, int textureW, int textureH, float[] m) {
        if (frameTime <= 0 || frameTime != depthTime || depthTime != confidenceTime || depthTime <= lastTimestamp || full()) return 0;
        if (w <= 0 || h <= 0 || w > 4096 || h > 4096 || textureW <= 0 || textureH <= 0 ||
                !Float.isFinite(fx) || !Float.isFinite(fy) || !Float.isFinite(cx) || !Float.isFinite(cy) || fx <= 0 || fy <= 0 || m.length != 16 ||
                !fits(depth, w, h, depthRow, depthPixel, 2) || !fits(confidence, w, h, confRow, confPixel, 1)) return 0;
        for (float value : m) if (!Float.isFinite(value)) return 0;
        fx *= (float) w / textureW; fy *= (float) h / textureH;
        cx *= (float) w / textureW; cy *= (float) h / textureH;
        if (!(fx > 0 && fy > 0 && Float.isFinite(fx) && Float.isFinite(fy))) return 0;
        lastTimestamp = depthTime;
        int stride = Math.max(1, (int)Math.ceil(Math.sqrt((double)w*h / MAX_PIXELS_PER_FRAME)));
        int before = size(), samples = 0;
        for (int v = stride/2; v < h && !full(); v += stride) {
            for (int u = stride/2; u < w && !full(); u += stride) {
                if (++samples > MAX_PIXELS_PER_FRAME) return size()-before;
                int di = depth.position() + v*depthRow + u*depthPixel;
                int ci = confidence.position() + v*confRow + u*confPixel;
                int c = confidence.get(ci) & 255;
                int mm = (depth.get(di)&255) | ((depth.get(di+1)&255)<<8);
                if (c < MIN_CONFIDENCE || mm < 250 || mm > 6000) continue;
                float d = mm / 1000f, x = (u-cx)*d/fx, y = -(v-cy)*d/fy, z = -d;
                float a = m[0]*x+m[4]*y+m[8]*z+m[12];
                float b = m[1]*x+m[5]*y+m[9]*z+m[13];
                float e = m[2]*x+m[6]*y+m[10]*z+m[14];
                if (!bounded(a) || !bounded(b) || !bounded(e)) continue;
                long key = voxel(a) | (voxel(b)<<10) | (voxel(e)<<20);
                if (occupied.add(key)) points.add(new Point(a,b,e,c));
            }
        }
        return size()-before;
    }
    private static boolean fits(ByteBuffer b, int w, int h, int row, int pixel, int bytes) {
        return row > 0 && pixel >= bytes && (long)(w-1)*pixel + bytes <= row &&
                (long)(h-1)*row + (long)(w-1)*pixel + bytes <= b.remaining();
    }
    private static boolean bounded(float v) { return Float.isFinite(v) && Math.abs(v) <= MAX_COORDINATE; }
    private static long voxel(float v) { return (long)Math.floor((v+MAX_COORDINATE)/VOXEL_M); }

    static void writePly(Writer out, List<Point> data) throws IOException {
        if (data.isEmpty() || data.size()>MAX_POINTS) throw new IOException("No valid point cloud");
        for (Point p : data) if (!bounded(p.x)||!bounded(p.y)||!bounded(p.z)||p.confidence<MIN_CONFIDENCE||p.confidence>255)
            throw new IOException("Invalid point");
        out.write("ply\nformat ascii 1.0\ncomment Waylog Spatial beta; local coordinates in metres\nelement vertex " + data.size() +
                "\nproperty float x\nproperty float y\nproperty float z\nproperty uchar confidence\nend_header\n");
        for (Point p : data) out.write(p.x+" "+p.y+" "+p.z+" "+p.confidence+"\n");
        out.flush();
    }
}
