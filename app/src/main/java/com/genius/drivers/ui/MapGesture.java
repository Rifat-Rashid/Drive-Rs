package com.genius.drivers.ui;

/** Full-map touches in bottom-up HUD coordinates. Recognize pairs in the input
 * callbacks so two taps delivered during the same render frame still count. */
final class MapGesture {
    enum Result { NONE, PLACE, CLEAR, CONTROL }
    private static final long DOUBLE_NS=330_000_000L, HOLD_NS=550_000_000L;
    private static final float DRAG=10, DOUBLE_RADIUS=26;
    private int finger=-1;
    private long down,firstUp;
    private boolean canvas,dragging,held,pending;
    float x,y;

    private boolean close(float px,float py,float radius) {
        float dx=px-x,dy=py-y;
        return dx*dx+dy*dy<=radius*radius;
    }

    void press(int pointer,float px,float py,boolean onMap,long now) {
        if (finger!=-1) return;
        pending=pending && onMap && now-firstUp<=DOUBLE_NS && close(px,py,DOUBLE_RADIUS);
        finger=pointer;
        x=px;
        y=py;
        down=now;
        dragging=held=false;
        canvas=onMap;
    }

    void drag(int pointer,float px,float py,EventMap.MapViewport viewport) {
        if (pointer!=finger || held || (!dragging && close(px,py,DRAG))) return;
        pending=false;
        dragging=true;
        if (canvas) viewport.move(px-x,y-py);
        x=px;
        y=py;
    }

    boolean hold(long now) {
        if (finger<0 || !canvas || dragging || held || now-down<HOLD_NS) return false;
        pending=false;
        held=true;
        return true;
    }

    Result release(int pointer,float px,float py,long now) {
        if (pointer!=finger) return Result.NONE;
        Result result=Result.NONE;
        if (dragging || held || !close(px,py,DRAG)) pending=false;
        else if (!canvas) result=Result.CONTROL;
        else if (hold(now)) result=Result.CLEAR;
        else if (now-down>DOUBLE_NS) pending=false;
        else if (pending) {
            pending=false;
            result=Result.PLACE;
        } else {
            pending=true;
            firstUp=now;
        }
        finger=-1;
        return result;
    }

    boolean singleTap(long now,boolean immediate) {
        if (finger!=-1 || !pending || (!immediate && now-firstUp<=DOUBLE_NS)) return false;
        pending=false;
        return true;
    }

    void cancel() {
        finger=-1;
        pending=false;
    }
}
