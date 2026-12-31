package app.waylog.tracker;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.Rect;
import org.osmdroid.views.Projection;
import java.io.InputStream;
import org.osmdroid.mapsforge.MapsForgeTileProvider;
import org.osmdroid.mapsforge.MapsForgeTileSource;
import org.osmdroid.tileprovider.modules.IFilesystemCache;
import org.osmdroid.tileprovider.tilesource.ITileSource;
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver;

/** The imported vector file is already the offline copy: never write extra derived tiles. */
final class RegionTileProvider extends MapsForgeTileProvider {
    private MapsForgeTileSource opened;
    RegionTileProvider(Context context,MapsForgeTileSource src){
        super(new SimpleRegisterReceiver(context),src,new MemoryOnly());opened=src;
        CloseupTiles.retainParents(this);
    }
    @Override public Drawable getMapTile(long index){
        return CloseupTiles.tile(getTileSource(),index,super::getMapTile);
    }
    @Override public void rescaleCache(Projection projection,double next,double old,Rect viewport){
        if(CloseupTiles.nativeTransition(getTileSource(),next,old))
            super.rescaleCache(projection,next,old,viewport);
    }
    @Override public void detach(){
        super.detach();
        if(opened!=null){
            synchronized(opened){opened.dispose();}
            opened=null;
        }
    }
    private static final class MemoryOnly implements IFilesystemCache {
        public boolean saveFile(ITileSource s,long i,InputStream in,Long expires){return false;}
        public boolean exists(ITileSource s,long i){return false;}
        public void onDetach(){}
        public boolean remove(ITileSource s,long i){return false;}
        public Long getExpirationTimestamp(ITileSource s,long i){return null;}
        public Drawable loadTile(ITileSource s,long i){return null;}
    }
}
