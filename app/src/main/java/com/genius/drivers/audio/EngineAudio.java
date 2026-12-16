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
    private final Thread worker;
    private boolean paused, ready, closed;

    public EngineAudio(String id) {
        FileHandle root = Gdx.files.internal("local/audio");
        JsonValue data = new JsonReader().parse(root.child("engines.json"));
        mixer = new EngineMixer(root, data, id, new Random());
        worker = new Thread(this::play, "Engine audio");
        worker.setDaemon(true);
        worker.start();
    }

    public void update(SuperDriftController driver, float delta) {
        update(driver, delta, null);
    }

    public synchronized void update(SuperDriftController driver, float delta, SurfaceSystem surfaces) {
        if (paused || closed || delta <= 0) return;
        float skid = 0;
        boolean dirt = false, water = false;
        if (surfaces != null) {
            skid = surfaces.skidLevel();
            Surface left = surfaces.contact(mixer.rearLeft), right = surfaces.contact(mixer.rearRight);
            dirt = left != null && left.offRoad && right != null && right.offRoad;
            water = (left != null && left.water) || (right != null && right.water);
        }
        mixer.update(driver.rpmScale(), driver.throttle(), driver.brake(), driver.mph(),
                driver.gear() == -1, skid, dirt, driver.groundedWheels() == 0, water);
        if (!ready) {
            ready = true;
            notifyAll();
        }
    }

    public synchronized void pause() { paused = true; }

    public synchronized void resume() {
        paused = false;
        notifyAll();
    }

    private void play() {
        AudioDevice device = null;
        try {
            float[] mix = new float[512];
            short[] samples = new short[mix.length];
            synchronized (this) {
                while (!ready && !closed) wait();
                if (closed) return;
            }
            device = Gdx.audio.newAudioDevice(EngineMixer.RATE, true);
            while (true) {
                synchronized (this) {
                    if (paused && !closed) {
                        device.pause();
                        while (paused && !closed) wait();
                        if (!closed) device.resume();
                    }
                    if (closed) return;
                    mixer.render(mix, samples);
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
            notifyAll();
        }
        try {
            worker.join(500);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
