package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.FrameRate;
import com.genius.drivers.world.DriveView;

/** The same options are available in the hangar and while driving is paused. */
public final class OptionsMenu implements Disposable {
    private static final int CLOSE=6, NONE=-1;
    private static final String[] NAMES={"FRAME RATE","STEERING","SPEED UNITS"};
    private static final String[] VALUES={"60 FPS","120 FPS","ARROWS","TILT","MPH","KM/H"};
    private static final int TOP=-108, STEP=74, LEFT=0, WIDTH=142, GAP=8, HEIGHT=60;
    private final MenuCanvas ui=new MenuCanvas();
    private final FrameRate rate;
    private final DriveView view;
    private final DriveHud hud;
    private final Preferences save;

    public OptionsMenu(FrameRate rate,DriveView view,DriveHud hud,Preferences save) {
        this.rate=rate;
        this.view=view;
        this.hud=hud;
        this.save=save;
    }

    private static float scale(float w,float h) { return Math.min(w/1280,h/720); }

    static int hit(float px,float py,float w,float h) {
        float s=scale(w,h), x=(px-w/2)/s, y=(py-h/2)/s;
        if (Math.abs(x)<142 && y>=120 && y<196) return CLOSE;
        if (x>=247 && x<327 && y>=-210 && y<-130) return CLOSE;
        float dx=x-LEFT,dy=y-TOP;
        if (dx<0 || dx>=2*WIDTH+GAP || dy<0 || dy>=3*STEP ||
                dx%(WIDTH+GAP)>=WIDTH || dy%STEP>=HEIGHT) return NONE;
        return 2*(int)(dy/STEP)+(int)(dx/(WIDTH+GAP));
    }

    public boolean closeRequested() {
        if (!Gdx.input.justTouched()) return false;
        int cell=hit(Gdx.input.getX(),Gdx.input.getY(),Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        if (cell==CLOSE) return true;
        if (cell==NONE || (cell==1 && !rate.highSupported) || (cell==3 && !view.hasTilt())) return false;
        boolean right=(cell&1)!=0;
        switch (cell/2) {
            case 0:
                rate.select(right?120:60);
                if (save!=null) save.putInteger("fps",rate.target());
                break;
            case 1:
                view.tilt=right;
                if (save!=null) save.putBoolean("tilt",right);
                break;
            case 2:
                hud.metric=right;
                if (save!=null) save.putBoolean("metric",right);
                break;
        }
        if (save!=null) save.flush();
        return false;
    }

    public void draw(boolean inDrive) {
        float w=Gdx.graphics.getWidth(),h=Gdx.graphics.getHeight(),s=scale(w,h);
        float x=w/(2*s),y=h/(2*s);
        ui.begin(2*x,2*y);
        ui.shade(0,0,2*x,2*y,.54f);
        ui.panel(x-334,y-211,668,422,.93f);
        ui.text("heading","OPTIONS",x,y-165,38,true,1);
        ui.image("close",x+263,y-190,42,42,1,.85f);
        ui.strip(x-299,y-127,598,2,.14f,.82f,1,.95f,true);
        for(int i=0;i<3;i++) {
            float top=y+TOP+i*STEP;
            ui.text("title",NAMES[i],x-292,top+HEIGHT/2,24,false,.95f);
            int chosen=i==0?(rate.target()==120?1:0):i==1?(view.tilt?1:0):(hud.metric?1:0);
            for(int j=0;j<2;j++) {
                boolean enabled=j==0 || (i==0?rate.highSupported:i!=1 || view.hasTilt());
                boolean current=j==chosen;
                float left=x+LEFT+j*(WIDTH+GAP);
                ui.fill(left,top,WIDTH,HEIGHT,.13f,.19f,.24f,enabled?.95f:.46f);
                if (current) {
                    ui.fill(left,top,WIDTH,HEIGHT,.01f,.39f,.54f,1);
                    ui.fill(left,top+HEIGHT-4,WIDTH,4,.12f,.86f,1,1);
                }
                ui.text("title",VALUES[2*i+j],left+WIDTH/2,top+HEIGHT/2,23,true,
                        current?1:enabled?.78f:.34f);
            }
        }
        ui.panel(x-142,y+120,284,76,.88f,.25f,.51f,1);
        ui.text("heading",inDrive?"RESUME":"DONE",x,y+158,29,true,1);
        ui.end();
    }

    @Override public void dispose() { ui.dispose(); }
}
