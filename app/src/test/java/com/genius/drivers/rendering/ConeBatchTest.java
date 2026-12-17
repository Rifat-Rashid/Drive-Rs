package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public final class ConeBatchTest {
    private final OrthographicCamera camera=new OrthographicCamera();
    private final ConeBatch batch=new ConeBatch();

    @Test public void sameFrustumScaleAndHandednessAsAnIndividualDraw() {
        camera.frustum.planes[0].set(0,0,-1,0);
        float[] group={1,2,-3,0,0,0,1,1, 4,5,-3,.5f,-.5f,.5f,.5f,2};
        assertEquals(group.length,batch.collect(camera,group,0));
        assertEquals(1,batch.count);
        Matrix4 expected=new Matrix4().set(new Vector3(4,5,3),new Quaternion(-.5f,.5f,.5f,.5f)).scale(2,2,2);
        assertArrayEquals(expected.val,Arrays.copyOf(batch.transforms,16),0);
    }

    @Test public void groupsShareSpaceAndFullBatchesResumeAtTheNextPose() {
        float[] poses=new float[8*19];
        for (int i=0;i<poses.length;i+=8) {
            poses[i]=i/8;
            poses[i+6]=poses[i+7]=1;
        }
        assertEquals(poses.length,batch.collect(camera,poses,0));
        int next=batch.collect(camera,poses,0);
        assertEquals(13*8,next);
        assertEquals(ConeBatch.CAPACITY,batch.count);
        for (int i=0;i<batch.count;i++) assertEquals(i%19,batch.transforms[16*i+12],0);
        batch.count=0;
        assertEquals(poses.length,batch.collect(camera,poses,next));
        assertEquals(6,batch.count);
        for (int i=0;i<batch.count;i++) assertEquals(i+13,batch.transforms[16*i+12],0);
    }
}
