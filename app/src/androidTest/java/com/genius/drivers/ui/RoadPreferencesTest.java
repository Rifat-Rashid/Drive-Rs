package com.genius.drivers.ui;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.backends.android.AndroidPreferences;
import com.genius.drivers.rendering.RoadSettings;
import com.genius.drivers.rendering.LandscapeSettings;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class RoadPreferencesTest {
    @Test public void roadChoicesSurviveClosingOptionsAndSwitchingGraphics() {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name="road-options-test-"+UUID.randomUUID();
        try {
            AndroidPreferences stored=new AndroidPreferences(context.getSharedPreferences(name,Context.MODE_PRIVATE));
            RoadSettings settings=new RoadSettings();
            OptionsMenu first=new OptionsMenu(null,null,null,stored,false,settings);
            assertFalse(first.enhancedGraphics());
            first.touch(861,424,1280,720); // Enhanced
            assertTrue(first.enhancedGraphics());
            first.touch(414,64,1280,720);
            first.touch(690,220,1280,720); // Lower detail
            first.touch(690,288,1280,720); // Disable weathering
            first.touch(782,424,1280,720); // Local reflections
            first.touch(690,492,1280,720); // Dry grip
            first.touch(640,645,1280,720); // Back
            first.touch(805,64,1280,720);  // Scenery
            first.touch(690,220,1280,720); // Original terrain
            first.touch(782,288,1280,720); // Medium grass
            first.touch(690,424,1280,720); // Wind off
            first.touch(640,645,1280,720);
            first.touch(711,424,1280,720); // Legacy
            assertFalse(first.enhancedGraphics());
            assertTrue(first.touch(640,645,1280,720));
            first.dispose();
            // Wait for pending platform preference writes and check a fresh menu.
            assertTrue(context.getSharedPreferences(name,Context.MODE_PRIVATE).edit().commit());
            RoadSettings loaded=new RoadSettings();
            LandscapeSettings countryside=new LandscapeSettings();
            OptionsMenu second=new OptionsMenu(null,null,null,
                    new AndroidPreferences(context.getSharedPreferences(name,Context.MODE_PRIVATE)),false,loaded,countryside);
            assertFalse(second.enhancedGraphics());
            second.touch(861,424,1280,720);
            assertTrue(second.enhancedGraphics());
            assertTrue(loaded.enabled && loaded.visibleWetness);
            assertFalse(loaded.detail);
            assertFalse(loaded.wear);
            assertFalse(loaded.wetGrip);
            assertEquals(RoadSettings.LOCAL,loaded.reflections);
            assertTrue(countryside.enabled && countryside.trees && countryside.interaction);
            assertFalse(countryside.terrain);
            assertFalse(countryside.wind);
            assertEquals(LandscapeSettings.MEDIUM,countryside.grass);
            second.dispose();
        } finally {
            context.deleteSharedPreferences(name);
        }
    }
}
