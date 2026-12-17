package com.genius.drivers.rendering;

/** Absolute simulation metres. The offline exclusion bake uses this exact class. */
final class MeadowLattice {
    static final int SIDE = 20, N = 24, PATCHES = 25, TILE = SIDE * PATCHES;
    static final int DIM = PATCHES * N, MASK = 257;

    private MeadowLattice() {}

    static int mix(int a) {
        a = (a ^ (a >>> 16)) * 0x7feb352d;
        a = (a ^ (a >>> 15)) * 0x846ca68b;
        return a ^ (a >>> 16);
    }

    // Preserve the old verge seed and jitter, including negative world cells.
    static int seed(int i, int j) {
        return mix(i * 0x9e3779b1 ^ j * 0x85ebca77);
    }

    static float position(int cell, int hash) {
        return (cell + .04f + (hash & 255) * (.92f / 255)) * (SIDE / (float)N);
    }
}
