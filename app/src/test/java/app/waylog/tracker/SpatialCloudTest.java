package app.waylog.tracker;

import org.junit.Test;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.util.Arrays;
import static org.junit.Assert.*;

public class SpatialCloudTest {
    private static float[] identity(){return new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1};}
    private static int frame(SpatialCloud cloud,long frame,long depthTime,long confidenceTime,ByteBuffer depth,ByteBuffer confidence,float[] pose){
        return cloud.addFrame(frame,depthTime,confidenceTime,2,2,depth,6,2,confidence,3,1,4,4,2,2,4,4,pose);
    }
    private static ByteBuffer depth(){return ByteBuffer.wrap(new byte[]{(byte)0xe8,3,(byte)0xd0,7,0,0,(byte)0xe8,3,0,0,0,0});}
    private static ByteBuffer confidence(){return ByteBuffer.wrap(new byte[]{(byte)255,127,0,(byte)200,(byte)255,0});}
    @Test public void gpuIntrinsicsScaledAndPoseTransformedWithRawByteStrides() throws Exception {
        SpatialCloud cloud=new SpatialCloud();float[] m=identity();m[12]=3;m[13]=2;m[14]=-1;
        assertEquals(2,frame(cloud,100,100,100,depth(),confidence(),m));
        SpatialCloud.Point p=cloud.snapshot().get(0);
        assertEquals(2.5f,p.x(),.00001);assertEquals(2.5f,p.y(),.00001);assertEquals(-2,p.z(),.00001);assertEquals(255,p.confidence());
        p=cloud.snapshot().get(1);assertEquals(2.5f,p.x(),.00001);assertEquals(2,p.y(),.00001);assertEquals(-2,p.z(),.00001);
        StringWriter file=new StringWriter();SpatialCloud.writePly(file,cloud.snapshot());String ply=file.toString();
        assertTrue(ply.startsWith("ply\nformat ascii 1.0\n"));assertTrue(ply.contains("element vertex 2\n"));assertTrue(ply.endsWith("2.5 2.0 -2.0 200\n"));
        assertFalse(ply.contains("latitude"));assertFalse(ply.contains("timestamp"));
    }
    @Test public void staleUnpairedInvalidAndDuplicateFramesCannotInventGeometry(){
        SpatialCloud c=new SpatialCloud();float[] m=identity();
        assertEquals(0,frame(c,100,99,99,depth(),confidence(),m));assertEquals(0,frame(c,100,100,99,depth(),confidence(),m));
        assertEquals(0,frame(c,100,100,100,ByteBuffer.allocate(2),confidence(),m));
        assertEquals(2,frame(c,100,100,100,depth(),confidence(),m));assertEquals(0,frame(c,100,100,100,depth(),confidence(),m));
        assertEquals(0,frame(c,101,101,101,depth(),confidence(),m));
        m[12]=100;assertEquals(0,frame(c,102,102,102,depth(),confidence(),m));m[12]=Float.NaN;
        assertEquals(0,frame(c,103,103,103,depth(),confidence(),m));assertEquals(2,c.size());
    }
    @Test public void pointLimitAndExportValidation(){
        SpatialCloud c=new SpatialCloud();int width=100,height=100;
        ByteBuffer depth=ByteBuffer.allocate(width*height*2),confidence=ByteBuffer.allocate(width*height);
        for(int i=0;i<width*height;i++){depth.put((byte)0xd0).put((byte)7);confidence.put((byte)255);}depth.flip();confidence.flip();
        for(int i=1;i<=80&&!c.full();i++){
            float[] m=identity();m[14]=i*.07f;
            int n=c.addFrame(i,i,i,width,height,depth,width*2,2,confidence,width,1,50,50,50,50,width,height,m);
            assertTrue(n<=SpatialCloud.MAX_PIXELS_PER_FRAME);
        }
        assertTrue(c.full());assertEquals(SpatialCloud.MAX_POINTS,c.size());
        try{SpatialCloud.writePly(new StringWriter(),Arrays.asList(new SpatialCloud.Point(Float.NaN,0,0,255)));fail();}catch(java.io.IOException expected){}
    }
}
