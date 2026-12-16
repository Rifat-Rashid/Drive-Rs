package com.genius.drivers;

import java.util.function.IntConsumer;

/** Display requests do not change the simulation timestep. */
public final class FrameRate {
    private final IntConsumer request;
    public final boolean highSupported;
    private int target;

    FrameRate(boolean highSupported, IntConsumer request) {
        this.highSupported=highSupported;
        this.request=request;
    }

    public int target() { return target; }

    public void select(int choice) {
        int next=choice==120 && highSupported ? 120 : 60;
        if (next==target) return;
        target=next;
        request.accept(next);
    }
}
