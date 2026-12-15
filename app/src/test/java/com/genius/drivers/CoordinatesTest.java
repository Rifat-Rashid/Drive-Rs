package com.genius.drivers;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.rendering.Coordinates;
import org.junit.Test;
import static org.junit.Assert.*;

public final class CoordinatesTest {
    @Test public void reflectionCommutesWithBodyRotation() {
        Vector3 axis = new Vector3(1,2,-3).nor();
        for (int i=-180;i<=180;i+=5) {
            Quaternion q = new Quaternion(axis, i);
            Vector3 v = new Vector3(-1, 3, 5);
            Vector3 before = q.transform(v.cpy());
            Vector3 after = Coordinates.rotation(new Quaternion(),q.x,q.y,q.z,q.w)
                    .transform(Coordinates.vector(new Vector3(),v.x,v.y,v.z));
            assertTrue(after.epsilonEquals(before.x,before.y,-before.z,1e-5f));
        }
    }

    @Test public void clockwiseToCounterClockwisePreservesNormal() {
        Vector3 a = Coordinates.vector(new Vector3(),1,0,0);
        Vector3 b = Coordinates.vector(new Vector3(),0,0,1);
        assertEquals(Vector3.Y,a.crs(b));
        float[] packed = {1,2,3,0,0,1,.5f,.5f,0};
        Coordinates.vertex(packed,0);
        assertArrayEquals(new float[]{1,2,-3,0,0,-1,.5f,.5f,0},packed,0);
        float[] t = {0,0,-1,1};
        Coordinates.tangent(t,0);
        assertArrayEquals(new float[]{0,0,1,-1},t,0);
    }
}
