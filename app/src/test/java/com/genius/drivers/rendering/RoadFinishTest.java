package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL20;
import com.genius.drivers.rendering.RoadFinish.Profile;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;

import static org.junit.Assert.*;

public final class RoadFinishTest {
    @Test public void onlyLaneRibbonsCanReceiveWheelBands() {
        for (Profile profile:Profile.values()) {
            boolean lane=profile==Profile.ASPHALT || profile==Profile.COUNTRY;
            assertEquals(lane,profile.lanes>0);
        }
        assertEquals(Profile.ASPHALT,Profile.of("dotted.webp"));
        assertEquals(Profile.COUNTRY,Profile.of("secondary.webp"));
        assertTrue(Profile.COUNTRY.repairs>Profile.ASPHALT.repairs);
        assertEquals(Profile.CROSSING,Profile.of("crossing.webp"));
        assertEquals(Profile.CEMENT,Profile.of("bridge.webp"));
        assertEquals(Profile.CITY,Profile.of("city.webp"));
        assertEquals(Profile.LOOSE,Profile.of("dirt.webp"));
        assertEquals(Profile.LOOSE,Profile.of("ruts.webp"));
    }

    @Test public void decalsKeepTheirOwnLayoutAndDoNotStampMoreRepairs() {
        for (String image:new String[]{"paint","patches","pavers","runway","highway","transition"}) {
            Profile profile=Profile.of(image+".webp");
            assertEquals(Profile.DECAL,profile);
            assertEquals(0,profile.repairs,0);
            assertEquals(0,profile.lanes,0);
        }
    }

    @Test public void weatherMaskUploadsEveryMipAgainAfterContextLoss() {
        File path=new File("src/main/assets/roads/weathering.etc");
        if (!path.isFile()) path=new File("app",path.getPath());
        CityTexture mask=new CityTexture(new FileHandle(path));
        assertTrue(mask.isManaged() && mask.useMipMaps());
        GL20 old=Gdx.gl;
        int[] levels={0};
        try {
            Gdx.gl=(GL20)Proxy.newProxyInstance(GL20.class.getClassLoader(),new Class<?>[]{GL20.class},
                    (proxy,method,args)->{
                        assertEquals("glCompressedTexImage2D",method.getName());
                        int level=levels[0]++, side=1024>>level;
                        int bytes=Math.max(4,side)*Math.max(4,side);
                        assertEquals(GL20.GL_TEXTURE_2D,args[0]);
                        assertEquals(level,args[1]);
                        assertEquals(0x9278,args[2]); // RGBA8 ETC2/EAC
                        assertEquals(side,args[3]);
                        assertEquals(side,args[4]);
                        assertEquals(bytes,args[6]);
                        assertEquals(bytes,((ByteBuffer)args[7]).remaining());
                        return null;
                    });
            for (int i=0;i<2;i++) {
                levels[0]=0;
                mask.prepare();
                assertTrue(mask.isPrepared());
                mask.consumeCustomData(GL20.GL_TEXTURE_2D);
                assertFalse(mask.isPrepared());
                assertEquals(11,levels[0]);
            }
        } finally {
            Gdx.gl=old;
        }
    }
}
