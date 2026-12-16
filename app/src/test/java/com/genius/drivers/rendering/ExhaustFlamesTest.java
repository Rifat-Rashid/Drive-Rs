package com.genius.drivers.rendering;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExhaustFlamesTest {
    private final ExhaustFlames.Pulse p=new ExhaustFlames.Pulse();

    @Test public void speedLoadAndShiftsControlTheTwoPlumes() {
        for (int i=0;i<100;i++) p.step(.01f,32,6400,1,2,false);
        assertEquals(0,p.glow+p.flare,0);
        for (int i=0;i<100;i++) p.step(.01f,68,5700,1,4,false);
        assertTrue(p.glow>.9f);
        assertEquals(0,p.flare,0);
        p.step(.01f,69,5700,1,4,true);
        assertEquals(1,p.flare,.001f);
        for (int i=0;i<50;i++) p.step(.01f,71,4900,1,5,false);
        assertEquals(0,p.flare,0);
        p.step(.01f,71,4800,0,5,false);
        assertTrue(p.flare>.6f);
        for (int i=0;i<50;i++) p.step(.01f,66,4200,0,5,false);
        assertEquals(0,p.glow+p.flare,0);
        p.reset();
        p.step(.01f,-45,6000,1,-1,false);
        assertEquals(0,p.glow+p.flare,0);
    }
}
