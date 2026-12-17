package com.genius.drivers.rendering;

import com.badlogic.gdx.utils.JsonReader;
import com.genius.drivers.rendering.SurfacePrograms.Pass;
import org.junit.Test;

import static org.junit.Assert.*;

public final class SurfaceProgramsTest {
    @Test public void freshOrChangedUniformsAreSentEvenWhenZero() {
        SurfacePrograms.Value slot=new SurfacePrograms.Value();
        assertTrue(slot.changed(0,0,0,0,0));
        assertFalse(slot.changed(0,0,0,0,0));
        assertTrue(slot.changed(0,0,0,0,.125f));
        assertTrue(slot.changed(0,0,0,0,Math.nextUp(.125f)));
        slot.valid=false;
        assertTrue(slot.changed(0,0,0,0,Math.nextUp(.125f)));
        assertTrue(slot.changed(1<<29,0,0,0,0));
        assertTrue(slot.changed((1<<29)+1,0,0,0,0));
        assertFalse(slot.changed((1<<29)+1,0,0,0,0));
    }

    @Test public void definesFollowVersionAndLeaveSharedEquationsIntact() {
        String version="#version 300 es\r\n";
        String body="precision highp float;\nvoid main() {}\n";
        String original=version+body;
        assertSame(original,SurfacePrograms.specialize(original,Pass.GENERAL));
        for (Pass pass:Pass.values()) if (pass!=Pass.GENERAL)
            assertEquals(version+"#define OUTDOOR\n#define "+pass.name()+"\n"+body,
                    SurfacePrograms.specialize(original,pass));
    }

    @Test public void mixedOpaqueBatchesPreserveGlassAndOriginalOrder() {
        WorldDrawList.Pass queue=new WorldDrawList.Pass();
        Geometry.Part road=new Geometry.Part(), glass=new Geometry.Part();
        glass.flags=2;
        queue.add(road,new WorldRange());
        assertEquals(Pass.ROADS,SurfacePrograms.world(0,queue));
        queue.add(glass,new WorldRange());
        queue.add(road,new WorldRange());
        assertEquals(Pass.GENERAL,SurfacePrograms.world(0,queue));
        assertSame(road,queue.get(0).part);
        assertSame(glass,queue.get(1).part);
        assertSame(road,queue.get(2).part);
        queue.clear();
        queue.add(road,new WorldRange());
        assertEquals(Pass.ROADS,SurfacePrograms.world(0,queue));
    }

    @Test public void layeredGroundAndCutoutMaterialsStayDistinct() {
        WorldDrawList.Pass queue=new WorldDrawList.Pass();
        Geometry.Part part=new Geometry.Part();
        queue.add(part,new WorldRange());
        part.flags=1;
        assertEquals(Pass.VEGETATION,SurfacePrograms.world(2,queue));
        part.terrain=new TerrainMaterial(new JsonReader().parse(
                "{x:0,z:0,base:ground,mask:weights,layers:[one,two,three,four],scale:[1,1,1,1]}"));
        assertEquals(Pass.GENERAL,SurfacePrograms.world(2,queue));
        part.flags=0;
        assertEquals(Pass.TERRAIN,SurfacePrograms.world(1,queue));
        assertEquals(Pass.GENERAL,SurfacePrograms.world(0,queue));
    }
}
