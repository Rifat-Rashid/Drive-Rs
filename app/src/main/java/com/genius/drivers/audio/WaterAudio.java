package com.genius.drivers.audio;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Sound;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Disposable;

/** A single splash for an axle pair. Load only on approach to an Enhanced shore. */
final class WaterAudio implements Disposable {
    private Sound wash,splash;
    private boolean prepared,playing;
    private float cooldown;

    private static Sound load(String name) {
        FileHandle file=Gdx.files.internal("local/coast/"+name);
        return file.exists()?Gdx.audio.newSound(file):null;
    }

    void step(boolean nearWater,float energy,float dt) {
        if (!nearWater) {
            if (playing) stop();
            return;
        }
        if (!prepared) {
            wash=load("wash.ogg");
            splash=load("splash.ogg");
            prepared=true;
        }
        if (!entry(energy,dt)) return;
        Sound sound=energy>=.55f?splash:wash;
        if (sound!=null) {
            sound.play(.18f+.62f*energy,.94f+.12f*energy,0);
            playing=true;
        }
    }

    boolean entry(float energy,float dt) {
        cooldown=Math.max(0,cooldown-dt);
        if (cooldown>0 || energy<.08f) return false;
        cooldown=energy>=.55f ? 1.2f : .68f;
        return true;
    }

    void stop() {
        if (playing) {
            if (wash!=null) wash.stop();
            if (splash!=null) splash.stop();
        }
        cooldown=0;
        playing=false;
    }

    @Override public void dispose() {
        if (wash!=null) wash.dispose();
        if (splash!=null) splash.dispose();
    }
}
