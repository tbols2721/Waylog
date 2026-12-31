package app.waylog.tracker;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import org.osmdroid.tileprovider.MapTileProviderBase;
import org.osmdroid.tileprovider.ReusableBitmapDrawable;
import org.osmdroid.tileprovider.tilesource.ITileSource;
import org.osmdroid.util.MapTileArea;
import org.osmdroid.util.MapTileAreaZoomComputer;
import org.osmdroid.util.MapTileIndex;

import java.util.function.LongFunction;

/** Three extra display levels crop native parent tiles, never fetch child tiles. */
final class CloseupTiles {
    static final int EXTRA = 3;

    private CloseupTiles() {}

    static int nativeMax(ITileSource source) {
        // Keep the existing street/vector renderer limit of 19 and the imagery
        // service's declared limit of 14. A renderer may advertise less.
        return Math.min(19, source.getMaximumZoomLevel());
    }

    static void retainParents(MapTileProviderBase provider) {
        // TilesOverlay normally protects the visible display-level tiles.
        // Protect their ancestors too: they're the only stored/drawn bitmaps
        // above the native limit. No derived child images are persisted.
        provider.getTileCache().getProtectedTileComputers().add((area, reuse) -> {
            int delta = nativeMax(provider.getTileSource()) - area.getZoom();
            if (area.size() == 0 || delta >= 0 || delta < -EXTRA)
                return (reuse == null ? new MapTileArea() : reuse).reset();
            return new MapTileAreaZoomComputer(delta).computeFromSource(area, reuse);
        });
    }

    static boolean nativeTransition(ITileSource source, double next, double old) {
        int cap = nativeMax(source);
        return Math.floor(next) <= cap && Math.floor(old) <= cap;
    }

    static Drawable tile(ITileSource source, long index, LongFunction<Drawable> nativeTile) {
        int cap = nativeMax(source);
        int zoom = MapTileIndex.getZoom(index);
        if (zoom <= cap) return nativeTile.apply(index);
        int levels = zoom - cap;
        if (levels > EXTRA) return null;
        int factor = 1 << levels;
        int x = MapTileIndex.getX(index), y = MapTileIndex.getY(index);
        long parent = MapTileIndex.getTileIndex(cap, x >> levels, y >> levels);
        Drawable original = nativeTile.apply(parent);
        if (original == null) return null;
        return new Child(original, factor, x & (factor - 1), y & (factor - 1));
    }

    /** A short-lived view into the parent's pixels; no upscaled bitmap allocation. */
    private static final class Child extends Drawable {
        private final Drawable parent;
        private final int factor, column, row;
        private int alpha = 255;
        private ColorFilter filter;

        Child(Drawable parent, int factor, int column, int row) {
            this.parent = parent;
            this.factor = factor;
            this.column = column;
            this.row = row;
        }

        @Override public void draw(Canvas canvas) {
            ReusableBitmapDrawable reusable = parent instanceof ReusableBitmapDrawable
                    ? (ReusableBitmapDrawable) parent : null;
            // Match osmdroid's own TilesOverlay bitmap lifetime protocol.
            if (reusable != null) reusable.beginUsingDrawable();
            try {
                if (reusable != null && !reusable.isBitmapValid()) return;
                Rect b = getBounds();
                Rect previous = new Rect(parent.getBounds());
                ColorFilter previousFilter = parent.getColorFilter();
                int previousAlpha = parent.getAlpha();
                int save = canvas.save();
                try {
                    canvas.clipRect(b);
                    canvas.translate(b.left - column * b.width(), b.top - row * b.height());
                    parent.setBounds(0, 0, b.width() * factor, b.height() * factor);
                    parent.setColorFilter(filter);
                    parent.setAlpha(alpha);
                    parent.draw(canvas);
                } finally {
                    parent.setBounds(previous);
                    parent.setColorFilter(previousFilter);
                    parent.setAlpha(previousAlpha);
                    canvas.restoreToCount(save);
                }
            } finally {
                if (reusable != null) reusable.finishUsingDrawable();
            }
        }

        @Override public void setAlpha(int value) { alpha = value; }
        @Override public void setColorFilter(ColorFilter value) { filter = value; }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
