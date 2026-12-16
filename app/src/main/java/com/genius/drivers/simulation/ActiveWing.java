package com.genius.drivers.simulation;

import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleState;

/**
 * Active rear wing and lower spoiler on the Veyron Super Sport.
 * The October 2010 Super Sport data supplies the automatic deployment speed,
 * panel angles and drag coefficients. The separate speed-key setting is manual
 * on the road car and is outside this automatic controller.
 *
 * The 140 km/h return threshold, 200 km/h brake threshold and 0.40 s airbrake
 * stroke are adapted from Bugatti's 2005 Veyron description. The pedal threshold,
 * normal stroke times, 270 mm travel and easing are game estimates.
 */
public final class ActiveWing {
    private static final float DEPLOY = 180f / 3.6f;
    private static final float RETRACT = 140f / 3.6f;
    private static final float AIRBRAKE = 200f / 3.6f;
    private static final float BRAKE_SECONDS = .40f;
    private static final float STOWED_CD = .388f, HANDLING_CD = .471f, BRAKE_CD = .695f;

    // Sea-level air density (kg/m³) and estimated Veyron frontal area (m²).
    private static final float HALF_RHO_AREA = .5f * 1.225f * 2.07f;
    private static final float REAR_ARM = 1.355f - .2168f; // COM to rear axle, metres

    private boolean handling;
    private float liftStroke, brakeStroke;

    public static boolean supports(String id) {
        return "VeyronSS".equals(id);
    }

    public void reset() {
        handling = false;
        liftStroke = brakeStroke = 0;
    }

    /** Showroom only. Stage 0 stows, 1 deploys and 2 demonstrates the airbrake. */
    public void preview(int stage, float dt) {
        if (stage < 0 || stage > 2) throw new IllegalArgumentException("Invalid wing stage");
        handling = false;
        move(stage != 0, stage == 2, dt);
    }

    private void move(boolean extend, boolean airbrake, float dt) {
        if (!(dt > 0)) return;
        float seconds = airbrake ? BRAKE_SECONDS : .65f;
        liftStroke = extend ? Math.min(1, liftStroke + dt / seconds)
                : Math.max(0, liftStroke - dt / .80f);
        brakeStroke = airbrake ? Math.min(1, brakeStroke + dt / BRAKE_SECONDS)
                : Math.max(0, brakeStroke - dt / BRAKE_SECONDS);
    }

    private static float eased(float t) {
        return t * t * (3 - 2 * t);
    }

    public float rise() { return .27f * eased(liftStroke); }
    public float spoilerDegrees() { return 27 * eased(liftStroke); }
    public float wingDegrees() { return eased(liftStroke) * (18 + 37 * eased(brakeStroke)); }

    /** Whole-car drag follows the moving surfaces, including intermediate positions. */
    public float cd() {
        float deployed = HANDLING_CD + (BRAKE_CD - HANDLING_CD) * eased(brakeStroke);
        return STOWED_CD + (deployed - STOWED_CD) * eased(liftStroke);
    }

    /** Add forces after the main controller. Speed is signed m/s, brake is 0..1, dt is seconds. */
    public void step(DriveCommand command, VehicleState state, float forwardSpeed, float brake, float dt) {
        if (!(dt > 0) || !Float.isFinite(forwardSpeed)) return;
        if (forwardSpeed >= DEPLOY) handling = true;
        else if (forwardSpeed < RETRACT) handling = false;
        move(handling, forwardSpeed > AIRBRAKE && brake >= .5f, dt);

        float pressureArea = HALF_RHO_AREA * forwardSpeed * forwardSpeed;
        float drag = Math.copySign(pressureArea * cd(), forwardSpeed);
        // BodyControl already supplies the chassis load. Estimate only the extra
        // load at the rear axle. At 375 km/h, .060 adds ~825 N to the rear's
        // 58% share of ~3650 N, near the earlier Veyron's 300 kgf brake figure.
        float load = forwardSpeed > 0
                ? pressureArea * eased(liftStroke) * (.012f + .048f * eased(brakeStroke)) : 0;

        // Rotate local (0, -load, -drag) and the rear load's pitch moment
        // into the simulation frame. Whole-car drag acts through the COM.
        float x = state.qx, y = state.qy, z = state.qz, w = state.qw;
        command.forceX -= 2 * (x*y - w*z) * load + 2 * (x*z + w*y) * drag;
        command.forceY -= (1 - 2 * (x*x + z*z)) * load + 2 * (y*z - w*x) * drag;
        command.forceZ -= 2 * (y*z + w*x) * load + (1 - 2 * (x*x + y*y)) * drag;
        float pitch = -REAR_ARM * load;
        command.torqueX += (1 - 2 * (y*y + z*z)) * pitch;
        command.torqueY += 2 * (x*y + w*z) * pitch;
        command.torqueZ += 2 * (x*z - w*y) * pitch;
    }
}
