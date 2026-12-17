package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.glutils.ShaderProgram;

/** Enhanced outdoor wind. Match known cutout atlases, never generic transparency. */
final class FoliageWind {
    // Bits 0–20 are reserved for imported material and vehicle flags. The three
    // outdoor vertex shaders use the same classification and world-space waves.
    static final int LEAVES=1<<21, CYPRESS=2<<21, CARD=3<<21, BIRCH=4<<21, OAK=5<<21;
    static final int GRASS=6<<21, NEAR=1<<24, FAR=1<<25;
    // Type 6 carries instanced roots. Type 3 carries a compact pair of tree views.
    static final int DETAIL=1<<27;

    private FoliageWind() {}

    static boolean isCard(int mode) {
        int type=mode&(7<<21);
        return type==CARD || type==BIRCH || type==OAK;
    }

    static int mode(String texture) {
        switch (texture) {
            case "2b03d1b102c6f2132f24.png":
            case "540d95e4765de6c8430c.png":
            case "66e20c854dc5a7963abb.png":
            case "a326546dc84bfa65060c.png":
            case "cf27cc5362f220b63e67.png":
            case "e21077addb536cb22238.png":
                return LEAVES;
            case "b502264ad7815ce1ffd1.png":
                return CYPRESS;
            case "510d4709b1165ba67eca.png":
            case "c5764a2d8420d1e1f57c.png":
            case "b150308b2f61faaa70fc.png":
                return CARD;
            case "2af67adca81c34887e54.png":
                return BIRCH;
            case "6de89708779b84a634dc.png":
            case "79111c60ce70eba21f65.png":
                return OAK;
            default:
                return 0;
        }
    }

    static float strength(float storm,float rain) {
        return .85f+.98f*storm+.23f*rain;
    }

    static void bind(ShaderProgram shader,WeatherCycle weather) {
        bind(shader,weather,weather.landscape);
    }

    static void bind(ShaderProgram shader,WeatherCycle weather,LandscapeSettings options) {
        float wind=options.enabled && !options.wind?0:strength(weather.storm,weather.rain);
        shader.setUniformf("u_wind",weather.phase*6.2831853f,wind);
        shader.setUniformf("u_grove",options.enabled?1f:0f,
                options.enabled && options.grass==LandscapeSettings.HIGH?1f:0f,
                options.enabled && options.trees?1f:0f);
    }
}
