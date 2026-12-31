package app.waylog.tracker;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import org.osmdroid.tileprovider.MapTileProviderBasic;
import org.osmdroid.views.Projection;

/** Online/cached mode: the normal osmdroid cache and downloader see native indices only. */
class CloseupTileProvider extends MapTileProviderBasic {
    CloseupTileProvider(Context context) {
        super(context);
        CloseupTiles.retainParents(this);
    }

    @Override public Drawable getMapTile(long index) {
        return CloseupTiles.tile(getTileSource(), index, this::nativeTile);
    }

    Drawable nativeTile(long index) {
        return super.getMapTile(index);
    }

    @Override public void rescaleCache(Projection projection, double next, double old, Rect viewport) {
        // Do not synthesize high-zoom child cache entries while animating.
        if (CloseupTiles.nativeTransition(getTileSource(), next, old))
            super.rescaleCache(projection, next, old, viewport);
    }
}
