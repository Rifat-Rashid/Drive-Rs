package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.progression.CityEvent;
import com.genius.drivers.progression.PlayerProgress;

/** Overlay shared by the two city drift zones and six obstacle courses. */
public final class CityHud implements Disposable {
    public enum Action { NONE, RETRY, CONTINUE }
    private static final String[] MEDALS={"","BRONZE","SILVER","GOLD"};
    private final MenuCanvas ui=new MenuCanvas();
    private boolean retry;

    public boolean loading() { return ui.courseLogo(); }

    static Action hit(float x,float y,float h,boolean retry) {
        if (Math.abs(x-640)>175) return Action.NONE;
        float delta=y-h/2;
        if (retry && delta>=69 && delta<142) return Action.RETRY;
        return delta>=144 && delta<220 ? Action.CONTINUE : Action.NONE;
    }

    public Action resultAction() {
        if (!Gdx.input.justTouched()) return Action.NONE;
        float scale=1280f/Gdx.graphics.getWidth();
        return hit(Gdx.input.getX()*scale,Gdx.input.getY()*scale,Gdx.graphics.getHeight()*scale,retry);
    }

    static String clock(float seconds) {
        int whole=(int)seconds;
        int millis=(int)((seconds-whole)*1000);
        return two(whole/60)+":"+two(whole%60)+":"+(millis<100?"0":"")+two(millis);
    }

    private static String two(int n) { return n<10?"0"+n:Integer.toString(n); }

    public void draw(CityEvent event,PlayerProgress player,int mode) {
        float h=1280f*Gdx.graphics.getHeight()/Gdx.graphics.getWidth();
        ui.begin(1280,h);
        if (event.stunt()) {
            ui.text("heading",clock(event.elapsed()),0,179,24,false,.9f);
            for (int i=0;i<3;i++) {
                int medal=3-i;
                ui.text("heading",MEDALS[medal]+":"+event.target(medal),0,207+i*27,23,false,.9f);
            }
        } else {
            ui.shade(898,14,370,253,.48f);
            ui.text("heading",event.title(),1083,38,39,true,.95f);
            ui.text("label","SCORE:",910,109,36,false,.97f);
            ui.text("label","RECORD:",910,166,36,false,.97f);
            ui.text("label","LAP:",910,223,36,false,.97f);
            ui.right("heading",Integer.toString((int)event.score()),1257,109,49,.98f,1,.91f,.2f);
            ui.right("heading",Integer.toString((int)player.cityScore(event)),1257,166,49,.98f,1,.4f,.56f);
            ui.right("heading",event.lap()+"/"+event.laps(),1257,223,49,.98f);
        }
        if (event.finished()) {
            retry=event.canRetry(player.tickets(),player.gold());
            ui.shade(0,0,1280,h,.65f);
            ui.shade(0,h/2-64,1280,108,.51f);
            if (event.failed()) {
                ui.face("failure","local/circuits/city/ui/failure");
                ui.text("failure","wasted",640,h/2-6,91,true,.98f,1,.29f,.29f);
            } else {
                String label=event.medal()>0?MEDALS[event.medal()]:event.title();
                ui.text("heading",label,640,h/2-34,62,true,1);
                ui.text("title","+"+event.credits(mode)+" CR     +"+event.xp()+" XP",640,h/2+17,35,true,1);
            }
            if (retry) ui.text("heading","RESTART",640,h/2+104,38,true,.98f,1,.9f,.1f);
            ui.text("heading","CONTINUE",640,h/2+181,38,true,.98f,1,.36f,.57f);
        }
        ui.end();
        if (event.countdown()>=0 && !event.finished()) {
            ui.begin(1920,1.5f*h);
            CircuitHud.countdown(ui,1.5f*h,event.countdown());
            ui.end();
        }
    }

    @Override public void dispose() { ui.dispose(); }
}
