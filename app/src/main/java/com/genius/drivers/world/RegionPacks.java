package com.genius.drivers.world;

import com.badlogic.gdx.Gdx;

/** The southern pack adds a crossing to the base map and to Alpine terrain.
 * Expose its routes and travel destinations only with both regions present. */
public final class RegionPacks {
    private RegionPacks() {}

    public static boolean riviera() {
        return Gdx.files.internal("alpine/index.json").exists()
                && Gdx.files.internal("riviera/index.json").exists();
    }
}
