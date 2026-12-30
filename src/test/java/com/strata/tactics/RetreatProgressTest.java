package com.strata.tactics;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RetreatProgressTest {
    @Test void noRepeatedRouteChurnDuringAStall() {
        var p=new RetreatProgress();
        for (int i=0;i<60;i++) assertFalse(p.stalled(i,i%2,0,0));
        for (int i=60;i<140;i++) assertTrue(p.stalled(i,0,0,0));
        assertTrue(p.firstReport());
        assertFalse(p.firstReport());
        assertFalse(p.stalled(140,0,0,0));
        assertTrue(p.stalled(200,0,0,0));
        assertFalse(p.stalled(201,0,3,0));
        p.reset();
        assertTrue(p.firstReport());
    }
}
