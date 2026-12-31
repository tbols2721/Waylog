package app.waylog.tracker;
import org.junit.Test;
import static org.junit.Assert.*;

public class MotionSurveyTest {
    @Test public void headingFrameAndManualReanchor() {
        MotionSurvey s=new MotionSurvey();
        assertFalse(s.step(0));
        assertTrue(s.start(.75,45,0));
        assertTrue(s.step(45));
        assertEquals(0,s.latest().x,1e-10);assertEquals(.75,s.latest().y,1e-10);
        assertTrue(s.step(135));
        assertEquals(.75,s.latest().x,1e-10);assertEquals(.75,s.latest().y,1e-10);
        assertTrue(s.landmark("Synthetic door"));
        assertTrue(s.anchor(8,9,-45,90));
        assertTrue(s.latest().starts);assertEquals(0,s.latest().uncertainty,0);
        assertTrue(s.step(-45));assertEquals(8.75,s.latest().x,1e-10);
        assertEquals(9,s.latest().y,1e-10);
        assertEquals("Synthetic door",s.landmarks().get(0).label);
    }
    @Test public void invalidAndMissingHeadingCannotInventAContinuousLine() {
        MotionSurvey s=new MotionSurvey();
        assertFalse(s.start(.1,0,0));assertFalse(s.start(.7,Double.NaN,0));
        assertTrue(s.start(.7,0,0));assertFalse(s.start(.7,0,0));
        assertFalse(s.step(Double.NaN));assertEquals(1,s.path().size());
        assertTrue(s.step(0));assertTrue(s.latest().starts);
        assertTrue(s.latest().uncertainty>=.7);
        assertFalse(s.anchor(Double.POSITIVE_INFINITY,4,1,0));
        assertFalse(s.landmark(" "));assertFalse(s.landmark("x".repeat(81)));
        s.clear();assertNull(s.latest());assertTrue(s.landmarks().isEmpty());assertFalse(s.step(0));
    }
    @Test public void heightIsRelativeAndNeverAnAbsoluteFloor() {
        MotionSurvey s=new MotionSurvey();assertTrue(s.start(.8,0,0));
        s.pressure(Double.NaN);assertTrue(s.step(0));assertTrue(Double.isNaN(s.latest().z));
        s.pressure(1000);assertTrue(s.step(0));assertEquals(0,s.latest().z,0);
        s.pressure(999);assertTrue(s.step(0));assertTrue(s.latest().z>0);
        s.pressure(1001);assertTrue(s.step(0));assertTrue(s.latest().z<0);
    }
    @Test public void boundedDraftCannotGrowForever() {
        MotionSurvey s=new MotionSurvey();assertTrue(s.start(.2,0,0));
        for(int i=1;i<MotionSurvey.LIMIT;i++)assertTrue(s.step(i%2==0?0:180));
        assertTrue(s.full());assertFalse(s.step(0));assertFalse(s.anchor(0,0,0,0));
        assertEquals(MotionSurvey.LIMIT,s.path().size());
    }
}
