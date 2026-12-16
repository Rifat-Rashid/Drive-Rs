package com.genius.drivers.rendering;

import org.junit.Test;
import static org.junit.Assert.*;

public class ShowroomTest {
    @Test public void lowOrbitKeepsOriginalFraming() {
        assertEquals(9,Showroom.orbitDistance(9,.05f,2.5f,1.19f,25,16f/9),0);
        assertEquals(9,Showroom.orbitDistance(9,.19f,4.2f,3.6f,25,16f/9),0);
    }

    @Test public void overheadClearsBothBumpersAtEveryYaw() {
        for (float radius:new float[]{2.45f,3.1f,4.2f}) {
            for (float height:new float[]{1.19f,1.75f,3.6f}) {
                float previous=9;
                for (int angle=0; angle<=90;angle++) {
                    float s=(float)Math.sin(Math.toRadians(angle)), c=(float)Math.cos(Math.toRadians(angle));
                    float distance=Showroom.orbitDistance(9,s,radius,height,25,16f/9);
                    assertTrue(distance>=9 && Math.abs(distance-previous)<1.7f);
                    previous=distance;
                    if (angle<42) continue;
                    float h=Math.max(.7f,height-.7f);
                    float near=distance-radius*c-h*s;
                    float available=near*(float)Math.tan(Math.toRadians(12.5));
                    assertTrue(available*.80f>=radius*s+h*c+.16f);
                }
            }
        }
    }
}
