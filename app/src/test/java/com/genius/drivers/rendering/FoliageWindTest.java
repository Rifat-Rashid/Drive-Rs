package com.genius.drivers.rendering;

import org.junit.Test;
import static org.junit.Assert.*;

public class FoliageWindTest {
    @Test public void onlyKnownTreeCardsHandOffToCloseGeometry() {
        for (String texture:new String[]{"510d4709b1165ba67eca.png","c5764a2d8420d1e1f57c.png",
                "b150308b2f61faaa70fc.png","2af67adca81c34887e54.png",
                "6de89708779b84a634dc.png","79111c60ce70eba21f65.png"}) {
            int mode=FoliageWind.mode(texture)|17;
            assertTrue(FoliageWind.isCard(mode));
            assertEquals(0,mode & (FoliageWind.NEAR | FoliageWind.FAR));
        }
        assertFalse(FoliageWind.isCard(FoliageWind.LEAVES|FoliageWind.NEAR));
        assertFalse(FoliageWind.isCard(FoliageWind.GRASS|17));
        assertFalse(FoliageWind.isCard(FoliageWind.CYPRESS));
        assertEquals(0,FoliageWind.mode("fence.png"));
    }

    @Test public void weatherStrengthensGustsAndAttenuatesShafts() {
        float clear=SunShafts.transmission(.1f,0,0);
        float cloud=SunShafts.transmission(.8f,.4f,0);
        float wet=SunShafts.transmission(.8f,.4f,.8f);
        assertTrue(clear>cloud && cloud>wet && wet>0);
        assertEquals(0,SunShafts.transmission(1,1,1),0);
        assertTrue(FoliageWind.strength(1,1)>FoliageWind.strength(0,0));
    }
}
