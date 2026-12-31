package app.waylog.tracker;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static app.waylog.tracker.Track.Fix;

/** One opt-in reference, separate from tracking history, exports and Android Auto Backup. */
final class ReferenceFile {
    final File file;
    ReferenceFile(File noBackupDir){file=new File(noBackupDir,"reference-route-v1.bin");}
    static List<Fix> points(List<double[]> xy) throws IOException {
        if(xy==null || xy.size()<2 || xy.size()>ReferenceRoute.MAX)throw new IOException("Invalid route size");
        var out=new ArrayList<Fix>(xy.size());
        for(var p:xy){
            if(p.length!=2 || !(Math.abs(p[0])<=90 && Math.abs(p[1])<=180))throw new IOException("Invalid route");
            var f=new Fix(0,0,0,p[0],p[1],Float.NaN);
            f.connected=!out.isEmpty(); out.add(f);
        }
        return out;
    }
    void save(List<Fix> route) throws IOException {
        if(route.size()<2||route.size()>ReferenceRoute.MAX) throw new IOException();
        File tmp=File.createTempFile("reference-", ".part",file.getParentFile());
        try{
            try(var fos=new FileOutputStream(tmp);var data=new DataOutputStream(new BufferedOutputStream(fos))){
                data.writeInt(route.size());
                for(Fix f:route){data.writeDouble(f.lat);data.writeDouble(f.lon);}
                data.flush();fos.getFD().sync();
            }
            Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {Files.deleteIfExists(tmp.toPath());}
    }
    List<Fix> read() throws IOException {
        try(var data=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            int n=data.readInt();
            if(n<2||n>ReferenceRoute.MAX || file.length()!=4L+16L*n)throw new IOException();
            var xy=new ArrayList<double[]>(n);
            for(int i=0;i<n;i++)xy.add(new double[]{data.readDouble(),data.readDouble()});
            return points(xy);
        }
    }
}
