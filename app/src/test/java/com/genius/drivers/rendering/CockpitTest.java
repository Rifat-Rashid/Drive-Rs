package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;

import static org.junit.Assert.*;

public final class CockpitTest {
    @Test public void seatUsesOccupantTransformAndTracksVehicleYaw() {
        Vector3 local=new Vector3(), eye=new Vector3(), direction=new Vector3(), up=new Vector3();
        JsonValue seat=new JsonReader().parse("[1,0,0,0,0,1,0,0,0,0,1,0,0.61,-0.31,-0.32,1]");
        Cockpit.seat(local,"test",1.9f,1.4f,4,.7f,seat);
        assertEquals(.399f,local.x,.001f);
        assertEquals(.517f,local.y,.001f);
        assertEquals(.132f,local.z,.001f);
        VehicleState state=new VehicleState(4);
        state.x=14;
        state.z=6;
        state.qy=state.qw=(float)Math.sqrt(.5);
        Cockpit.pose(state,new Quaternion(),local,eye,direction,up);
        assertEquals(14-.132,eye.x,.001);
        assertEquals(.517,eye.y,.001);
        assertEquals(-6+.399,eye.z,.001);
        // Positive simulation yaw turns the forward (+Z) axis towards +X.
        assertTrue(direction.x>.99f && direction.y<0);
        assertEquals(0,direction.dot(up),.0001f);
        assertEquals(1,up.len(),.0001f);
        assertEquals(1,direction.len(),.0001f);
    }

    @Test public void missingOccupantsAndCustomCarSeatPositions() {
        Vector3 local=new Vector3();
        Cockpit.seat(local,"NissanGTR",2,1.4f,4.5f,.1f,null);
        assertTrue(local.x>0 && local.y>1);
        Cockpit.seat(local,"VeyronSS",2,1.2f,4.5f,.6f,null);
        assertEquals(-.36f,local.x,.001f);
        Cockpit.seat(local,"PaganiHuayra",2,1.2f,4.5f,.6f,null);
        assertEquals(-.351f,local.x,.001f);
        assertEquals(.376f,local.y,.001f);
    }

    @Test public void dialAndGearReadingsHaveTheSameUnitsAsDrivingHud() {
        assertEquals(100,Cockpit.speed(100,false),0);
        assertEquals(160.9344f,Cockpit.speed(100,true),.001f);
        assertEquals(218,Cockpit.angle(0,10000),0);
        assertEquals(90,Cockpit.angle(5000,10000),0);
        assertEquals(-38,Cockpit.angle(11000,10000),0);
        assertEquals(90,Cockpit.angle(160,320),0);
        assertEquals(10,Cockpit.gearGlyph(-1,false));
        assertEquals(11,Cockpit.gearGlyph(0,false));
        assertEquals(7,Cockpit.gearGlyph(7,false));
        assertEquals(12,Cockpit.gearGlyph(7,true));
        assertEquals(480,new CockpitDesign("VeyronSS",-.36f,1.2f,true).limit);
        assertEquals(200,new CockpitDesign("MazdaMX5",-.31f,1.27f,false).limit);
    }

    @Test public void wheelFollowsAckermannPairAndStopsAtVisualLock() {
        assertEquals(0,Cockpit.steering(0,0),0);
        assertEquals(-110,Cockpit.steering(8,12),0);
        assertEquals(110,Cockpit.steering(-12,-8),0);
        assertEquals(405,Cockpit.steering(-45,-42),0);
        assertEquals(-405,Cockpit.steering(42,45),0);
    }

    @Test public void meshBatchesHaveFiniteAttributesAndValidIndicesForEachStyle() {
        // The test exercises glyph layout with synthetic metrics and needs no Android context.
        JsonValue face=new JsonReader().parse("{cap:50,glyphs:[]}");
        for (int i=32;i<128;i++) face.get("glyphs").addChild(new JsonReader().parse(
                "["+i+",16,16,27,50,3,50,33]"));
        for (CockpitDesign style:new CockpitDesign[]{
                new CockpitDesign("MazdaMX5",-.3f,1.3f,true),
                new CockpitDesign("S15",.4f,1.3f,false),
                new CockpitDesign("TeslaSemiTruck",0,3.82f,false),
                new CockpitDesign("PaganiHuayra",-.35f,1.2f,true)}) {
            CabinMesh cabin=style.dashboard(face);
            checkMesh(cabin);
            checkMesh(style.wheel());
            checkMesh(style.needle());
            int glyphs=0;
            for (int i=11;i<cabin.points.size;i+=CabinMesh.STRIDE) {
                if (cabin.points.items[i]>=CabinMesh.LCD) glyphs++;
            }
            assertEquals(4*(3*10+13),glyphs);
        }
    }

    private static void checkMesh(CabinMesh mesh) {
        assertEquals(0,mesh.points.size%CabinMesh.STRIDE);
        assertTrue(mesh.count()>0 && mesh.count()<65536);
        assertEquals(0,mesh.indices.size%3);
        for (int i=0;i<mesh.points.size;i++) assertTrue(Float.isFinite(mesh.points.items[i]));
        for (int i=0;i<mesh.indices.size;i++) assertTrue((mesh.indices.items[i]&65535)<mesh.count());
    }
}
