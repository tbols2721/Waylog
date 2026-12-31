package app.waylog.tracker;
import org.junit.Test;
import static org.junit.Assert.*;
public class SmartGateTest {
    @Test public void stationaryDriftAndFalseSpeedNeverStart() {
        SmartGate g=new SmartGate();
        assertFalse(g.accept(4,30,8,40,1000));
        assertFalse(g.accept(35,30,34,2,31000));
        assertFalse(g.accept(5000,30,8,10,61000));
        assertFalse(g.accept(100,300,8,10,361000));
    }
    @Test public void entersMovingThenRestsThenCanStartAnotherTrip() {
        SmartGate g=new SmartGate();
        assertTrue(g.accept(75,30,8,2,1000));
        assertTrue(g.accept(1,5,8,0,6000));
        assertTrue(g.accept(1,5,8,0,125999));
        assertFalse(g.accept(1,5,8,0,126000));
        assertTrue(g.accept(41,30,8,2,156000));
        g.reset();
        assertFalse(g.moving);
    }
    @Test public void invalidEvidenceCancelsContinuity() {
        SmartGate g=new SmartGate();
        assertTrue(g.accept(40,30,8,2,1000));
        assertFalse(g.accept(50,5,Double.NaN,10,6000));
        assertFalse(g.accept(0,5,1,0,11000));
    }
}
