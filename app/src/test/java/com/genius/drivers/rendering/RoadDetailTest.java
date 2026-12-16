package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.JsonReader;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class RoadDetailTest {
    private static final String INDEX = "{"
            + "\"lane.png\":{image:surface.webp,glossScale:0.5,normalScale:1.25},"
            + "\"lane_2.png\":{image:surface.webp,glossScale:0.5,normalScale:1.25},"
            + "\"line.png\":{image:surface.webp,glossScale:0,normalScale:0.65},"
            + "\"exit.png\":{image:other.webp,glossScale:0,normalScale:0.65}}";

    private static final class Recorder implements RoadDetail.Output {
        int unit, switches, binds, updates;
        String image;
        float gloss, normal;
        boolean fail, disposed;

        @Override public void active(int unit) {
            switches++;
            this.unit = unit;
        }

        @Override public void bind(String path) {
            assertEquals(13, unit);
            if (fail) throw new IllegalStateException("Texture load failed");
            binds++;
            image = path;
        }

        @Override public void parameters(ShaderProgram shader, float gloss, float normal) {
            assertEquals(0, unit);
            updates++;
            this.gloss = gloss;
            this.normal = normal;
        }

        @Override public void dispose() { disposed = true; }
    }

    private final Recorder output = new Recorder();
    private final RoadDetail detail = new RoadDetail(new JsonReader().parse(INDEX), output);

    @Test public void onlyExactAlbedoNamesBindAndMissesLeaveTheReservedUnitAlone() {
        assertFalse(detail.bind("", null));
        assertFalse(detail.bind("lane", null));
        assertFalse(detail.bind("Lane.png", null));
        assertFalse(detail.bind("surface.webp", null));
        assertEquals(0, output.switches);
        assertTrue(detail.bind("lane.png", null));
        assertEquals("local/road-detail/surface.webp", output.image);
        assertEquals(.5f, output.gloss, 0);
        assertEquals(1.25f, output.normal, 0);
        assertFalse(detail.bind("shoulder.png", null));
        assertTrue(detail.bind("lane.png", null));
        assertEquals(1, output.binds);
        assertEquals(1, output.updates);
        assertEquals(2, output.switches);
        assertEquals(0, output.unit);
    }

    @Test public void sharedImageAndSharedParametersAreCachedIndependently() {
        assertTrue(detail.bind("lane.png", null));
        assertTrue(detail.bind("lane_2.png", null));
        assertEquals(1, output.binds);
        assertEquals(1, output.updates);
        assertTrue(detail.bind("line.png", null));
        assertEquals(1, output.binds);
        assertEquals(2, output.updates);
        assertEquals(0f, output.gloss, 0);
        assertEquals(.65f, output.normal, 0);
        assertTrue(detail.bind("exit.png", null));
        assertEquals("local/road-detail/other.webp", output.image);
        assertEquals(2, output.binds);
        assertEquals(2, output.updates);
        assertEquals(0, output.unit);
    }

    @Test public void newPassRebindsBothInputsAndDisposalEndsLookup() {
        detail.bind("lane.png", null);
        detail.beginFrame();
        assertEquals(1, output.binds);
        detail.bind("lane.png", null);
        assertEquals(2, output.binds);
        assertEquals(2, output.updates);
        detail.dispose();
        assertTrue(output.disposed);
        assertFalse(detail.bind("lane.png", null));
        assertEquals(2, output.binds);
    }

    @Test public void failedUploadRestoresUnitAndInvalidatesThePreviousBinding() {
        detail.bind("lane.png", null);
        output.fail = true;
        assertThrows(IllegalStateException.class, () -> detail.bind("exit.png", null));
        assertEquals(0, output.unit);
        output.fail = false;
        assertTrue(detail.bind("lane.png", null));
        assertEquals(2, output.binds);
        assertEquals(2, output.updates);
    }

    @Test public void rejectsDuplicateKeysAndNonlocalImagesBeforeAnyUpload() {
        for (String invalid : new String[]{"[]", INDEX.replace("lane_2.png", "lane.png"),
                INDEX.replace("surface.webp", "\"../surface.webp\""),
                INDEX.replace("surface.webp", "surface.png")}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new RoadDetail(new JsonReader().parse(invalid), output));
        }
        assertEquals(0, output.switches);
    }
}
