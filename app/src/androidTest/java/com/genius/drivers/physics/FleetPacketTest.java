package com.genius.drivers.physics;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.badlogic.gdx.utils.JsonReader;
import java.util.StringJoiner;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

/** Exercise the real Java/PhysX boundary without requiring the optional driving pack. */
@RunWith(AndroidJUnit4.class)
public final class FleetPacketTest {
    private static VehicleConfig model(int... axleZ) {
        StringJoiner wheels = new StringJoiner(",");
        for (int z : axleZ) for (float x : new float[]{-.75f, .75f}) {
            wheels.add("{position:[" + x + ",-0.3," + z + "],radius:0.31,travel:0.25,target:0.5,"
                    + "spring:50000,damper:2200,appPoint:0,mass:20,damping:0.25,"
                    + "forward:[0.4,1,0.8,0.5,1],sideways:[0.2,1,0.5,0.75,1]}");
        }
        return VehicleConfig.read(new JsonReader().parse("{physics:{mass:1400,com:[0,-0.38,0],"
                + "drag:0,angularDrag:0,wheels:[" + wheels + "],"
                + "boxes:[{center:[0,0,0],size:[1.6,0.7,3.8],layer:10}]}}"));
    }

    private final VehicleConfig car = model(1, -1);
    private final VehicleConfig truck = model(1, 0, -1);

    private static DriveCommand drive(VehicleConfig model, float speed) {
        DriveCommand command = new DriveCommand(model);
        command.replaceVelocity = true;
        command.vz = speed;
        command.motorTorque[model.count - 1] = 100 * speed;
        return command;
    }

    // In free fall with zero drag, the chassis and last wheel respond independently.
    private static void checkDrive(VehicleState state, DriveCommand command, float x) {
        assertEquals(x, state.x, .0001f);
        assertEquals(command.vz, state.vz, .0001f);
        assertEquals(command.motorTorque.length, state.rpm.length);
        int last = state.rpm.length - 1;
        for (int i = 0; i < last; ++i) assertEquals(0, state.rpm[i], .0001f);
        assertTrue(state.rpm[last] * command.motorTorque[last] > 0);
    }

    @Test public void changingFleetKeepsCommandsAndSnapshotsWithTheirChassis() {
        DriveCommand player = drive(car, 3), cargo = drive(truck, -7), rear = drive(car, 5);
        VehiclePhysics tail;
        try (VehiclePhysics scene = new VehiclePhysics(car)) {
            scene.reset(-10, 10, 0, 0);
            VehiclePhysics middle = scene.addVehicle(truck, cargo);
            middle.reset(0, 10, 0, 0);
            tail = scene.addVehicle(car, rear);
            tail.reset(10, 10, 0, 0);
            VehicleState saved = tail.state();
            scene.step(player);
            checkDrive(scene.state(), player, -10);
            checkDrive(middle.state(), cargo, 0);
            checkDrive(saved, rear, 10);

            middle.close();
            rear.vz = 11;
            scene.step(player);
            checkDrive(saved, rear, 10);

            DriveCommand fresh = drive(truck, 8);
            VehiclePhysics replacement = scene.addVehicle(truck, fresh);
            replacement.reset(0, 10, 0, 0);
            tail.reset(15, 10, 0, 0);
            assertEquals(15, saved.x, 0);
            assertEquals(0, saved.vz, 0);
            assertEquals(0, saved.rpm[car.count - 1], 0);
            checkDrive(scene.state(), player, -10);
            scene.step(player);
            checkDrive(saved, rear, 15);
            checkDrive(replacement.state(), fresh, 0);
        }
        assertThrows(IllegalStateException.class, () -> tail.reset(0, 0, 0, 0));
        tail.close();
    }

    @Test public void removingRoadRefreshesOnlyAffectedContactsBeforeNextStep() {
        try (VehiclePhysics scene = new VehiclePhysics(car)) {
            int[] triangles = {0,1,2, 2,3,0};
            int left = scene.addRoad(new float[]{-10,0,-10, -10,0,10, 0,0,10, 0,0,-10}, triangles, 15);
            scene.addRoad(new float[]{0,0,-10, 0,0,10, 10,0,10, 10,0,-10}, triangles, 9);
            scene.reset(-5, .73f, 0, 0);
            VehiclePhysics other = scene.addVehicle(truck, new DriveCommand(truck));
            other.reset(0, .73f, 0, 0);
            DriveCommand idle = new DriveCommand(car);
            for (int i = 0; i < 100; ++i) scene.step(idle);
            for (int layer : scene.state().hitLayer) assertEquals(15, layer);
            VehicleState state = other.state();
            for (int i = 0; i < truck.count; ++i)
                assertEquals(truck.wheelX[i] < 0 ? 15 : 9, state.hitLayer[i]);

            assertTrue(scene.removeRoad(left));
            for (boolean grounded : scene.state().grounded) assertFalse(grounded);
            for (int i = 0; i < truck.count; ++i) {
                boolean retained = truck.wheelX[i] > 0;
                assertEquals(retained ? 9 : -1, state.hitLayer[i]);
                assertEquals(retained, state.grounded[i]);
                if (!retained) assertEquals(0, state.load[i], 0);
            }
        }
    }

    @Test public void impactBelongsOnlyToCollidingMembersAndExpiresNextStep() {
        try (VehiclePhysics scene = new VehiclePhysics(car)) {
            scene.reset(0, 20, 7, 0);
            DriveCommand moving = new DriveCommand(truck);
            moving.replaceVelocity = true;
            moving.vz = 15;
            VehiclePhysics other = scene.addVehicle(truck, moving);
            other.reset(0, 20, 0, 0);
            VehiclePhysics bystander = scene.addVehicle(car, new DriveCommand(car));
            bystander.reset(10, 20, 0, 0);
            DriveCommand idle = new DriveCommand(car);
            VehicleState a = scene.state(), b = other.state();
            for (int i = 0; i < 40 && a.impactCount == 0; ++i) {
                scene.step(idle);
                moving.replaceVelocity = false;
                assertEquals(a.impactCount, b.impactCount);
                assertEquals(0, bystander.state().impactCount);
            }
            assertEquals(1, a.impactCount);
            assertEquals(10, b.impactLayer[0]);
            assertEquals(15, b.impactSpeed[0], .01f);
            assertTrue(a.impactImpulse[0] > 0);
            assertEquals(a.impactImpulse[0], b.impactImpulse[0], 0);
            scene.step(idle);
            assertEquals(0, a.impactCount);
            assertEquals(0, b.impactCount);
        }
    }
}
