package app.waylog.tracker;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.mapsforge.map.reader.MapFile;

/** Managed immutable files. No path or file name comes from a document provider. */
final class RegionLibrary {
    static final long RESERVE=64L<<20, MAX_BYTES=2L<<30;
    static final int LIMIT=32;
    private final File root, legacy;
    RegionLibrary(File files) { root=new File(files,"offline-regions"); legacy=new File(files,"region.map"); }
    List<File> list() {
        ArrayList<File> result=new ArrayList<>();
        if (legacy.isFile()) result.add(legacy);
        File[] files=root.listFiles(f->f.isFile() && f.getName().matches("[0-9a-f]{64}\\.map"));
        if (files!=null) { Arrays.sort(files); Collections.addAll(result,files); }
        return result;
    }
    File get(String id) {
        if ("region.map".equals(id)) return legacy.isFile()?legacy:null;
        if (id==null || !id.matches("[0-9a-f]{64}\\.map")) return null;
        File f=new File(root,id);
        return f.isFile()?f:null;
    }
    synchronized boolean remove(String id) { File f=get(id); return f!=null && f.delete(); }

    synchronized File install(InputStream input) throws IOException {
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot open region library");
        // A previous process may have died before promoting its staging file.
        File tmp = new File(root,"install.tmp");
        try {
            long budget=Math.min(MAX_BYTES,root.getUsableSpace()-RESERVE);
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            byte[] b=new byte[65536];
            try (FileOutputStream out=new FileOutputStream(tmp)) {
                long size=0;
                for(int n;(n=input.read(b))!=-1;) {
                    if(n==0) continue;
                    if((size+=n)>budget || (size%(4L<<20)<n && root.getUsableSpace()<RESERVE+n))
                        throw new IOException("Not enough space or region too large");
                    digest.update(b,0,n); out.write(b,0,n);
                }
                out.getFD().sync();
            }
            StringBuilder id=new StringBuilder();
            for(byte v:digest.digest()) id.append(String.format(Locale.ROOT,"%02x",v&255));
            File dest=new File(root,id+".map");
            if(dest.isFile()) return dest;
            if(list().size()>=LIMIT) throw new IOException("Region limit reached");
            MapFile checked=new MapFile(tmp);
            try { checked.getMapFileInfo(); } finally { checked.close(); }
            Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);
            return dest;
        } catch(NoSuchAlgorithmException e) { throw new AssertionError(e); }
        finally { Files.deleteIfExists(tmp.toPath()); }
    }
}
