package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Disposable;

/** Initial choice after an open-world spawn. Layout and input use the same reference canvas. */
public final class WorldPrompt implements Disposable {
    public enum Choice { NONE, RACE, ROAM }
    private static final float SCALE=.84f, HALF_GAP=362*SCALE, HALF_WIDTH=330*SCALE;
    private final MenuCanvas ui=new MenuCanvas();

    static float scale(float w,float h) {
        return (float)(Math.pow(w/1920,.75)*Math.pow(h/1080,.25));
    }

    static Choice hit(float width,float height,float x,float y) {
        float k=scale(width,height), dx=(x-width/2)/k;
        float dy=(y-height/2)/k-32;
        if (dy< -186*SCALE || dy>=214*SCALE || Math.abs(Math.abs(dx)-HALF_GAP)>HALF_WIDTH)
            return Choice.NONE;
        return dx<0 ? Choice.RACE : Choice.ROAM;
    }

    public Choice draw() {
        int width=Gdx.graphics.getWidth(),height=Gdx.graphics.getHeight();
        float k=scale(width,height)*SCALE, w=width/k,h=height/k,cx=w/2,y=h/2+32/SCALE-270;
        ui.begin(w,h);
        ui.shade(cx-1205,y,2410,540,.63f);
        ui.shade(cx-1200,y,2400,50,.5f);
        ui.text("title","WHAT DO YOU WANT TO DO TODAY?",cx,y+25,36,true,1);
        card(cx-362,y+84,true);
        card(cx+362,y+84,false);
        ui.end();
        return Gdx.input.justTouched()?hit(width,height,Gdx.input.getX(),Gdx.input.getY()):Choice.NONE;
    }

    private void card(float cx,float y,boolean race) {
        ui.fill(cx-330,y,660,40,race?1:.15f,race?.38f:.61f,race?.45f:.88f,1);
        ui.text("title",race?"RACE":"FREEROAM",cx,y+20,35,true,1);
        ui.asset(race?"local/open/race.png":"local/open/roam.png",cx-330,y+40,660,360,1);
    }
    @Override public void dispose() { ui.dispose(); }
}
