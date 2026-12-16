package com.genius.drivers.audio;

import java.util.ArrayDeque;
import java.util.Random;

/** Stock exhaust timing. Updated after the powertrain at the fixed simulation rate. */
final class Exhaust {
    private final float ratedHp, volumeScale;
    private final Random random;
    private final ArrayDeque<Burst> queue = new ArrayDeque<>();
    private int gear, releaseSteps;
    private float heat = 30, fuel, active, delay;

    static final class Burst {
        final float volume, pitch, duration, delay;
        Burst(float volume, float pitch, float duration, float delay) {
            this.volume = volume;
            this.pitch = pitch;
            this.duration = duration;
            this.delay = delay;
        }
    }

    Exhaust(float ratedHp, Random random) {
        this.ratedHp = ratedHp;
        this.random = random;
        volumeScale = .6f * Math.min(1, .6f + (ratedHp - 275) * (1f / 425) * (1f - .6f));
    }

    void reset() {
        gear = releaseSteps = 0;
        heat = 30;
        fuel = active = delay = 0;
        queue.clear();
    }

    Burst step(float dt, float outputHp, float rpmScale, float throttle, int currentGear) {
        if (ratedHp < 275) return null;
        float energy = dt * outputHp * .1f;
        if (throttle > .5f) {
            float burn = energy * throttle;
            if (heat <= 100 + ratedHp * .01f) heat += burn;
            heat *= ratedHp < 400 ? .99975f : .9975f;
            if (fuel <= 100) fuel += throttle * (energy * (ratedHp / 9000f + 1.02f));
            if (fuel > 0) fuel -= burn;
        } else {
            heat += (20 - heat) * .005f;
            if (fuel <= 100 && rpmScale > .45f) fuel += energy * 3.1f;
            if (++releaseSteps == 10 && heat > 90 && fuel > 90 && active <= 0 && delay <= 0) {
                int count = random.nextFloat() > .9f ? 2 : 1;
                for (int i = 0; i < count; ++i) {
                    enqueue(.75f + .25f * random.nextFloat(), .9f + (1.1f - .9f) * random.nextFloat());
                }
            }
            // The native counter wraps in the low-throttle branch only.
            if (releaseSteps >= 11) releaseSteps = 0;
        }
        fuel *= .9975f;
        if (currentGear != gear && fuel > 20 && heat > 90 && active <= 0 && delay <= 0
                && random.nextFloat() > .75f) {
            enqueue(1, 1);
        }
        gear = currentGear;
        Burst event = null;
        if (active <= 0 && delay <= 0 && !queue.isEmpty()) {
            event = queue.removeFirst();
            active = event.duration;
            delay = event.delay;
        }
        if (active > 0) active -= dt;
        if (delay > 0) delay -= dt;
        return event;
    }

    private void enqueue(float volume, float pitch) {
        queue.addLast(new Burst(volume * volumeScale, pitch,
                .07f + .07f * random.nextFloat(), .07f + .07f * random.nextFloat()));
    }
}
