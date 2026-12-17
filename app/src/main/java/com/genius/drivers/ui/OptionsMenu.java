package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.FrameRate;
import com.genius.drivers.rendering.LandscapeSettings;
import com.genius.drivers.rendering.RoadSettings;
import com.genius.drivers.world.DriveView;

/** The same options are available in the hangar and while driving is paused. */
public final class OptionsMenu implements Disposable {
    private static final String[] NAMES={"FRAME RATE","STEERING","SPEED UNITS","MINIMAP","GRAPHICS","REAR VIEW","CAMERA"};
    private static final int CLOSE=2*NAMES.length, NONE=-1;
    private static final String[] VALUES={"60 FPS","120 FPS","ARROWS","TILT","MPH","KM/H",
            "OFF","ON","LEGACY","ENHANCED","OFF","ON","FIXED","FREE"};
    private static final int STEP=68, LEFT=0, WIDTH=142, GAP=8, HEIGHT=54;
    private static final int HALF_PANEL=100+STEP*NAMES.length/2;
    private static final int TOP=103-HALF_PANEL, DONE=HALF_PANEL-91, CROSS=42-HALF_PANEL;
    private boolean minimap, enhanced, mirror, freeCamera, cockpit;
    private MenuCanvas ui;
    private final FrameRate rate;
    private final DriveView view;
    private final DriveHud hud;
    private final Preferences save;
    private final RoadOptions roadPage;
    private final LandscapeOptions landscapePage;
    private SettingsPanel page;

    public OptionsMenu(FrameRate rate,DriveView view,DriveHud hud,Preferences save) {
        this(rate,view,hud,save,false);
    }

    /** An unsaved weather preview can start Enhanced. Subsequent selections still apply. */
    public OptionsMenu(FrameRate rate,DriveView view,DriveHud hud,Preferences save,boolean previewWeather) {
        this(rate,view,hud,save,previewWeather,new RoadSettings());
    }

    public OptionsMenu(FrameRate rate,DriveView view,DriveHud hud,Preferences save,boolean previewWeather,
                       RoadSettings roads) {
        this(rate,view,hud,save,previewWeather,roads,new LandscapeSettings());
    }

    public OptionsMenu(FrameRate rate,DriveView view,DriveHud hud,Preferences save,boolean previewWeather,
                       RoadSettings roads,LandscapeSettings landscape) {
        this.rate=rate;
        this.view=view;
        this.hud=hud;
        this.save=save;
        roadPage=new RoadOptions(roads,save);
        landscapePage=new LandscapeOptions(landscape,save);
        minimap=save==null || save.getBoolean("minimap",true);
        enhanced=save==null ? previewWeather : save.getBoolean("enhanced",false);
        mirror=save==null || save.getBoolean("mirror",true);
        freeCamera=save==null || save.getBoolean("freeCamera",true);
        cockpit=enhanced && save!=null && save.getBoolean("cockpit",false);
    }

    public boolean enhancedGraphics() { return enhanced; }
    public boolean minimapEnabled() { return minimap; }
    public boolean mirrorEnabled() { return mirror; }
    public boolean freeCamera() { return freeCamera && !cockpit(); }
    public boolean cockpit() { return enhanced && cockpit; }

    private static float scale(float w,float h) { return Math.min(w/1280,h/720); }

    static int hit(float px,float py,float w,float h) {
        float s=scale(w,h), x=(px-w/2)/s, y=(py-h/2)/s;
        if (Math.abs(x)<142 && y>=DONE && y<DONE+76) return CLOSE;
        if (x>=247 && x<327 && Math.abs(y-CROSS)<40) return CLOSE;
        float dx=x-LEFT,dy=y-TOP;
        if (x>=-126 && x< -8 && dy>=6*STEP && dy<6*STEP+HEIGHT) return 15;
        if (dx<0 || dx>=2*WIDTH+GAP || dy<0 || dy>=NAMES.length*STEP ||
                dx%(WIDTH+GAP)>=WIDTH || dy%STEP>=HEIGHT) return NONE;
        return 2*(int)(dy/STEP)+(int)(dx/(WIDTH+GAP));
    }

    public boolean closeRequested() {
        if (!Gdx.input.justTouched()) return false;
        return touch(Gdx.input.getX(),Gdx.input.getY(),Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
    }

    public boolean backToOptions() {
        if (page==null) return false;
        page=null;
        return true;
    }

    boolean touch(float px,float py,float w,float h) {
        float s=scale(w,h), x=(px-w/2)/s, y=(py-h/2)/s;
        int cell=hit(px,py,w,h);
        if (page!=null) {
            if (cell==CLOSE) {
                page=null;
                return y<0; // The cross closes all settings, Back returns to the first page.
            }
            page.touch(x,y);
            return false;
        }
        if (enhanced && Math.abs(y-CROSS)<34) {
            if (x>=-300 && x< -150) page=roadPage;
            else if (x>=90 && x<240) page=landscapePage;
            else return select(cell);
            return false;
        }
        return select(cell);
    }

    boolean select(int cell) {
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
            case 3:
                minimap=right;
                if (save!=null) save.putBoolean("minimap",right);
                break;
            case 4:
                enhanced=right;
                if (!right) cockpit=false;
                if (save!=null) save.putBoolean("enhanced",right).putBoolean("cockpit",cockpit);
                break;
            case 5:
                mirror=right;
                if (save!=null) save.putBoolean("mirror",right);
                break;
            case 6:
                cockpit=false;
                freeCamera=right;
                if (save!=null) save.putBoolean("freeCamera",right).putBoolean("cockpit",false);
                break;
            case 7:
                if (!enhanced || cell!=15) return false;
                cockpit=true;
                if (save!=null) save.putBoolean("cockpit",true);
                break;
        }
        if (save!=null) save.flush();
        return false;
    }

    private boolean rightSelected(int row) {
        switch (row) {
            case 0: return rate.target()==120;
            case 1: return view.tilt;
            case 2: return hud.metric;
            case 3: return minimap;
            case 4: return enhanced;
            case 5: return mirror;
            case 6: return freeCamera;
            default: throw new IllegalArgumentException();
        }
    }

    public void draw(boolean inDrive) {
        if (ui==null) ui=new MenuCanvas();
        float w=Gdx.graphics.getWidth(),h=Gdx.graphics.getHeight(),s=scale(w,h);
        float x=w/(2*s),y=h/(2*s);
        ui.begin(2*x,2*y);
        ui.shade(0,0,2*x,2*y,.54f);
        int half=page!=null?358:334;
        ui.panel(x-half,y-HALF_PANEL,2*half,2*HALF_PANEL,.93f);
        ui.text("heading",page!=null?page.title:"OPTIONS",x,y+CROSS+4,38,true,1);
        ui.image("close",x+263,y+CROSS-21,42,42,1,.85f);
        ui.strip(x-half+35,y+TOP-19,2*half-70,2,.14f,.82f,1,.95f,true);
        if (page!=null) page.draw(ui,x,y);
        else drawGeneral(x,y);
        ui.panel(x-142,y+DONE,284,76,.88f,.25f,.51f,1);
        ui.text("heading",page!=null?"BACK":inDrive?"RESUME":"DONE",x,y+DONE+38,29,true,1);
        ui.end();
    }

    private void drawGeneral(float x,float y) {
        if (enhanced) {
            ui.fill(x-296,y+CROSS-23,140,48,.04f,.34f,.45f,.95f);
            ui.text("title","ROADS",x-226,y+CROSS+1,22,true,1);
            ui.fill(x+95,y+CROSS-23,140,48,.04f,.34f,.45f,.95f);
            ui.text("title","SCENERY",x+165,y+CROSS+1,21,true,1);
        }
        for(int i=0;i<NAMES.length;i++) {
            float top=y+TOP+i*STEP;
            ui.text("title",NAMES[i],x-292,top+HEIGHT/2,24,false,.95f);
            boolean right=rightSelected(i);
            if (i==6 && enhanced) {
                ui.fill(x-126,top,118,HEIGHT,.13f,.19f,.24f,.95f);
                if (cockpit) {
                    ui.fill(x-126,top,118,HEIGHT,.01f,.39f,.54f,1);
                    ui.fill(x-126,top+HEIGHT-4,118,4,.12f,.86f,1,1);
                }
                ui.text("title","COCKPIT",x-67,top+HEIGHT/2,20,true,cockpit?1:.78f);
            }
            for(int j=0;j<2;j++) {
                boolean enabled=j==0 || (i==0?rate.highSupported:i!=1 || view.hasTilt());
                boolean current=(j==1)==right && !(i==6 && cockpit);
                float left=x+LEFT+j*(WIDTH+GAP);
                ui.fill(left,top,WIDTH,HEIGHT,.13f,.19f,.24f,enabled?.95f:.46f);
                if (current) {
                    ui.fill(left,top,WIDTH,HEIGHT,.01f,.39f,.54f,1);
                    ui.fill(left,top+HEIGHT-4,WIDTH,4,.12f,.86f,1,1);
                }
                ui.text("title",VALUES[2*i+j],left+WIDTH/2,top+HEIGHT/2,i==4?20:23,true,
                        current?1:enabled?.78f:.34f);
            }
        }
    }

    @Override public void dispose() { if (ui!=null) ui.dispose(); }
}
