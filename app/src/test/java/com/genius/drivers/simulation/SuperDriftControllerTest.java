package com.genius.drivers.simulation;

import com.badlogic.gdx.utils.JsonReader;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public final class SuperDriftControllerTest {
    private static final float EPS = 0.0001f;
    private HandlingConfig config;
    private VehicleConfig geometry;
    private VehicleState state;
    private DriveCommand out;
    private SuperDriftController control;

    private static Curve flat(float value) {
        return new Curve(new float[]{0f}, new float[]{value}, new float[]{0}, new float[]{0});
    }

    private static String wheel(int x, int z) {
        return "{position:[" + x + ",0," + z + "],radius:0.25,travel:0.5,target:0.5,spring:1000,"
                + "damper:100,appPoint:0,mass:20,damping:1,forward:[0.4,1,0.8,0.5,1],sideways:[0.2,1,0.5,0.75,1]}";
    }

    @Before public void buildTestCar() {
        String wheels = wheel(1,1) + "," + wheel(-1,1) + "," + wheel(1,-1) + "," + wheel(-1,-1);
        geometry = VehicleConfig.read(new JsonReader().parse(
                "{physics:{mass:1000,com:[0,0,0],drag:0,angularDrag:0,wheels:[" + wheels + "]}}"));
        state = new VehicleState(4);
        Arrays.fill(state.grounded, true);
        Arrays.fill(state.localHitY, -0.5f);
        out = new DriveCommand(geometry);
        config = new HandlingConfig();
        HandlingConfig.Controller car = config.controller;
        car.driveTrain = DrivingMath.RWD;
        car.useCustomMassIncrease = true;
        car.massIncrease = 1f;
        car.maxMPH = 160;
        car.throttleSpeed = car.steerSpeed = car.wheelReturnSpeed = 0.1f;
        car.maxSteerAngle = 40;
        car.ackermanAngle = 6;
        car.steerScaleAtHighSpeed = 0.6f;
        car.simulationForceMin = car.simulationForceMax = 1;
        car.arcadeEndMPH = 50;
        car.tractionControl = 2;
        car.reverseEntryMaxFriction = 1;
        car.handbrakeTorque = 3000;
        car.brakeTorque = 1000;
        car.antiRollFrontHorizontal = 80;
        car.antiRollRearHorizontal = 160;
        car.antiRollVertical = 40;
        car.useDynamicForwardFriction = true;
        car.maxFrontSideFriction = 1.2f;
        car.maxFrontForwardFriction = 1.3f;
        car.maxRearSideFriction = car.maxRearForwardFriction = 1;
        car.driftAbility = 1;
        car.maxDriftGauge = 2;
        car.driftPowerScale = 2;
        car.forwardDriftPowerScale = 0.4f;
        car.awdTorqueSplitToRear = 0.6f;
        car.cachedGaugeTime = 0.2f;
        HandlingConfig.Engine e = config.engine;
        e.numGears = 4;
        e.horsepower = 400;
        e.engineTorque = 300;
        e.finalDriveRatio = 3.2f;
        e.gearRatios = new float[]{0,2.5f,1.5f,1.2f,0.88f};
        e.gearSpeeds = new float[]{0,40,80,120,160};
        e.useCustomGearSpeeds = true;
        e.maxReverseSpeed = 20;
        e.shiftUpSpeedScale = 1f;
        e.gearChangeTimeMilliseconds = 200;
        e.gearWaitTime = 12;
        e.engineRPMGearChangeScale = 0.75f;
        e.minRPM = 500;
        e.maxRPM = 6000;
        e.shiftUpRPM = 5000;
        e.rpm = e.engineRPM = 3000;
        e.rpmGaugeEnginePercent = 0.5f;
        e.rpmGaugeMPHPercent = e.rpmGaugeWheelPercent = 0.25f;
        e.rpmEaseSpeed = 10;
        e.horsePowerScale = e.torqueScale = 1;
        e.bounceBackRPM = 100;
        e.bounceBackDamping = 0.9f;
        e.powerCurve = flat(0.8f);
        e.torqueCurve = flat(0.6f);
        config.wheels = new HandlingConfig.Wheel[4];
        for (int i = 0; i < 4; i++) config.wheels[i] = new HandlingConfig.Wheel();
        HandlingConfig.Drift d = config.drift;
        d.driftForceEase = 0.25f;
        d.driftTransitionScale = 0.3f;
        d.driftDamperTime = 0.5f;
        d.driftDamper = 2;
        d.inertiaDriftMinMPH = 30;
        d.pressureDriftMinMPH = 40;
        d.pressureScale = d.inertiaScale = 1;
        d.maxPressure = d.maxInertia = 3;
        d.pressureDamper = d.inertiaDamper = 2;
        control = new SuperDriftController(config, geometry);
    }

    @Test public void hermiteMatchesEndpointsAndSlope() {
        Curve c = new Curve(new float[]{0,2}, new float[]{1,3}, new float[]{0,0}, new float[]{1,0});
        assertEquals(1f, c.at(-1), 0);
        assertEquals(2.25f, c.at(1), EPS);
        assertEquals(3f, c.at(3), 0);
    }

    @Test public void firstTickFiltersPedalsAfterEngineAndRespectsWheelOrder() {
        control.setInput(0.8f, 1, 0, 0);
        control.step(state, out);
        assertEquals(0.0172634f, control.throttle(), EPS);
        assertEquals(2998.5f, control.rpm(), EPS);
        assertTrue(out.steerDegrees[0] > out.steerDegrees[1]);
        assertTrue(out.steerDegrees[1] > 0);
        assertEquals(0f, out.steerDegrees[2], 0);
        for (int i = 0; i < 80; i++) control.step(state, out);
        assertEquals(1, control.gear());
        assertEquals(0, out.motorTorque[0], 0);
        assertTrue(out.motorTorque[2] > 0);
        assertEquals(out.motorTorque[2], out.motorTorque[3], EPS);
        control.reset();
        assertEquals(0, control.gear());
        control.step(state, out);
        assertEquals(0f, control.throttle(), 0);
        assertEquals(0f, out.motorTorque[2], 0);
    }

    @Test public void automaticReverseUsesNegativeTorqueAndPositiveRpm() {
        control.setInput(0, 0, 1, 0);
        for (int i = 0; i < 20; i++) control.step(state, out);
        assertEquals(-1, control.gear());
        assertTrue(control.rpm() > 0);
        assertTrue(out.motorTorque[3] < 0);
        assertEquals(0, out.brakeTorque[3], 0);
        assertTrue(out.forceZ < 0);
    }

    @Test public void raceTractionCapUsesPriorRatioAndStrictRpmForPlayerOnly() {
        config.controller.driveTrain = DrivingMath.FWD;
        state.rpm[0] = 1000;
        state.rpm[1] = 1001;
        for (DriverState.Role role : DriverState.Role.values()) {
            DriverState s = new DriverState(config);
            s.role = role;
            s.throttle = .5f;
            s.engine.power = 800;
            s.simForce = 1;
            s.tractionControl = 5;
            for (boolean racing : new boolean[]{false, true}) {
                s.racing = racing;
                for (float ratio : new float[]{2, 3, 5.1f}) {
                    config.wheels[0].slipRatio = config.wheels[1].slipRatio = ratio;
                    new WheelControl(config, geometry).step(s, state, body());
                    assertEquals(200f, out.motorTorque[0], EPS);
                    float expected = ratio > 5 ? 39.215687f :
                            racing && role == DriverState.Role.PLAYER && ratio > 2 ? 66.666664f : 200f;
                    assertEquals(expected, out.motorTorque[1], EPS);
                    assertEquals(5f, s.tractionControl, 0);
                }
            }
        }
    }

    @Test public void arcadeRestoresStockTractionInDriftZonesOnlyForPlayer() {
        config.controller.tractionControl = 3;
        config.controller.stockTractionControl = 5;
        for (DriverState.Role role : DriverState.Role.values()) {
            DriverState s = new DriverState(config);
            s.role = role;
            s.mode = SuperDriftController.Mode.ARCADE;
            s.controls();
            assertEquals(s.player() ? 1.2f : 3f, s.tractionControl, 0);
            s.driftZone = true;
            s.controls();
            assertEquals(s.player() ? 5f : 3f, s.tractionControl, 0);
            s.mode = SuperDriftController.Mode.SIMCADE;
            s.controls();
            assertEquals(3f, s.tractionControl, 0);
        }
    }

    @Test public void raceDriftDecayUsesSelectedTractionAndPreservesHandbrakeMemory() {
        for (DriverState.Role role : DriverState.Role.values()) {
            for (float traction : new float[]{2f, 2.01f}) {
                for (boolean hand : new boolean[]{false, true}) {
                    DriverState s = driftingInput(1.02f);
                    s.role = role;
                    s.racing = true;
                    s.tractionControl = traction;
                    s.handbrake = hand ? 1 : 0;
                    s.drift.step(s, body(), 2, .01f);
                    boolean damped = s.player() && traction == 2f && !hand;
                    assertEquals(damped ? .974806f : 1.015f, s.drift.gauge, 1e-6f);
                    assertEquals(!damped && role != DriverState.Role.RACER, s.drift.active);
                }
            }
        }
    }

    @Test public void pilotsSteerAndReturnFasterAndSkipPlayerReverseEntry() {
        state.vx = 20;
        for (DriverState.Role role : DriverState.Role.values()) {
            DriverState s = new DriverState(config);
            s.role = role;
            s.rawSteering = .8f;
            s.controls();
            s.sample(state, body(), .01f);
            assertEquals(s.player() ? .02762151f : 8.427258f, s.steerAngle, 1e-5f);
            assertEquals(s.player() ? .02227962f : .33987305f, s.wheelAngle(true), 1e-5f);
            assertEquals(s.player() ? .02788957f : .42545211f, s.wheelAngle(false), 1e-5f);
            assertEquals(s.player() ? .5f : 1f, s.reverseEntry, 0);
            assertEquals(s.player() ? .2f : 1f, s.entryFactor, 0);
            s.rawSteering = 0;
            s.controls();
            s.sample(state, body(), .01f);
            assertEquals(s.player() ? .13663226f : 5.451198f, s.steerAngle, 1e-5f);
            assertEquals(s.player() ? .11020816f : .42870355f, s.wheelAngle(true), 1e-5f);
            assertEquals(s.player() ? .13795826f : .53664988f, s.wheelAngle(false), 1e-5f);
        }
    }

    @Test public void steerHelperScalesForSpeedAndBrakingOnlyOnPlayer() {
        config.controller.steerHelperAngularVelStrength = .5f;
        for (DriverState.Role role : DriverState.Role.values()) {
            DriverState s = new DriverState(config);
            s.role = role;
            s.mph = 20;
            s.forward = 9;
            s.groundedCount = 4;
            s.tractionControl = 3;
            WheelControl wheels = new WheelControl(config, geometry);
            Stability stability = new Stability(geometry, wheels);
            stability.step(s, state, body());
            for (int brake = 0; brake <= 1; brake++) {
                DrivingBody car = body();
                out.wy = 0;
                out.steerDegrees[wheels.fl] = 30;
                s.brake = brake;
                stability.step(s, state, car);
                float expected = s.player() ? (brake == 1 ? 9858.027f : 14936.404f) : 13500.004f;
                assertEquals(expected, out.torqueY, .02f);
            }
        }
    }

    @Test public void pilotCollisionBufferStartsOnSelectedLayersAndLastsFiftySteps() {
        for (int layer : new int[]{0, 9, 10, 12, 13, 15}) {
            SuperDriftController pilot = SuperDriftController.traffic(config, geometry);
            pilot.reset();
            state.impactCount = 2;
            state.impactLayer[0] = 0;
            state.impactLayer[1] = layer;
            control.step(state, out);
            assertEquals(0, out.forceY, EPS);
            float expected = layer == 10 || layer == 13 ? -2810f : 0;
            for (int step = 0; step < 51; ++step) {
                pilot.step(state, out);
                state.impactCount = 0;
                assertEquals(step < 50 ? expected : 0, out.forceY, .001f);
            }
        }
    }

    @Test public void racerKeepsSideFrictionOnlyForFirstTwentyNineAirborneTicks() {
        config.controller.alwaysSideFriction = true;
        config.controller.sideFrictionMin = config.controller.sideFrictionMax = .1f;
        config.controller.sideFrictionInterpolation = .5f;
        state.vx = 10f;
        for (DriverState.Role role : DriverState.Role.values()) {
            DriverState s = new DriverState(config);
            s.role = role;
            BodyControl forces = new BodyControl(config, geometry);
            s.airFrames = 29;
            forces.step(s, state, body(), 2);
            assertEquals(role == DriverState.Role.RACER ? 9.5f : 10f, out.vx, EPS);
            ++s.airFrames;
            forces.step(s, state, body(), 2);
            assertEquals(10f, out.vx, EPS);
        }
    }

    @Test public void automaticReverseEntryUsesForwardMetresPerSecondAndExitUsesMph() {
        DriverState s = new DriverState(config);
        s.brake = 1;
        s.forward = 5;
        s.mph = 11.1847f;
        s.engine.step(s);
        assertEquals(0, s.engine.gear);
        s.forward = Math.nextDown(5f);
        s.engine.step(s);
        assertEquals(-1, s.engine.gear);
        s.forward = -5 / 2.23694f;
        s.mph = 5;
        s.brake = 0;
        for (int i = 0; i < 40; ++i) s.engine.step(s);
        assertEquals(-1, s.engine.gear);
        s.mph = Math.nextDown(5f);
        s.engine.step(s);
        assertEquals(0, s.engine.gear);
        assertEquals(190f, s.engine.changingMillis, 0);
    }

    @Test public void coastingReverseUsesPreviousSpeedBeforeApplyingNeutralBrake() {
        config.controller.autoHandbrake = true;
        control.setInput(0, 0, 1, 0);
        for (int i = 0; i < 30; ++i) control.step(state, out);
        state.vz = -6 / 2.23694f;
        control.setInput(0, 0, 0, 0);
        for (int i = 0; i < 80; ++i) control.step(state, out);
        assertTrue(control.brake() < 0.001f);
        state.vz = -4.99f / 2.23694f;
        control.step(state, out);
        assertTrue(control.mph() < 5f);
        assertEquals(-1, control.gear());
        for (float torque : out.brakeTorque) assertEquals(0f, torque, 0);
        control.step(state, out);
        assertEquals(0, control.gear());
        for (float torque : out.brakeTorque) assertEquals(config.controller.handbrakeTorque, torque, 0);
    }

    @Test public void reverseTractionUsesCurrentWheelRpmAndPreviousSlipRatio() {
        DriverState s = new DriverState(config);
        s.engine.gear = -1;
        s.engine.power = 200;
        s.simForce = s.brake = 1;
        s.mph = 5;
        s.tractionControl = 3;
        config.wheels[2].slipRatio = config.wheels[3].slipRatio = 5;
        WheelControl wheels = new WheelControl(config, geometry);
        state.rpm[2] = -1000;
        state.rpm[3] = Math.nextDown(-1000f);
        wheels.step(s, state, body());
        assertEquals(-105f, out.motorTorque[2], EPS);
        assertEquals(-21f, out.motorTorque[3], EPS);
        state.rpm[2] = -1200;
        wheels.step(s, state, body());
        float priorRatio = 0.25f * 2f * (float) Math.PI * 60f * 0.621371f / 5f;
        assertEquals(-105f / priorRatio, out.motorTorque[2], EPS);
    }

    @Test public void handbrakeSteeringLimitAndFrontAnglesMatchFirstStep() {
        DriverState s = new DriverState(config);
        s.steerLimit = 40;
        s.rawSteering = 0.8f;
        s.handbrake = 1;
        state.vz = 20;
        s.controls();
        s.sample(state, body(), 0.01f);
        assertEquals(41, s.steerLimit, EPS);
        assertEquals(0.45673239f, s.wheelAngle(true), 1e-5f);
        assertEquals(0.57173628f, s.wheelAngle(false), 1e-5f);
    }

    @Test public void returnUsesStrictSteeringThresholdAndTiltOverridesTime() {
        config.controller.wheelReturnSpeed = 0.05f;
        assertEquals(0.0615616f * 0.049f, firstSteer(0.049f, false), 1e-6f);
        assertEquals(-0.0172634f * 0.05f, firstSteer(-0.05f, false), 1e-6f);
        assertEquals(0.0615616f, firstSteer(1, true), 1e-6f);
    }

    private float firstSteer(float axis, boolean tilt) {
        DriverState s = new DriverState(config);
        s.rawSteering = axis;
        s.tilt = tilt;
        s.controls();
        s.sample(state, body(), 0.01f);
        return s.steerAngle / s.steerLimit;
    }

    @Test public void donutSmoothsSteeringAndForceAtDifferentRates() {
        config.controller.maxDonuts = 1;
        config.controller.donutThreshold = 0;
        config.controller.donutPower = 1;
        DriverState s = new DriverState(config);
        s.mode = SuperDriftController.Mode.SIM;
        s.groundedCount = 4;
        s.steering = s.absSteering = s.throttle = 1;
        new BodyControl(config, geometry).step(s, state, body(), 2);
        assertTrue(s.donut);
        assertEquals(-25.005f, out.forceX, EPS);
    }

    @Test public void handbrakeMotorInhibitionIsDelayedByOneStep() {
        control.setInput(0, 1, 0, 0);
        for (int i = 0; i < 80; i++) control.step(state, out);
        control.setInput(0, 1, 0, 1);
        control.step(state, out);
        assertEquals(3000, out.brakeTorque[2], 0);
        assertTrue(out.motorTorque[2] > 0);
        control.step(state, out);
        assertEquals(1e-7f, out.motorTorque[2], 0);
        control.setInput(0, 1, 0, 0);
        control.step(state, out);
        assertEquals(1e-7f, out.motorTorque[2], 0);
        assertEquals(0f, out.brakeTorque[2], 0);
        control.step(state, out);
        assertTrue(out.motorTorque[2] > 0);
    }

    @Test public void offRoadResponseUsesPreviousHit() {
        control.setSurface(0, 0.82f, true, true, false);
        control.step(state, out);
        assertEquals(1.2f, out.sidewaysStiffness[0], EPS);
        control.step(state, out);
        assertEquals(0.984f, out.sidewaysStiffness[0], EPS);
        assertEquals(1.066f, out.forwardStiffness[0], EPS);
        assertEquals(1.2f, out.sidewaysStiffness[1], EPS);
    }

    @Test public void stockPreservesFactoryOffRoadWheelsAndRoadSetReplacesThem() {
        for (HandlingConfig.Wheel wheel : config.wheels) wheel.SPECIAL_OFFROAD_WHEEL = true;
        config.applyWheelUpgrade(null);
        config.applyWheelUpgrade(new JsonReader().parse("null"));
        config.applyWheelUpgrade(new JsonReader().parse("{id:0}"));
        for (HandlingConfig.Wheel wheel : config.wheels) assertTrue(wheel.SPECIAL_OFFROAD_WHEEL);
        config.applyWheelUpgrade(new JsonReader().parse("{id:1,drift:false,offRoad:false,replace:false,"
                + "friction:[0.1,0.1,0.1,0.1,0.2,0.2,0.2,0.2]}"));
        for (HandlingConfig.Wheel wheel : config.wheels) assertFalse(wheel.SPECIAL_OFFROAD_WHEEL);
        DriverState s = new DriverState(config);
        WheelControl wheels = new WheelControl(config, geometry);
        wheels.surface(0, 0.82f, true, true, false);
        wheels.step(s, state, body());
        assertArrayEquals(new float[]{1.3f, 1.3f, 1.1f, 1.1f}, out.sidewaysStiffness, EPS);
        assertArrayEquals(new float[]{1.5f, 1.5f, 1.2f, 1.2f}, out.forwardStiffness, EPS);
        wheels.step(s, state, body());
        assertEquals(1.3f * 0.82f, out.sidewaysStiffness[0], EPS);
    }

    @Test public void replacementGripComparesEachForwardEndpointBeforeInterpolation() {
        HandlingConfig.Controller c = config.controller;
        c.useInterpolatedDriftFriction = true;
        c.minRearForwardFriction = 0.9f;
        c.maxRearForwardFriction = 2f;
        c.minFrontForwardFriction = 0.8f;
        c.maxFrontForwardFriction = 1.5f;
        config.applyWheelUpgrade(new JsonReader().parse("{id:4,drift:true,offRoad:false,replace:true,"
                + "friction:[0.5,0.9,0.75,1.2,0.9,1.5,0.9,1.5]}"));
        DriverState s = new DriverState(config);
        WheelControl wheels = new WheelControl(config, geometry);
        wheels.step(s, state, body());
        assertArrayEquals(new float[]{1.6f, 1.6f, 1.6f, 1.6f}, out.forwardStiffness, EPS);
        s.drift.gauge = 0.975f;
        wheels.step(s, state, body());
        assertArrayEquals(new float[]{0.975f, 0.975f, 0.7f, 0.7f}, out.sidewaysStiffness, EPS);
        assertArrayEquals(new float[]{1.25f, 1.25f, 1.3f, 1.3f}, out.forwardStiffness, EPS);
        s.drift.gauge = 1.95f;
        wheels.step(s, state, body());
        assertArrayEquals(new float[]{0.75f, 0.75f, 0.5f, 0.5f}, out.sidewaysStiffness, EPS);
        assertArrayEquals(new float[]{0.9f, 0.9f, 1f, 1f}, out.forwardStiffness, EPS);
    }

    @Test public void offRoadWheelsIgnoreSlopeAndGroundDragButStillRespondToWater() {
        for (HandlingConfig.Wheel wheel : config.wheels) {
            wheel.steepHillAngle = 40f;
            wheel.steepHillFrictionScale = wheel.waterFrictionScale = 0.5f;
            wheel.steepHillDrag = 0.1f;
        }
        config.applyWheelUpgrade(new JsonReader().parse("{id:5,drift:false,offRoad:true,replace:false,"
                + "friction:[0,0,0,0,0,0,0,0]}"));
        DriverState s = new DriverState(config);
        WheelControl wheels = new WheelControl(config, geometry);
        s.tiltAngle = 60f;
        s.mph = 40f;
        state.vz = 10;
        wheels.surface(0, 0.82f, true, false, false);
        wheels.step(s, state, body());
        wheels.surface(0, 0.5f, true, false, true);
        wheels.step(s, state, body());
        assertEquals(1.2f, out.sidewaysStiffness[0], EPS);
        assertEquals(1.3f, out.forwardStiffness[0], EPS);
        assertEquals(10f, out.vz, EPS);
        wheels.step(s, state, body());
        assertEquals(0.6f, out.sidewaysStiffness[0], EPS);
        assertEquals(0.65f, out.forwardStiffness[0], EPS);
        assertEquals(9.999f, out.vz, EPS);
    }

    @Test public void driftWheelsEnableDonutsAndLowerTheSlipThreshold() {
        config.upgrade = new HandlingConfig.Upgrade();
        config.controller.maxDonuts = 1;
        config.drift.driftWheelUpgradeScale = 2;
        assertFalse(canStartDonut());
        assertEquals(0f, handbrakeGauge(0.7f), EPS);
        config.applyWheelUpgrade(new JsonReader().parse("{id:3,drift:true,offRoad:false,replace:false,"
                + "friction:[-0.2,-0.2,-0.2,-0.2,0.1,0.1,0.1,0.1]}"));
        assertTrue(canStartDonut());
        assertEquals(0f, handbrakeGauge(0.65f), EPS);
        assertEquals(0.163f, handbrakeGauge(0.7f), EPS);
        assertEquals(0.8f, config.controller.maxRearSideFriction, EPS);
        assertEquals(1f, config.controller.driftAbility, EPS);
    }

    private boolean canStartDonut() {
        DriverState s = new DriverState(config);
        s.groundedCount = 4;
        s.steering = s.absSteering = s.throttle = 1;
        new BodyControl(config, geometry).step(s, state, body(), 2);
        return s.donut;
    }

    private float handbrakeGauge(float forwardSlip) {
        DriverState s = new DriverState(config);
        s.handbrake = 1;
        s.forwardSlip = forwardSlip;
        s.drift.step(s, body(), 2, 0.01f);
        return s.drift.gauge;
    }

    @Test(expected = IllegalArgumentException.class)
    public void wheelUpgradeRequiresAllFrictionEndpoints() {
        config.applyWheelUpgrade(new JsonReader().parse("{id:3,drift:true,offRoad:false,replace:false,"
                + "friction:[-0.2,-0.2,0.1,0.1]}"));
    }

    @Test public void upshiftUsesNewRatioAndPriorSpeedCut() {
        DriverState s = new DriverState(config);
        s.engine.gear = 1;
        s.engine.rpm = 5500;
        s.forward = 9;
        s.throttle = 1;
        s.mph = 45;
        s.wheelSpeed = 20;
        s.engine.step(s);
        assertEquals(2, s.engine.gear);
        assertEquals(5344.4927f, s.engine.rpm, 0.001f);
        assertEquals(200f, s.engine.changingMillis, 0);
        assertEquals(0.48f * DrivingMath.MPH_SCALE, s.engine.power, EPS);
        assertEquals(0.27f * DrivingMath.MPH_SCALE, s.engine.torque, EPS);
    }

    @Test public void rpmLimiterBouncesThenDecays() {
        Powertrain engine = new Powertrain(config);
        engine.updateRpm(6100);
        assertEquals(3290, engine.rpm, EPS);
        assertEquals(90, engine.bounce, EPS);
    }

    @Test public void pressureAndInertiaUseSeparateSpeedThresholds() {
        config.controller.isDriftCar = true;
        DriverState s = driftingInput(0.1f);
        s.drift.step(s, body(), 2, 0.01f);
        assertEquals(0.0113843f, s.drift.pressure, EPS);
        assertEquals(0.0331187f, s.drift.inertia, EPS);
        assertEquals(0.095445f, s.drift.gauge, EPS);
        assertFalse(s.drift.active);
    }

    private DriverState driftingInput(float gauge) {
        config.controller.driveTrain = DrivingMath.AWD;
        DriverState s = new DriverState(config);
        s.throttle = 0.8f;
        s.side = 2;
        s.absSteering = s.steering = s.slip = 0.5f;
        s.mph = 50;
        s.drift.gauge = gauge;
        return s;
    }

    private DrivingBody body() {
        state.wy = 0.7f;
        DrivingBody b = new DrivingBody(geometry);
        b.begin(state, out, 0);
        return b;
    }

    @Test public void driftForcesStartOneStepAfterEntryAndIncludeExit() {
        DriverState s = driftingInput(1.1f);
        s.drift.step(s, body(), 2, 0.01f);
        assertTrue(s.drift.active);
        assertEquals(1.095f, s.drift.gauge, EPS);
        assertEquals(0f, out.forceX, 0);
        s.drift.gauge = 0.4f;
        s.drift.step(s, body(), 2, 0.01f);
        assertFalse(s.drift.active);
        assertEquals(0.05925f, s.drift.gauge, EPS);
        assertEquals(-96f, out.forceX, EPS);
        assertEquals(38.4f, out.forceZ, EPS);
        assertEquals(57.6f, out.torqueY, EPS);
    }

    @Test public void antiRollProducesEqualOppositeForcesAndNonzeroMoments() {
        float[] travel = {0.375f, 0.125f, 0.25f, 0.625f};
        for (int i = 0; i < 4; ++i) state.localHitY[i] = -0.25f - 0.5f * travel[i];
        control.step(state, out);
        assertEquals(0f, out.forceY, EPS);
        assertEquals(-30f, out.torqueX, EPS);
        assertEquals(80f, out.torqueZ, EPS);
        control.setCollisionFrames(1);
        control.step(state, out);
        assertEquals(-90f, out.torqueX, EPS);
        assertEquals(40f, out.torqueZ, EPS);
    }
}
