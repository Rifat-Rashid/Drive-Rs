package com.genius.drivers.audio;

import java.util.ArrayDeque;
import java.util.Random;

/** Exhaust timing. Updated after the powertrain at the fixed simulation rate. */
final class Exhaust {
    static final float MIN_HP = 275;
    private final float ratedHp, volumeScale;
    private final int level;
    private final Random random;
    private final ArrayDeque<Burst> queue = new ArrayDeque<>();
    private int gear, releaseSteps;
    private float heat = 30, fuel, active, delay;

    static final class Burst {
        final float volume, pitch, duration, delay;
        final boolean clattering;
        Burst(float volume, float pitch, float duration, float delay, boolean clattering) {
            this.volume = volume;
            this.pitch = pitch;
            this.duration = duration;
            this.delay = delay;
            this.clattering = clattering;
        }
    }

    Exhaust(float ratedHp, Random random) {
        this(ratedHp, random, 0);
    }

    Exhaust(float ratedHp, Random random, int level) {
        this.ratedHp = ratedHp;
        this.random = random;
        this.level = level;
        volumeScale = (level > 0 ? 1 : .6f) * Math.min(1, .6f + (ratedHp - MIN_HP) * (1f / 425) * (1f - .6f));
    }

    void reset() {
        gear = releaseSteps = 0;
        heat = 30;
        fuel = active = delay = 0;
        queue.clear();
    }

    Burst step(float dt, float outputHp, float rpmScale, float throttle, int currentGear) {
        if (ratedHp < MIN_HP) return null;
        float energy = dt * outputHp * .1f;
        if (throttle > .5f) {
            float burn = energy * throttle;
            if (heat <= 100 + ratedHp * .01f + level) heat += burn;
            heat *= ratedHp < 400 ? .99975f : .9975f;
            if (fuel <= 100) fuel += throttle * (energy * (ratedHp / 9000f + 1.02f + level * .01f));
            if (fuel > 0) fuel -= burn;
        } else {
            heat += (20 - heat) * .005f;
            if (fuel <= 100 && rpmScale > .45f) fuel += energy * 3.1f;
            if (++releaseSteps == 10 && heat > 90 && fuel > 90 && active <= 0 && delay <= 0) {
                release();
            }
            // The native counter wraps in the low-throttle branch only.
            if (releaseSteps >= 11) releaseSteps = 0;
        }
        fuel *= .9975f;
        if (currentGear != gear && fuel > (level > 0 ? 10 : 20) && heat > 90 && active <= 0 && delay <= 0
                && random.nextFloat() > (level > 0 ? .25f : .75f)) {
            enqueue(1, 1, false);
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

    private void release() {
        if (level > 0 && random.nextFloat() > .77f) {
            int count = 7 + random.nextInt(4);
            for (int i = 0; i < count; ++i) enqueue(range(.6f, .9f), range(.9f, 1.2f), true);
        } else {
            int count = (level > 0 ? 2 : 1) + (random.nextFloat() > .9f ? 1 : 0);
            for (int i = 0; i < count; ++i) enqueue(range(.75f, 1), range(.9f, 1.1f), false);
        }
    }

    private float range(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }

    private void enqueue(float volume, float pitch, boolean clattering) {
        float minimum = clattering ? .06f : .07f;
        queue.addLast(new Burst(volume * (clattering ? volumeScale * .4f : volumeScale), pitch,
                range(minimum, 2 * minimum), range(minimum, 2 * minimum), clattering));
    }
}
