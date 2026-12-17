package com.genius.drivers.ui;

import com.genius.drivers.physics.VehicleState;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;

public final class AlpineSprintTest {
    private static ByteBuffer route() throws IOException {
        File nav=new File("src/main/assets/alpine/navigation.bin");
        if (!nav.isFile()) nav=new File("app",nav.getPath());
        return ByteBuffer.wrap(Files.readAllBytes(nav.toPath())).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static VehicleState start() {
        VehicleState car=new VehicleState(4);
        car.x=4882;
        car.y=56;
        car.z=335;
        return car;
    }

    @Test public void clockWaitsForForwardMotionAndRejectsShortcuts() throws IOException {
        AlpineSprint event=new AlpineSprint(route());
        assertFalse(event.active());
        VehicleState car=start();
        event.begin();
        float distance=event.remaining();
        assertTrue(distance>18000 && distance<20000);
        for (int i=0;i<50;i++) event.step(car);
        car.vx=-5;
        event.step(car);
        assertEquals(0,event.elapsedTicks());
        assertTrue(event.guidance().x>5000);
        car.vx=1;
        event.step(car);
        assertEquals(1,event.elapsedTicks());
        car.x=4860;
        car.y=144;
        car.z=-2630;
        event.step(car);
        assertEquals(distance,event.remaining(),.01);
        assertFalse(event.finished());
        assertEquals(335,event.guidance().z,.1);
        event.cancel();
        assertFalse(event.guidance().active);
        event.begin();
        assertEquals(0,event.elapsedTicks());
        assertEquals(distance,event.remaining(),.01);
    }

    @Test public void bothLanesFinishInOrderAndResultStopsTheClock() throws IOException {
        ByteBuffer bytes=route();
        AlpineSprint event=new AlpineSprint(bytes);
        float[] path=new float[bytes.getInt(4)*3];
        bytes.position(8);
        bytes.asFloatBuffer().get(path);
        for (float lane:new float[]{-1.55f,1.55f}) {
            VehicleState car=start();
            event.begin();
            int ticks=0;
            for (int i=3;i<path.length;i+=3) {
                if (path[i]<4882 && i<path.length/2) continue;
                float dx=path[i]-path[i-3],dz=path[i+2]-path[i-1];
                float side=lane/(float)Math.hypot(dx,dz);
                // 4 m samples traversed in 16 fixed steps, also around hairpins.
                for (int sample=1;sample<=16;sample++) {
                    car.x=path[i-3]+dx*sample/16-dz*side;
                    car.z=path[i-1]+dz*sample/16+dx*side;
                    car.y=path[i+1]+.6f;
                    car.vx=dx*6.25f;
                    car.vz=dz*6.25f;
                    event.step(car);
                    ticks++;
                    if (event.finished()) break;
                }
                if (event.finished()) break;
            }
            assertTrue("Remaining metres "+event.remaining(),event.finished());
            assertEquals(0,event.remaining(),.01);
            assertEquals(4860,car.x,.5);
            assertFalse(event.guidance().active);
            for (int i=0;i<799;i++) event.step(car);
            assertEquals(ticks,event.elapsedTicks());
            event.step(car);
            assertFalse(event.active());
        }
    }
}
