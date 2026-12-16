package com.genius.drivers.audio;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.audio.Music;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import java.util.Random;

/** Stream a single active clip. Repeated entries are intentional playlist weights. */
public final class MenuMusic implements Disposable {
    private static final String BASE="local/music/";
    private final JsonValue lists=new JsonReader().parse(Gdx.files.internal(BASE+"playlist.json"));
    private final Random random=new Random();
    private final Preferences preferences;
    private Music track;
    private boolean garage;

    public MenuMusic(Preferences preferences) {
        this.preferences=preferences;
    }

    static String pick(JsonValue playlist,Random random,int count) {
        JsonValue pool=playlist.require(random.nextBoolean()?"second":"first");
        String choice=pool.getString(random.nextInt(pool.size));
        return count==0 ? playlist.require("second").getString(0) : choice;
    }

    public void enter(boolean garage) {
        stop();
        this.garage=garage;
        JsonValue playlist=lists.require(garage?"garage":"home");
        int count=preferences.getInteger("music.count",0);
        String name=pick(playlist,random,count);
        track=Gdx.audio.newMusic(Gdx.files.internal(BASE+name+".ogg"));
        track.setLooping(true);
        track.setVolume(playlist.getFloat("volume"));
        track.play();
        preferences.putInteger("music.count",count+1).flush();
    }

    public boolean playing() { return track!=null && track.isPlaying(); }

    public void toggle() {
        if (playing()) stop();
        else enter(garage);
    }

    public void stop() {
        if (track==null) return;
        track.stop();
        track.dispose();
        track=null;
    }
    @Override public void dispose() { stop(); }
}
