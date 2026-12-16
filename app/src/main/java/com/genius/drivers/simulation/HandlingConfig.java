package com.genius.drivers.simulation;

import com.badlogic.gdx.utils.JsonValue;

/** Driving parameters, grouped by component. Parsing is outside the fixed-step loop. */
public final class HandlingConfig {
    final Controller controller = new Controller();
    final Engine engine = new Engine();
    final Drift drift = new Drift();
    Wheel[] wheels;
    Upgrade upgrade;
    Turbo turbo;

    HandlingConfig() {}

    public static HandlingConfig read(JsonValue vehicle) {
        HandlingConfig config = new HandlingConfig();
        config.controller.read(vehicle.require("controller"));
        config.engine.read(vehicle.require("engine"));
        config.drift.read(vehicle.require("drift"));
        JsonValue wheels = vehicle.require("wheels");
        config.wheels = new Wheel[wheels.size];
        int i = 0;
        for (JsonValue wheel : wheels) {
            Wheel w = new Wheel();
            w.read(wheel);
            config.wheels[i++] = w;
        }
        if (vehicle.has("upgrade") && !vehicle.get("upgrade").isNull()) {
            config.upgrade = new Upgrade();
            config.upgrade.read(vehicle.get("upgrade"));
        }
        if (vehicle.has("turbo") && !vehicle.get("turbo").isNull()) {
            config.turbo = new Turbo();
            config.turbo.read(vehicle.get("turbo"));
        }
        config.applyWheelUpgrade(vehicle.get("wheelUpgrade"));
        config.validate();
        return config;
    }

    /** Resolve the fitted set once, before drift interpolation, contact modifiers and damping. */
    void applyWheelUpgrade(JsonValue item) {
        if (item == null || item.isNull() || item.getInt("id") == 0) return;
        float[] f = item.require("friction").asFloatArray();
        if (f.length != 8) throw new IllegalArgumentException("Expected four wheel friction ranges");
        for (float endpoint : f) {
            if (!Float.isFinite(endpoint)) throw new IllegalArgumentException("Invalid wheel friction");
        }
        boolean replace = item.getBoolean("replace");
        boolean offRoad = item.getBoolean("offRoad");
        Controller c = controller;
        c.driftWheelsActive = item.getBoolean("drift");
        if (upgrade != null && c.driftWheelsActive) upgrade.driftWheels = true;
        for (Wheel wheel : wheels) wheel.SPECIAL_OFFROAD_WHEEL = offRoad;
        c.minRearSideFriction = replace ? f[0] : c.minRearSideFriction + f[0];
        c.maxRearSideFriction = replace ? f[1] : c.maxRearSideFriction + f[1];
        c.minFrontSideFriction = replace ? f[2] : c.minFrontSideFriction + f[2];
        c.maxFrontSideFriction = replace ? f[3] : c.maxFrontSideFriction + f[3];
        c.minRearForwardFriction = forwardGrip(c.minRearForwardFriction, f[4], replace);
        c.maxRearForwardFriction = forwardGrip(c.maxRearForwardFriction, f[5], replace);
        c.minFrontForwardFriction = forwardGrip(c.minFrontForwardFriction, f[6], replace);
        c.maxFrontForwardFriction = forwardGrip(c.maxFrontForwardFriction, f[7], replace);
    }

    private static float forwardGrip(float base, float fitted, boolean replace) {
        if (!replace) return base + fitted;
        // The bonus belongs to the fitted endpoint even when it remains below the original.
        return fitted > base ? fitted : fitted + 0.1f;
    }

    private void validate() {
        if (controller.driveTrain < 0 || controller.driveTrain > 2 || controller.maxMPH <= 0
                || controller.arcadeStartMPH == controller.arcadeEndMPH || wheels.length < 4) {
            throw new IllegalArgumentException("Invalid vehicle specification");
        }
        if (engine.numGears < 1 || engine.gearRatios.length != engine.numGears + 1
                || engine.maxRPM <= 0 || engine.maxReverseSpeed <= 0 || engine.finalDriveRatio <= 0
                || (engine.useCustomGearSpeeds && engine.gearSpeeds.length != engine.numGears + 1)) {
            throw new IllegalArgumentException("Invalid transmission specification");
        }
        if (engine.useCustomGearSpeeds) {
            for (int i = 1; i <= engine.numGears; i++) {
                if (engine.gearSpeeds[i] <= 0) throw new IllegalArgumentException("Invalid gear speed");
            }
        }
    }

    static final class Controller {
        int driveTrain, handbrakeBufferFrames, maxDonuts, donutThreshold, driftRecoveryMax;
        boolean isDriftCar, useWheelVectorDriftFriction, useSmoothDampTireFriction;
        boolean useInterpolatedDriftFriction, useDynamicForwardFriction, autoHandbrake;
        boolean useCustomMassIncrease, alwaysSideFriction, applyArcadeForceToCustomVector;
        boolean useCustomDriftSteer, driftWheelsActive;
        float horsePower, maxMPH, driftAbility, donutPower, driftSideFriction, donutSideFriction;
        float driftAngularFriction, handbrakeAngularFriction, maxDriftGauge, driftPowerScale;
        float forwardDriftPowerScale, tractionControl, stockTractionControl, handbrakeTorque, brakeTorque;
        float awdTorqueSplitToRear, rwdTorqueSplitToFront, fwdTorqueSplitToRear;
        float minRearSideFriction, maxRearSideFriction, minFrontSideFriction;
        float maxFrontSideFriction, wheelFrictionInterpolationTime, minRearForwardFriction;
        float maxRearForwardFriction, minFrontForwardFriction, maxFrontForwardFriction;
        float downForce, minDownForce, simulationForceMin, simulationForceMax, arcadeForceMin;
        float arcadeForceMax, arcadeStartMPH, arcadeEndMPH, sideFrictionMin, sideFrictionMax;
        float angularFrictionY, angularFrictionXZ, airDrag, throttleSpeed, steerSpeed;
        float wheelReturnSpeed, massIncrease, driftAngle, driftAngleInterpolation;
        float driftAngleInterpolationWhenDriving, cachedGaugeTime, maxSteerAngle;
        float steerScaleAtHighSpeed, steerScaleWhileDrifting, driftCounterSteerScale;
        float reverseEntryMaxFriction, escapeFromNookForce, extraBrakePower;
        float extraBrakePowerUpgrade, sideFrictionInterpolation, ackermanAngle;
        float antiRollFrontHorizontal, antiRollRearHorizontal, antiRollVertical;
        float steerHelperAngularVelStrength, steerHelperLinearVelStrength, driftSteerAngular;
        float driftSteerLinear, handbrakeSteerAngular, steerAssistMinMPH, frontCamberTuning;
        float rearCamberTuning;

        void read(JsonValue source) {
            driveTrain = source.getInt("driveTrain");
            handbrakeBufferFrames = source.getInt("handbrakeBufferFrames");
            maxDonuts = source.getInt("maxDonuts");
            donutThreshold = source.getInt("donutThreshold");
            driftRecoveryMax = source.getInt("driftRecoveryMax");
            isDriftCar = source.getBoolean("isDriftCar");
            useWheelVectorDriftFriction = source.getBoolean("useWheelVectorDriftFriction");
            useSmoothDampTireFriction = source.getBoolean("useSmoothDampTireFriction");
            useInterpolatedDriftFriction = source.getBoolean("useInterpolatedDriftFriction");
            useDynamicForwardFriction = source.getBoolean("useDynamicForwardFriction");
            autoHandbrake = source.getBoolean("autoHandbrake");
            useCustomMassIncrease = source.getBoolean("useCustomMassIncrease");
            alwaysSideFriction = source.getBoolean("alwaysSideFriction");
            applyArcadeForceToCustomVector = source.getBoolean("applyArcadeForceToCustomVector");
            useCustomDriftSteer = source.getBoolean("useCustomDriftSteer");
            driftWheelsActive = source.getBoolean("driftWheelsActive");
            horsePower = source.getFloat("horsePower");
            maxMPH = source.getFloat("maxMPH");
            driftAbility = source.getFloat("driftAbility");
            donutPower = source.getFloat("donutPower");
            driftSideFriction = source.getFloat("driftSideFriction");
            donutSideFriction = source.getFloat("donutSideFriction");
            driftAngularFriction = source.getFloat("driftAngularFriction");
            handbrakeAngularFriction = source.getFloat("handbrakeAngularFriction");
            maxDriftGauge = source.getFloat("maxDriftGauge");
            driftPowerScale = source.getFloat("driftPowerScale");
            forwardDriftPowerScale = source.getFloat("forwardDriftPowerScale");
            tractionControl = source.getFloat("tractionControl");
            stockTractionControl = source.getFloat("stockTractionControl", tractionControl);
            handbrakeTorque = source.getFloat("handbrakeTorque");
            brakeTorque = source.getFloat("brakeTorque");
            awdTorqueSplitToRear = source.getFloat("awdTorqueSplitToRear");
            rwdTorqueSplitToFront = source.getFloat("rwdTorqueSplitToFront");
            fwdTorqueSplitToRear = source.getFloat("fwdTorqueSplitToRear");
            minRearSideFriction = source.getFloat("minRearSideFriction");
            maxRearSideFriction = source.getFloat("maxRearSideFriction");
            minFrontSideFriction = source.getFloat("minFrontSideFriction");
            maxFrontSideFriction = source.getFloat("maxFrontSideFriction");
            wheelFrictionInterpolationTime = source.getFloat("wheelFrictionInterpolationTime");
            minRearForwardFriction = source.getFloat("minRearForwardFriction");
            maxRearForwardFriction = source.getFloat("maxRearForwardFriction");
            minFrontForwardFriction = source.getFloat("minFrontForwardFriction");
            maxFrontForwardFriction = source.getFloat("maxFrontForwardFriction");
            downForce = source.getFloat("downForce");
            minDownForce = source.getFloat("minDownForce");
            simulationForceMin = source.getFloat("simulationForceMin");
            simulationForceMax = source.getFloat("simulationForceMax");
            arcadeForceMin = source.getFloat("arcadeForceMin");
            arcadeForceMax = source.getFloat("arcadeForceMax");
            arcadeStartMPH = source.getFloat("arcadeStartMPH");
            arcadeEndMPH = source.getFloat("arcadeEndMPH");
            sideFrictionMin = source.getFloat("sideFrictionMin");
            sideFrictionMax = source.getFloat("sideFrictionMax");
            angularFrictionY = source.getFloat("angularFrictionY");
            angularFrictionXZ = source.getFloat("angularFrictionXZ");
            airDrag = source.getFloat("airDrag");
            throttleSpeed = source.getFloat("throttleSpeed");
            steerSpeed = source.getFloat("steerSpeed");
            wheelReturnSpeed = source.getFloat("wheelReturnSpeed");
            massIncrease = source.getFloat("massIncrease");
            driftAngle = source.getFloat("driftAngle");
            driftAngleInterpolation = source.getFloat("driftAngleInterpolation");
            driftAngleInterpolationWhenDriving = source.getFloat("driftAngleInterpolationWhenDriving");
            cachedGaugeTime = source.getFloat("cachedGaugeTime");
            maxSteerAngle = source.getFloat("maxSteerAngle");
            steerScaleAtHighSpeed = source.getFloat("steerScaleAtHighSpeed");
            steerScaleWhileDrifting = source.getFloat("steerScaleWhileDrifting");
            driftCounterSteerScale = source.getFloat("driftCounterSteerScale");
            reverseEntryMaxFriction = source.getFloat("reverseEntryMaxFriction");
            escapeFromNookForce = source.getFloat("escapeFromNookForce");
            extraBrakePower = source.getFloat("extraBrakePower");
            extraBrakePowerUpgrade = source.getFloat("extraBrakePowerUpgrade");
            sideFrictionInterpolation = source.getFloat("sideFrictionInterpolation");
            ackermanAngle = source.getFloat("ackermanAngle");
            antiRollFrontHorizontal = source.getFloat("antiRollFrontHorizontal");
            antiRollRearHorizontal = source.getFloat("antiRollRearHorizontal");
            antiRollVertical = source.getFloat("antiRollVertical");
            steerHelperAngularVelStrength = source.getFloat("steerHelperAngularVelStrength");
            steerHelperLinearVelStrength = source.getFloat("steerHelperLinearVelStrength");
            driftSteerAngular = source.getFloat("driftSteerAngular");
            driftSteerLinear = source.getFloat("driftSteerLinear");
            handbrakeSteerAngular = source.getFloat("handbrakeSteerAngular");
            steerAssistMinMPH = source.getFloat("steerAssistMinMPH");
            frontCamberTuning = source.getFloat("frontCamberTuning");
            rearCamberTuning = source.getFloat("rearCamberTuning");
        }
    }

    static final class Engine {
        int numGears, gearWaitTime;
        boolean useCustomGearSpeeds;
        float horsePowerScale, torqueScale, engineTorque, horsepower, rpmGaugeEnginePercent;
        float rpmGaugeMPHPercent, rpmGaugeWheelPercent, shiftUpSpeedScale, finalDriveRatio, rpm;
        float engineRPM, maxRPM, minRPM, rpmScale, maxReverseSpeed, shiftUpRPM, bounceBackRPM;
        float bounceBack, bounceBackDamping, rpmEaseSpeed, gearChangeTimeMilliseconds;
        float engineRPMGearChangeScale, launchRPM;
        float[] gearRatios, gearSpeeds;
        Curve powerCurve, torqueCurve;

        void read(JsonValue source) {
            numGears = source.getInt("numGears");
            gearWaitTime = source.getInt("gearWaitTime");
            useCustomGearSpeeds = source.getBoolean("useCustomGearSpeeds");
            horsePowerScale = source.getFloat("horsePowerScale");
            torqueScale = source.getFloat("torqueScale");
            engineTorque = source.getFloat("engineTorque");
            horsepower = source.getFloat("horsepower");
            rpmGaugeEnginePercent = source.getFloat("rpmGaugeEnginePercent");
            rpmGaugeMPHPercent = source.getFloat("rpmGaugeMPHPercent");
            rpmGaugeWheelPercent = source.getFloat("rpmGaugeWheelPercent");
            shiftUpSpeedScale = source.getFloat("shiftUpSpeedScale");
            finalDriveRatio = source.getFloat("finalDriveRatio");
            rpm = source.getFloat("rpm");
            engineRPM = source.getFloat("engineRPM");
            maxRPM = source.getFloat("maxRPM");
            minRPM = source.getFloat("minRPM");
            rpmScale = source.getFloat("rpmScale");
            maxReverseSpeed = source.getFloat("maxReverseSpeed");
            shiftUpRPM = source.getFloat("shiftUpRPM");
            bounceBackRPM = source.getFloat("bounceBackRPM");
            bounceBack = source.getFloat("bounceBack");
            bounceBackDamping = source.getFloat("bounceBackDamping");
            rpmEaseSpeed = source.getFloat("rpmEaseSpeed");
            gearChangeTimeMilliseconds = source.getFloat("gearChangeTimeMilliseconds");
            engineRPMGearChangeScale = source.getFloat("engineRPMGearChangeScale");
            launchRPM = source.getFloat("launchRPM", 0);
            if (launchRPM != 0 && !(launchRPM > minRPM && launchRPM < maxRPM))
                throw new IllegalArgumentException("Launch RPM outside engine speed range");
            gearRatios = source.require("gearRatios").asFloatArray();
            gearSpeeds = source.require("gearSpeeds").asFloatArray();
            powerCurve = Curve.read(source.require("powerCurve"));
            torqueCurve = Curve.read(source.require("torqueCurve"));
        }
    }

    static final class Drift {
        boolean autoTransition;
        float driftForceEase, driftMinPower, driftTransitionScale, slowDriftThreshold;
        float slowDriftPowerScale, driftMinMPH, inertiaDriftMinMPH, pressureDriftMinMPH;
        float driftDamperTime, pressureScale, inertiaScale, maxPressure, maxInertia;
        float extraDriftTorque, inertiaDamper, pressureDamper, driftDamper, extraHorsepowerMax;
        float extraHorsepowerMin, brakeScale, driftWheelUpgradeScale;

        void read(JsonValue source) {
            autoTransition = source.getBoolean("autoTransition");
            driftForceEase = source.getFloat("driftForceEase");
            driftMinPower = source.getFloat("driftMinPower");
            driftTransitionScale = source.getFloat("driftTransitionScale");
            slowDriftThreshold = source.getFloat("slowDriftThreshold");
            slowDriftPowerScale = source.getFloat("slowDriftPowerScale");
            driftMinMPH = source.getFloat("driftMinMPH");
            inertiaDriftMinMPH = source.getFloat("inertiaDriftMinMPH");
            pressureDriftMinMPH = source.getFloat("pressureDriftMinMPH");
            driftDamperTime = source.getFloat("driftDamperTime");
            pressureScale = source.getFloat("pressureScale");
            inertiaScale = source.getFloat("inertiaScale");
            maxPressure = source.getFloat("maxPressure");
            maxInertia = source.getFloat("maxInertia");
            extraDriftTorque = source.getFloat("extraDriftTorque");
            inertiaDamper = source.getFloat("inertiaDamper");
            pressureDamper = source.getFloat("pressureDamper");
            driftDamper = source.getFloat("driftDamper");
            extraHorsepowerMax = source.getFloat("extraHorsepowerMax");
            extraHorsepowerMin = source.getFloat("extraHorsepowerMin");
            brakeScale = source.getFloat("brakeScale");
            driftWheelUpgradeScale = source.getFloat("driftWheelUpgradeScale");
        }
    }

    static final class Wheel {
        boolean SPECIAL_OFFROAD_WHEEL;
        float activeWheelDamping, idleWheelDamping, changeDirectionWheelDamping;
        float steepHillFrictionScale, waterFrictionScale, steepHillDrag, steepHillAngle;
        float donutFriction, handbrakeFriction, slipRatio;

        void read(JsonValue source) {
            SPECIAL_OFFROAD_WHEEL = source.getBoolean("SPECIAL_OFFROAD_WHEEL");
            activeWheelDamping = source.getFloat("activeWheelDamping");
            idleWheelDamping = source.getFloat("idleWheelDamping");
            changeDirectionWheelDamping = source.getFloat("changeDirectionWheelDamping");
            steepHillFrictionScale = source.getFloat("steepHillFrictionScale");
            waterFrictionScale = source.getFloat("waterFrictionScale");
            steepHillDrag = source.getFloat("steepHillDrag");
            steepHillAngle = source.getFloat("steepHillAngle");
            donutFriction = source.getFloat("donutFriction");
            handbrakeFriction = source.getFloat("handbrakeFriction");
            slipRatio = source.getFloat("slipRatio");
        }
    }

    static final class Upgrade {
        boolean driftWheels;
        float totalHorsepower, totalTorque, rpmBoost, rpmPercentBoost, totalMPH;
        float horsepowerScaleThreshold, horsepowerScaleMaxHP, maxHorsepowerScale;
        float minHorsepowerScale;

        void read(JsonValue source) {
            driftWheels = source.getBoolean("driftWheels");
            totalHorsepower = source.getFloat("totalHorsepower");
            totalTorque = source.getFloat("totalTorque");
            rpmBoost = source.getFloat("rpmBoost");
            rpmPercentBoost = source.getFloat("rpmPercentBoost");
            totalMPH = source.getFloat("totalMPH");
            horsepowerScaleThreshold = source.getFloat("horsepowerScaleThreshold");
            horsepowerScaleMaxHP = source.getFloat("horsepowerScaleMaxHP");
            maxHorsepowerScale = source.getFloat("maxHorsepowerScale");
            minHorsepowerScale = source.getFloat("minHorsepowerScale");
        }
    }

    static final class Turbo {
        boolean usePSI, usePercentage;
        float maxRPM, maxPressure, PSI, pressureCoefficient, maxHorsepower, maxTorque;
        float powerIncreasePercentage, torqueIncreasePercentage, speed, friction, pressureDamper;
        float rpm, pressure, rpmScale, currentHorsepowerOutput2, currentTorqueOutput2;

        void read(JsonValue source) {
            usePSI = source.getBoolean("usePSI");
            usePercentage = source.getBoolean("usePercentage");
            maxRPM = source.getFloat("maxRPM");
            maxPressure = source.getFloat("maxPressure");
            PSI = source.getFloat("PSI");
            pressureCoefficient = source.getFloat("pressureCoefficient");
            maxHorsepower = source.getFloat("maxHorsepower");
            maxTorque = source.getFloat("maxTorque");
            powerIncreasePercentage = source.getFloat("powerIncreasePercentage");
            torqueIncreasePercentage = source.getFloat("torqueIncreasePercentage");
            speed = source.getFloat("speed");
            friction = source.getFloat("friction");
            pressureDamper = source.getFloat("pressureDamper");
            rpm = source.getFloat("rpm");
            pressure = source.getFloat("pressure");
            rpmScale = source.getFloat("rpmScale");
            currentHorsepowerOutput2 = source.getFloat("currentHorsepowerOutput2");
            currentTorqueOutput2 = source.getFloat("currentTorqueOutput2");
        }
    }
}
