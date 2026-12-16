package com.genius.drivers;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import static org.junit.Assert.*;

public final class FrameRateTest {
    @Test public void onlyChangeRequestsAreAppliedAndInvalidPreferencesUseSixty() {
        ArrayList<Integer> requests=new ArrayList<>();
        FrameRate rate=new FrameRate(true,requests::add);
        for (int fps:new int[]{0,60,120,120,90,60}) rate.select(fps);
        assertEquals(Arrays.asList(60,120,60),requests);
        assertEquals(60,rate.target());
    }

    @Test public void savedHighTargetCannotForceUnsupportedMode() {
        ArrayList<Integer> requests=new ArrayList<>();
        FrameRate rate=new FrameRate(false,requests::add);
        rate.select(120);
        assertEquals(60,rate.target());
        assertEquals(Arrays.asList(60),requests);
    }
}
