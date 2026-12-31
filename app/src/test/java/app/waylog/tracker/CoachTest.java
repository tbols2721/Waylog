package app.waylog.tracker;

import org.junit.Test;
import static org.junit.Assert.*;

public class CoachTest {
    private Track.Fix fix(int i,double meters){
        return new Track.Fix(i,1,1_000_000+i*5000L,0,meters/111195.0,4,Float.NaN,5);
    }
    @Test public void progressIsOptInAndDoesNotRepeatCrossings() {
        ProgressMilestones p=new ProgressMilestones();
        assertNull(p.accept(fix(0,0),0,0,0));
        assertNull(p.accept(fix(1,50),5000,0,0));
        p.reset();
        assertNull(p.accept(fix(0,0),0,1,100));
        assertNull(p.accept(fix(1,60),5000,1,100));
        assertNotNull(p.accept(fix(2,120),10000,1,100));
        assertNull(p.accept(fix(3,130),15000,1,100));
        p.pause();
        assertNull(p.accept(fix(4,5000),20000,1,100));
        assertNull(p.accept(fix(5,5010),25000,1,100));
        p.reset();assertNull(p.accept(fix(0,0),0,1,100));
    }
    @Test public void monotonicTimeAndPrivacyGapsNeverBackfill() {
        ProgressMilestones p=new ProgressMilestones();
        for(int i=0;i<12;i++) assertNull(p.accept(fix(i,i),i*5000L,1,0));
        assertNotNull(p.accept(fix(12,12),60000,1,0));
        p.pause();
        assertNull(p.accept(fix(13,20),900000,1,0));
        Track.Fix privateExit=fix(14,40);privateExit.breakBefore=true;
        assertNull(p.accept(privateExit,905000,1,0));
        p.reset();assertNull(p.accept(fix(0,0),900000,1,0));
    }
    @Test public void heartRateSupportsBothWidthsAndRejectsMalformedOrNoContact() {
        assertEquals(72,FitnessPackets.heart(new byte[]{0,72}));
        assertEquals(200,FitnessPackets.heart(new byte[]{1,(byte)200,0}));
        assertEquals(90,FitnessPackets.heart(new byte[]{6,90}));
        assertEquals(-1,FitnessPackets.heart(new byte[]{4,90}));
        assertEquals(-1,FitnessPackets.heart(new byte[]{1,82}));
        assertEquals(-1,FitnessPackets.heart(new byte[]{0,0}));
        assertEquals(-1,FitnessPackets.heart(null));
        assertEquals(-1,FitnessPackets.heart(new byte[]{16,80,1}));
        assertEquals(-1,FitnessPackets.heart(new byte[]{8,80}));
        assertEquals(80,FitnessPackets.heart(new byte[]{16,80,1,0}));
        assertEquals(80,FitnessPackets.heart(new byte[]{8,80,1,0}));
    }
    private byte[] csc(long wheel,int wt,int crank,int ct) {
        return new byte[]{3,(byte)wheel,(byte)(wheel>>8),(byte)(wheel>>16),(byte)(wheel>>24),
                (byte)wt,(byte)(wt>>8),(byte)crank,(byte)(crank>>8),(byte)ct,(byte)(ct>>8)};
    }
    @Test public void cyclingHandlesWrapAndNeedsFirstSampleAndWheelSize() {
        FitnessPackets.Cycling f=new FitnessPackets.Cycling();
        assertFalse(f.accept(new byte[]{3,0},2.1));
        assertTrue(f.accept(csc(0xffffffffL,65000,65535,65000),2.1));
        assertTrue(Double.isNaN(f.speed));assertTrue(Double.isNaN(f.cadence));
        assertTrue(f.accept(csc(0,488,0,488),2.1));
        assertTrue(f.wheelUpdated);assertTrue(f.crankUpdated);
        assertEquals(2.1,f.speed,.001);assertEquals(60,f.cadence,.001);
        assertTrue(f.accept(csc(0,488,0,488),2.1));
        assertFalse(f.wheelUpdated);assertFalse(f.crankUpdated);
        assertTrue(f.accept(csc(1,1512,1,1512),Double.NaN));
        assertTrue(Double.isNaN(f.speed));assertEquals(60,f.cadence,.001);
        assertTrue(f.accept(csc(1000,2536,1000,2536),2.1));
        assertTrue(Double.isNaN(f.speed));assertTrue(Double.isNaN(f.cadence));
    }
}
