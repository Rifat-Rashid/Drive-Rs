package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.OrthographicCamera;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public final class PropVisibilityTest {
    private final OrthographicCamera camera=new OrthographicCamera();

    @Test public void identicalSelectionsCanReuseGpuDataUntilAPropMovesOrExpires() {
        camera.far=100;
        float[] data=new float[9*34];
        for (int i=0;i<34;i++) data[i*9]=i<16?1000:i;
        PropVisibility props=new PropVisibility(data);
        assertEquals(18,props.select(camera,null));
        assertTrue(props.changed);
        assertEquals(18,props.select(camera,null));
        assertFalse(props.changed);
        data[16*9+5]=.5f;
        props.moved(16);
        assertEquals(18,props.select(camera,null));
        assertTrue(props.changed);
        assertEquals(.5f,props.packed[5],0);
        data[0]=100;
        props.moved(0);
        assertEquals(19,props.select(camera,null));
        assertEquals(100,props.packed[0],0);
        data[0]=Float.POSITIVE_INFINITY;
        props.moved(0);
        assertEquals(18,props.select(camera,null));
        assertEquals(16,props.packed[0],0);
        camera.position.x=-500;
        assertEquals(0,props.select(camera,null));
        camera.position.x=0;
        assertEquals(18,props.select(camera,null));
        assertTrue(props.changed);
    }

    @Test public void blockRejectionPreservesSourceOrderForBothCameraDirections() {
        Random random=new Random(17);
        float[] data=new float[9*717];
        for (int i=0;i<data.length;i+=9) {
            data[i]=random.nextFloat()*80-40;
            data[i+1]=random.nextFloat()*20;
            data[i+2]=i*.5f-1500;
            data[i+8]=i;
        }
        PropVisibility props=new PropVisibility(data);
        for (int n=0;n<128;n++) {
            int sign=n%2==0 ? 1 : -1;
            camera.far=sign==1?610:245;
            camera.position.z=random.nextFloat()*3000-1500;
            camera.frustum.planes[0].set(0,0,sign,-sign*camera.position.z);
            int actual=props.select(camera,null);
            int k=0;
            for (int i=0;i<data.length;i+=9) {
                float x=data[i],y=data[i+1],z=-data[i+2];
                if (camera.position.dst2(x,y,z)>camera.far*camera.far ||
                        !camera.frustum.sphereInFrustum(x,y,z,10)) continue;
                for (int j=0;j<9;j++) assertEquals(data[i+j],props.packed[k++],0);
            }
            assertEquals(k,actual*9);
        }
    }
}
