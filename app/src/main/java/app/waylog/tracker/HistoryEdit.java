package app.waylog.tracker;

import android.content.ContentValues;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

/** The preview and commit are checked against a stable local SQLite snapshot.
 * Only confirmed imports own rows, and only until another import shares them. */
final class HistoryEdit {
    record ImportPreview(long lastId,long revision,int added,int duplicates) {}
    record ImportResult(long batch,int added) {}
    record Batch(long id,String format,long created,int added,int undoable) {}
    record DeletePreview(TimeRange range,Long session,Long batch,long ceiling,long revision,long count) {}
    private static final String SAME="time_ms=? AND latitude=? AND longitude=?";
    private static String[] key(ExternalImport.Point p) {
        return new String[]{Long.toString(p.time()),Double.toString(p.lat()),Double.toString(p.lon())};
    }
    static ImportPreview preview(TrackStore store,ExternalImport.Parsed parsed) {
        SQLiteDatabase db=store.getWritableDatabase();
        db.beginTransactionNonExclusive();
        try {
            int duplicates=parsed.duplicateRows(),added=0;
            try(SQLiteStatement exists=db.compileStatement("SELECT EXISTS(SELECT 1 FROM fixes WHERE "+SAME+")")){
                for(ExternalImport.Point p:parsed.points()) {
                    bind(exists,p);
                    if(exists.simpleQueryForLong()!=0)duplicates++;
                    else added++;
                }
            }
            ImportPreview result=new ImportPreview(store.lastId(),store.deletionVersion(),added,duplicates);
            db.setTransactionSuccessful();
            return result;
        } finally {db.endTransaction();}
    }
    static ImportResult merge(TrackStore store,ExternalImport.Parsed parsed,ImportPreview expected) throws IOException {
        SQLiteDatabase db=store.getWritableDatabase();
        String fingerprint=fingerprint(parsed);
        db.beginTransactionNonExclusive();long batch=0;int added=0,duplicates=parsed.duplicateRows();
        try {
            if(store.lastId()!=expected.lastId || store.deletionVersion()!=expected.revision) throw changed();
            ContentValues meta=new ContentValues();
            meta.put("format",parsed.format().name());meta.put("added",0);meta.put("created",System.currentTimeMillis());meta.put("fingerprint",fingerprint);
            batch=db.insertOrThrow("import_batches",null,meta);
            try (SQLiteStatement share=db.compileStatement("UPDATE fixes SET import_batch=NULL WHERE import_batch IS NOT NULL AND "+SAME+
                    " AND import_batch NOT IN (SELECT id FROM import_batches WHERE fingerprint=?)");
                 SQLiteStatement exists=db.compileStatement("SELECT EXISTS(SELECT 1 FROM fixes WHERE "+SAME+")")) {
                ExternalImport.Point prev=null;boolean gap=false;
                for(ExternalImport.Point p:parsed.points()) {
                    bind(exists,p);
                    if (exists.simpleQueryForLong()!=0) {
                        bind(share,p);share.bindString(4,fingerprint);share.executeUpdateDelete();duplicates++;gap=true;prev=p;continue;
                    }
                    ContentValues v=new ContentValues();
                    long delta=prev==null?0:p.time()-prev.time();
                    int interval=p.interval()==null?(int)Math.max(1,Math.min(300,Math.round(delta/1000.0))):p.interval();
                    v.put("session",p.session());v.put("time_ms",p.time());v.put("latitude",p.lat());v.put("longitude",p.lon());
                    v.put("offset_seconds",p.offset());v.put("interval_s",interval);
                    v.put("break_before",p.split()||gap||prev==null||p.session()!=prev.session()||
                            (p.interval()==null&&delta>300000)?1:0);
                    if(p.altitude()!=null)v.put("altitude_m",p.altitude());
                    if(p.accuracy()!=null)v.put("accuracy_m",p.accuracy());
                    if(p.speed()!=null)v.put("speed_mps",p.speed());
                    if(p.bearing()!=null)v.put("bearing_deg",p.bearing());
                    v.put("import_batch",batch);
                    db.insertOrThrow("fixes",null,v);added++;gap=false;prev=p;
                }
            }
            if(added!=expected.added||duplicates!=expected.duplicates) throw changed();
            if(added==0) db.delete("import_batches","id=?",new String[]{Long.toString(batch)});
            else {meta.clear();meta.put("added",added);db.update("import_batches",meta,"id=?",new String[]{Long.toString(batch)});}
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        store.historyChanged(); // also track changes in exclusive ownership
        return new ImportResult(added==0?0:batch,added);
    }
    private static String fingerprint(ExternalImport.Parsed parsed) throws IOException {
        try {
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            hash.update((parsed.format().name()+":"+parsed.duplicateRows()+"\n").getBytes(StandardCharsets.UTF_8));
            for(ExternalImport.Point p:parsed.points())hash.update((p.toString()+"\n").getBytes(StandardCharsets.UTF_8));
            return android.util.Base64.encodeToString(hash.digest(),android.util.Base64.NO_WRAP);
        }catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}
    }
    private static void bind(SQLiteStatement stmt,ExternalImport.Point p) {
        stmt.bindLong(1,p.time());stmt.bindDouble(2,p.lat());stmt.bindDouble(3,p.lon());
    }
    private static IOException changed(){return new IOException("History changed; preview again");}

    static List<Batch> batches(TrackStore store) {
        ArrayList<Batch> result=new ArrayList<>();
        try(Cursor c=store.getReadableDatabase().rawQuery(
                "SELECT b.id,b.format,b.created,b.added,count(f.id) FROM import_batches b " +
                "LEFT JOIN fixes f ON f.import_batch=b.id GROUP BY b.id ORDER BY b.id DESC LIMIT 100",null)) {
            while(c.moveToNext())result.add(new Batch(c.getLong(0),c.getString(1),c.getLong(2),c.getInt(3),c.getInt(4)));
        }
        return result;
    }
    static DeletePreview previewDelete(TrackStore store,TimeRange range,Long session,Long batch) {
        SQLiteDatabase db=store.getWritableDatabase();
        db.beginTransactionNonExclusive();
        try {
            DeletePreview p=new DeletePreview(range,session,batch,store.lastId(),store.deletionVersion(),0);
            long count=DatabaseUtils.longForQuery(db,"SELECT count(*) FROM fixes WHERE "+where(p),args(p));
            db.setTransactionSuccessful();
            return new DeletePreview(range,session,batch,p.ceiling,p.revision,count);
        } finally {db.endTransaction();}
    }
    private static String where(DeletePreview p) {
        return "id<=?"+(p.range==null?"":" AND time_ms>=? AND time_ms<?")+
                (p.session==null?"":" AND session=?")+(p.batch==null?"":" AND import_batch=?");
    }
    private static String[] args(DeletePreview p) {
        ArrayList<String> values=new ArrayList<>();
        values.add(Long.toString(p.ceiling));
        if(p.range!=null){values.add(Long.toString(p.range.start));values.add(Long.toString(p.range.end));}
        if(p.session!=null)values.add(Long.toString(p.session));
        if(p.batch!=null)values.add(Long.toString(p.batch));
        return values.toArray(new String[0]);
    }
    private static final Pattern META=Pattern.compile("^(?:trip\\.|journal\\.trip\\.|join\\.trip\\.|split\\.)(-?[0-9]+)\\.([0-9]+)(?:\\..+)?$");
    private record Anchor(String key,long session,long time) {}
    private static List<Anchor> metadata(SQLiteDatabase db,DeletePreview p,SharedPreferences preferences) {
        ArrayList<Anchor> matches=new ArrayList<>();
        if(preferences==null)return matches;
        for(String key:preferences.getAll().keySet()){
            Matcher m=META.matcher(key);
            if(!m.matches())continue;
            try{
                long session=Long.parseLong(m.group(1)),time=Long.parseLong(m.group(2));
                ArrayList<String> values=new ArrayList<>(java.util.Arrays.asList(args(p)));
                values.add(Long.toString(session));values.add(Long.toString(time));
                if(DatabaseUtils.longForQuery(db,"SELECT EXISTS(SELECT 1 FROM fixes WHERE "+where(p)+" AND session=? AND time_ms=?)",
                        values.toArray(new String[0]))!=0)matches.add(new Anchor(key,session,time));
            }catch(NumberFormatException ignored){}
        }
        return matches;
    }
    static boolean drainMetadataSafely(TrackStore store,SharedPreferences prefs){
        try{return drainMetadata(store,prefs);}catch(RuntimeException failure){return false;}
    }
    static boolean drainMetadata(TrackStore store,SharedPreferences prefs) {
        SQLiteDatabase db=store.getWritableDatabase();
        db.beginTransactionNonExclusive();
        try(Cursor c=db.rawQuery("SELECT key FROM pending_history_metadata",null)){
            SharedPreferences.Editor edit=prefs.edit();boolean any=false;
            while(c.moveToNext()){edit.remove(c.getString(0));any=true;}
            if(any&&!edit.commit())return false;
            if(any)db.delete("pending_history_metadata",null,null);
            db.setTransactionSuccessful();return true;
        }finally{db.endTransaction();}
    }
    static long delete(TrackStore store,DeletePreview p) throws IOException {return delete(store,p,null);}
    static long delete(TrackStore store,DeletePreview p,SharedPreferences prefs) throws IOException {
        SQLiteDatabase db=store.getWritableDatabase();long count;
        db.beginTransactionNonExclusive();
        try {
            if(store.lastId()!=p.ceiling||store.deletionVersion()!=p.revision)throw changed();
            count=DatabaseUtils.longForQuery(db,"SELECT count(*) FROM fixes WHERE "+where(p),args(p));
            if(count!=p.count)throw changed();
            List<Anchor> anchors=metadata(db,p,prefs);
            // Keep the first fix after a deleted range disconnected so no
            // artificial segment bridges missing history. No other rows are deleted.
            if(p.range!=null) {
                try(Cursor c=db.rawQuery("SELECT DISTINCT session FROM fixes WHERE "+where(p),args(p))) {
                    while(c.moveToNext()){
                        db.execSQL("UPDATE fixes SET break_before=1 WHERE id=(SELECT id FROM fixes " +
                                "WHERE session=? AND time_ms>=? ORDER BY time_ms,id LIMIT 1)",
                                new Object[]{c.getLong(0),p.range.end});
                    }
                }
            } else if (p.batch!=null) {
                // One ordered pass over affected sessions, rather than a
                // correlated scan for every removed fix in a long batch.
                ArrayList<Long> breaks=new ArrayList<>();
                boolean gap=false,first=true;long session=0;
                try(Cursor c=db.rawQuery("SELECT id,session,import_batch FROM fixes WHERE session IN "+
                        "(SELECT DISTINCT session FROM fixes WHERE import_batch=? AND id<=?) ORDER BY session,time_ms,id",
                        new String[]{Long.toString(p.batch),Long.toString(p.ceiling)})){
                    while(c.moveToNext()){
                        long id=c.getLong(0),s=c.getLong(1);
                        if(first||s!=session){first=false;session=s;gap=false;}
                        if(!c.isNull(2)&&c.getLong(2)==p.batch&&id<=p.ceiling)gap=true;
                        else if(gap){breaks.add(id);gap=false;}
                    }
                }
                try(SQLiteStatement mark=db.compileStatement("UPDATE fixes SET break_before=1 WHERE id=?")){
                    for(long id:breaks){mark.bindLong(1,id);mark.executeUpdateDelete();}
                }
            }
            if(db.delete("fixes",where(p),args(p))!=count)throw changed();
            for(Anchor anchor:anchors){
                if(DatabaseUtils.longForQuery(db,"SELECT EXISTS(SELECT 1 FROM fixes WHERE session=? AND time_ms=?)",
                        new String[]{Long.toString(anchor.session),Long.toString(anchor.time)})==0){
                    ContentValues row=new ContentValues();row.put("key",anchor.key);
                    db.insertWithOnConflict("pending_history_metadata",null,row,SQLiteDatabase.CONFLICT_IGNORE);
                }
            }
            if(p.batch!=null)db.delete("import_batches","id=?",new String[]{Long.toString(p.batch)});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
        if(count>0)store.historyChanged();
        return count;
    }
}
