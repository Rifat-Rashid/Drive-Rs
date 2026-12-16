package com.genius.drivers.physics;

/** Enhanced wet pavement response for both axes of the tire force curve. */
final class RoadGrip {
    private static final float DAMP = .15f;

    private RoadGrip() {}

    static float scale(float wetness) {
        if (!(wetness > 0)) return 1;
        // Blend through the dry edge without a step in tire force.
        if (wetness < DAMP) return 1 - .03f * (wetness / DAMP);
        if (wetness >= 1) return .93f;
        return .97f - .04f * ((wetness - DAMP) / (1 - DAMP));
    }
}
