package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.JsonReader;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.ActiveWing;
import com.genius.drivers.simulation.HuayraAero;
import com.genius.drivers.simulation.LaFerrariAero;
import org.junit.Test;
import static org.junit.Assert.*;

public final class VehiclePoseTest {
    private static VehicleConfig config(int count) {
        StringBuilder wheels=new StringBuilder();
        for (int i=0;i<count;i++) {
            if (i>0) wheels.append(',');
            wheels.append("{position:[").append(i%2==0?-1:1).append(",0.2,").append(1-i/2)
                    .append("],travel:0.16,target:0.25,radius:0.3,mass:20,spring:10000,damper:100,")
                    .append("damping:1,appPoint:0,forward:[1,1,1,1,1],sideways:[1,1,1,1,1]}");
        }
        return VehicleConfig.read(new JsonReader().parse(
                "{physics:{mass:1000,com:[0,0,0],drag:0,angularDrag:0,wheels:["+wheels+"]}}"));
    }

    private static Geometry.Part part(int mount,int flags) {
        Geometry.Part part=new Geometry.Part();
        part.mount=mount;
        part.flags=flags;
        part.pivot.set(.93f,.31f,-1.09f);
        return part;
    }

    private final VehicleConfig config=config(6);
    private final VehicleState state=new VehicleState(6);
    private final DriveCommand command=new DriveCommand(config);
    private final VehiclePose pose=new VehiclePose(config);
    private final int[] mounts={0,1,0,3,2,5,4};

    @Test public void passesReuseSteeringAndSpinWithoutMovingTheFixedHub() {
        Geometry.Part rim=part(1,0), hub=part(1,8192), tire=part(1,1024);
        state.x=10;
        state.z=31;
        state.qy=.6f;
        state.qw=.8f;
        state.spinRadians[1]=1.8f;
        state.jounce[1]=.04f;
        command.steerDegrees[1]=17;
        pose.begin(1,state,command,null);
        Matrix4 body=new Matrix4().set(new Vector3(10,0,-31),new Quaternion(0,-.6f,0,.8f));
        Matrix4 fixed=body.cpy().translate(.93f,.2f-.16f*.75f+.04f,-1.09f).rotate(Vector3.Y,-17);
        Matrix4 spinning=fixed.cpy().rotateRad(Vector3.X,-1.8f);
        Matrix4 wheel=pose.model(rim,mounts);
        Matrix4 upright=pose.model(hub,mounts);
        // Changed inputs expose accidental recomputation during another pass.
        state.x=30;
        state.jounce[1]=.09f;
        state.spinRadians[1]=.2f;
        command.steerDegrees[1]=-11;
        for (int pass=1;pass<7;pass++) {
            pose.begin(1,state,command,null);
            assertSame(pose.body,pose.model(part(0,2),mounts));
            assertSame(wheel,pose.model(tire,mounts));
            assertSame(upright,pose.model(hub,mounts));
            assertArrayEquals(body.val,pose.body.val,0);
            assertArrayEquals(fixed.val,upright.val,0);
            assertArrayEquals(spinning.val,wheel.val,0);
        }
        pose.begin(2,state,command,null);
        fixed.set(body).setTranslation(30,0,-31).translate(.93f,.2f-.16f*.75f+.09f,-1.09f).rotate(Vector3.Y,11);
        assertArrayEquals(fixed.val,pose.model(hub,mounts).val,0);
        assertArrayEquals(fixed.rotateRad(Vector3.X,-.2f).val,pose.model(tire,mounts).val,0);
    }

    @Test public void sharedMeshAndSkippedFramesKeepActorsIndependent() {
        VehiclePose other=new VehiclePose(config);
        VehicleState traffic=new VehicleState(6);
        Geometry.Part wheel=part(1,0);
        traffic.x=91;
        other.begin(1,traffic,command,null);
        Matrix4 original=other.model(wheel,mounts).cpy();
        pose.begin(1,state,command,null);
        assertNotSame(pose.model(wheel,mounts),other.model(wheel,mounts));
        assertArrayEquals(original.val,other.model(wheel,mounts).val,0);
        traffic.x=120;
        other.begin(9,traffic,command,null);
        assertEquals(120.93f,other.model(wheel,mounts).val[Matrix4.M03],.00001f);
        assertEquals(.93f,pose.model(wheel,mounts).val[Matrix4.M03],0);
    }

    @Test public void replacementWheelsRespectShowroomAnchorsAndSeparateRightMeshes() {
        float[] anchor={.92f,.22f,-1.1f};
        command.steerDegrees[5]=-5;
        state.spinRadians[5]=1.2f;
        pose.begin(1,state,command,null);
        Matrix4 wheel=pose.replacement(5,anchor,true,true);
        Matrix4 parked=new Matrix4().translate(.92f,.22f,1.1f).rotate(Vector3.Y,180);
        assertArrayEquals(parked.val,wheel.val,0);
        pose.begin(2,state,command,null);
        Matrix4 moving=new Matrix4().translate(1,.2f-.16f*.75f,1).rotate(Vector3.Y,5).rotateRad(Vector3.X,-1.2f);
        assertArrayEquals(moving.val,pose.replacement(5,anchor,false,false).val,0);
        pose.begin(3,state,command,null);
        Matrix4 mirrored=moving.rotate(Vector3.Y,180);
        for (int pass=0;pass<4;pass++)
            assertArrayEquals(mirrored.val,pose.replacement(5,anchor,false,true).val,0);
    }

    @Test public void panelSlotsTrackEachAeroTypeAndResetBetweenFrames() {
        ActiveWing wing=new ActiveWing();
        wing.preview(2,1);
        pose.begin(1,state,command,wing);
        Matrix4 strut=new Matrix4().translate(0,.27f,.27f*(.07f/.27f));
        assertArrayEquals(strut.val,pose.model(part(0,65536),mounts).val,0);
        Matrix4 raised=strut.translate(0,.30f,1.94f).rotate(Vector3.X,-55).translate(0,-.30f,-1.94f);
        Matrix4 spoiler=new Matrix4().translate(0,.2f+.035f*.27f/.27f,2.136f)
                .rotate(Vector3.X,-27).translate(0,-.2f,-2.136f);
        assertArrayEquals(spoiler.val,pose.model(part(0,32768),mounts).val,0);
        Matrix4 panel=pose.model(part(0,16384),mounts);
        wing.reset();
        assertSame(panel,pose.model(part(0,16384|2),mounts));
        assertArrayEquals(raised.val,panel.val,0);

        LaFerrariAero lift=new LaFerrariAero();
        lift.preview(2,1);
        pose.begin(2,state,command,lift);
        assertArrayEquals(new Matrix4().translate(0,.08f,.025f).val,pose.model(part(0,16384),mounts).val,0);
        HuayraAero flaps=new HuayraAero();
        flaps.preview(1,1);
        pose.begin(3,state,command,flaps);
        for (int i=0;i<4;i++) {
            float y=i<2?-.13f:.215f, z=i<2?-2.245f:1.845f;
            Matrix4 expected=new Matrix4().translate(0,y,z).rotate(Vector3.X,i<2?-21:-23).translate(0,-y,-z);
            assertArrayEquals(expected.val,pose.model(part(0,1<<(17+i)),mounts).val,0);
        }
        pose.begin(4,state,command,null);
        assertSame(pose.body,pose.model(part(0,16384),mounts));
    }
}
