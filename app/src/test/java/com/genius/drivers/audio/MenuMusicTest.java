package com.genius.drivers.audio;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class MenuMusicTest {
    private final JsonValue set=new JsonReader().parse("{first:[a,a,b],second:[c,d,d]}");
    @Test public void initialEntryOverridesBothRandomDraws() {
        Random random=new Random(10);
        for (int i=0;i<50;i++) assertEquals("c",MenuMusic.pick(set,random,0));
    }

    @Test public void repeatedClipsKeepTheirOriginalSlots() {
        for (int i=0;i<6;i++) {
            final int index=i;
            Random random=new Random() {
                @Override public boolean nextBoolean() { return index>=3; }
                @Override public int nextInt(int bound) { assertEquals(3,bound); return index%3; }
            };
            assertEquals(String.valueOf("aabcdd".charAt(i)),MenuMusic.pick(set,random,i+1));
        }
    }
}
