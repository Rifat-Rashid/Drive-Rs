package com.genius.drivers.simulation;

import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class HuayraAeroTest {
    private final HuayraAero aero=new HuayraAero();
    private final VehicleState state=new VehicleState(4);

    private DriveCommand settle(float speed,float brake,float yaw) {
        state.wy=yaw;
        DriveCommand command=null;
        for (int i=0;i<150;i++) {
            command=new DriveCommand(4);
            aero.step(command,state,speed,brake,.01f);
        }
        return command;
    }

    @Test public void onlyDesignatedModelsReceiveMovingAero() {
        assertNull(ActiveAero.create("MazdaMX5"));
        assertTrue(ActiveAero.create("VeyronSS") instanceof ActiveWing);
        assertTrue(ActiveAero.create("PaganiHuayra") instanceof HuayraAero);
    }

    @Test public void independentInnerPanelsAndRestoringRollFollowYaw() {
        Arrays.fill(state.grounded,true);
        DriveCommand right=settle(55,0,.21f);
        assertEquals(10,aero.degrees(1)-aero.degrees(0),.01f);
        assertEquals(10,aero.degrees(3)-aero.degrees(2),.01f);
        assertTrue(right.torqueZ<0);
        DriveCommand left=settle(55,0,-.21f);
        assertEquals(10,aero.degrees(0)-aero.degrees(1),.01f);
        assertEquals(10,aero.degrees(2)-aero.degrees(3),.01f);
        assertEquals(-right.torqueZ,left.torqueZ,.01f);
        Arrays.fill(state.grounded,false);
        assertEquals(0,settle(55,0,.2f).torqueZ,.01f);
    }

    @Test public void lowSpeedAndReverseStowAndRearBrakingAddsDrag() {
        assertTrue(settle(20,1,0).forceZ<0);
        assertEquals(.31f,aero.cd(),0);
        float cruise=settle(70,0,0).forceZ;
        float rolling=aero.degrees(2);
        aero.step(new DriveCommand(4),state,70,1,.01f);
        assertTrue(aero.degrees(2)>rolling && aero.degrees(2)<35);
        DriveCommand stop=settle(70,1,0);
        assertEquals(35,aero.degrees(2),0);
        assertEquals(35,aero.degrees(3),0);
        assertTrue(stop.forceZ<cruise && stop.forceY<0 && stop.torqueX<0);
        assertTrue(settle(-40,1,0).forceZ>0);
        for (int i=0;i<4;i++) assertEquals(0,aero.degrees(i),0);
    }

    @Test public void previewResetsBeforeDrivingAndForcesTrackCarHeading() {
        aero.preview(1,1);
        assertEquals(21,aero.degrees(0),0);
        aero.preview(2,1);
        assertEquals(35,aero.degrees(3),0);
        aero.reset();
        for (int i=0;i<4;i++) assertEquals(0,aero.degrees(i),0);
        state.qw=state.qy=(float)Math.sqrt(.5);
        DriveCommand east=settle(50,0,0);
        assertTrue(east.forceX<0 && east.forceY<0);
        assertEquals(0,east.forceZ,.01f);
    }
}
