package com.genius.drivers.audio;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.AudioDevice;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.simulation.SuperDriftController;
import com.genius.drivers.surfaces.SurfaceSystem;
import com.genius.drivers.surfaces.SurfaceSystem.Surface;

import java.util.Random;

/** Owns the local player's PCM stream. All blocking device I/O stays off the render thread. */
public final class EngineAudio implements Disposable {
    private final EngineMixer mixer;
    private final WaterAudio surf=new WaterAudio();
    private final Thread worker;
    private boolean paused, ready, closed;
    private boolean fixed, skidding, dirt, nextDirt, water;
    private float accelerator;

    public EngineAudio(String id) {
        this(id, null);
    }

    /** Use the fitted vehicle so previewing a part cannot change the driving mix. */
    public EngineAudio(JsonValue vehicle) {
        this(vehicle.getString("id"), vehicle.get("upgrade"));
    }

    private EngineAudio(String id, JsonValue upgrade) {
        FileHandle root = Gdx.files.internal("local/audio");
        JsonReader reader = new JsonReader();
        JsonValue data = reader.parse(root.child("engines.json"));
        JsonValue effects = reader.parse(root.child("effects.json"));
        FileHandle parts = root.parent().child("audio27/parts.json");
        JsonValue bank = upgrade != null && upgrade.has("fittedHorsepower") && parts.exists()
                ? reader.parse(parts) : null;
        mixer = new EngineMixer(root, data, id, new Random(), effects, bank, upgrade);
        worker = new Thread(this::play, "Engine audio");
        worker.setDaemon(true);
        worker.start();
    }

    public synchronized void reset() {
        fixed = skidding = dirt = nextDirt = water = false;
        accelerator = 0;
        mixer.resetEffects();
        surf.stop();
    }

    /** Contact and audio use the same entry event, regardless of the frame rate. */
    public synchronized void splash(boolean nearWater,float energy) {
        if (!closed && !paused) surf.step(nearWater,energy,SuperDriftController.FIXED_SECONDS);
    }

    /** Player contact entry. Supply the other collider layer, impulse in N s, speed in m/s. */
    public synchronized void impact(int layer, float impulse, float speed) {
        if (!paused && !closed) mixer.impact(layer, impulse, speed, System.nanoTime());
    }

    /** Load only the selected cue at challenge start, outside the audio thread's lock. */
    public void prepareExplosion() {
        FileHandle root = Gdx.files.internal("local");
        FileHandle file = root.child("audio27/challenge.json");
        if (file.exists()) mixer.prepareExplosion(root, new JsonReader().parse(file));
    }

    public synchronized void explosion() {
        if (!paused && !closed) mixer.explosion();
    }

    /** Called after the controller's fixed step. Tire classification uses its preceding hit. */
    public synchronized void step(SuperDriftController driver, SurfaceSystem surfaces, float rawThrottle) {
        fixed = true;
        accelerator = rawThrottle;
        dirt = nextDirt;
        skidding = surfaces.skidLevel() >= .15f;
        int soft = 0;
        water = false;
        for (int i = 0; i < mixer.wheels; ++i) {
            Surface hit = surfaces.contact(i);
            if (hit == null) continue;
            if (hit.water) water = true;
            if (hit.offRoad && (mixer.awd || i == mixer.rearLeft || i == mixer.rearRight)) ++soft;
        }
        nextDirt = mixer.isOffRoad(soft);
        mixer.exhaust(SuperDriftController.FIXED_SECONDS, driver.currentHorsepowerOutput(),
                driver.rpmScale(), driver.throttle(), driver.gear());
    }

    public void update(SuperDriftController driver, float delta) {
        update(driver, delta, null);
    }

    public synchronized void update(SuperDriftController driver, float delta, SurfaceSystem surfaces) {
        if (paused || closed || delta <= 0) return;
        float skid = surfaces == null ? 0 : surfaces.skidLevel();
        if (!fixed && surfaces != null) {
            Surface left = surfaces.contact(mixer.rearLeft), right = surfaces.contact(mixer.rearRight);
            dirt = left != null && left.offRoad && right != null && right.offRoad;
            water = (left != null && left.water) || (right != null && right.water);
        }
        mixer.update(driver.rpmScale(), driver.throttle(), driver.brake(), driver.mph(),
                driver.gear() == -1, skid, dirt, driver.groundedWheels() == 0, water,
                fixed ? skidding : skid >= .15f);
        if (mixer.voice != null) {
            float pedal = driver.gear() < 0 ? driver.brake() : driver.throttle();
            mixer.voice.drive(driver.rpm(), pedal, driver.gear(), driver.shifting(),
                    driver.turboRpmScale(), driver.turboPressure());
        } else {
            mixer.turbo(driver.turboRpmScale(), driver.turboPressure(), driver.turboTimeAtMaxPressure(),
                    fixed ? accelerator : driver.throttle());
        }
        if (!ready) {
            ready = true;
            notifyAll();
        }
    }

    public synchronized void pause() { paused = true; surf.stop(); }

    public synchronized void resume() {
        paused = false;
        notifyAll();
    }

    private void play() {
        AudioDevice device = null;
        try {
            float[] mix = new float[512];
            boolean mono = mixer.voice == null;
            short[] center = new short[mix.length];
            short[] samples = mono ? center : new short[2 * mix.length];
            synchronized (this) {
                while (!ready && !closed) wait();
                if (closed) return;
            }
            device = Gdx.audio.newAudioDevice(EngineMixer.RATE, mono);
            while (true) {
                synchronized (this) {
                    if (paused && !closed) {
                        device.pause();
                        while (paused && !closed) wait();
                        if (!closed) device.resume();
                    }
                    if (closed) return;
                    mixer.render(mix, center);
                    if (!mono) mixer.voice.stereo(center, samples);
                }
                device.writeSamples(samples, 0, samples.length);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException failure) {
            Gdx.app.error("EngineAudio", "Could not stream engine audio", failure);
        } finally {
            if (device != null) device.dispose();
        }
    }

    @Override public void dispose() {
        synchronized (this) {
            closed = true;
            surf.dispose();
            notifyAll();
        }
        try {
            worker.join(500);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
