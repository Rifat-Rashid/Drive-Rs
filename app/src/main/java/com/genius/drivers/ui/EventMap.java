package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.*;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.progression.DriftEvent;
import com.genius.drivers.progression.PlayerProgress;

/** World map, route preview, drive-up entry and current event display. */
public final class EventMap implements Disposable {
    public enum Action { NONE, MAP, TRAVEL, ENTER, DISMISS, CLOSE }
    private final ShapeRenderer ui = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final Matrix4 projection = new Matrix4();
    private final PlayerProgress player;
    private final DriftEvent event;
    private final Color cyan = Color.valueOf("7de8ff");
    private final Color gold = Color.valueOf("ffc54e");
    private final Color panel = new Color(.022f,.043f,.062f,.91f);
    private Texture map;
    private float width, left, mapWidth, mapHeight, bottom;
    private boolean open;

    public EventMap(PlayerProgress player) {
        this.player=player;
        event=player.event();
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
    }

    public boolean visible() { return open; }

    public static float u(float x) { return .5f + (x+737.6f)/14280f; }
    public static float v(float z) { return .5f - (z-488f)/7140f; }
    private float x(float x) { return left+mapWidth*u(x); }
    private float y(float z) { return bottom+mapHeight*(1-v(z)); }

    private void layout() {
        width=720f*Gdx.graphics.getWidth()/Gdx.graphics.getHeight();
        mapWidth=Math.min(width-340,1248);
        mapHeight=mapWidth*.5f;
        left=(width-320-mapWidth)*.5f;
        bottom=360-mapHeight/2;
    }

    public Action input(VehicleState state) {
        if (!Gdx.input.justTouched()) return Action.NONE;
        layout();
        float px=Gdx.input.getX()*width/Gdx.graphics.getWidth();
        float py=720-Gdx.input.getY()*720f/Gdx.graphics.getHeight();
        if (open) {
            if (px>width-300 && py>592) { open=false; return Action.CLOSE; }
            boolean button=px>=width-302 && px<width-18 && py>44 && py<120;
            boolean icon=Vector2.dst2(px,py,x(1021.59674f),y(3185.5154f))<40*40;
            if (event.mapAvailable() && (button || icon)) {
                open=false;
                return Action.TRAVEL;
            }
            return Action.NONE;
        }
        if (event.finished()) {
            if (Math.abs(px-width*.5)<150 && py>180 && py<250) return Action.DISMISS;
            return Action.NONE;
        }
        if (!event.active() && px>width-151 && py>644 && !player.lowFuel()) {
            open=true;
            return Action.MAP;
        }
        if (event.startable(state) && Math.abs(px-width*.5)<230 && py>598)
            return Action.ENTER;
        return Action.NONE;
    }

    private void label(String s,float px,float py,float size,Color color) {
        font.getData().setScale(size/font.getCapHeight());
        font.setColor(color);
        font.draw(batch,s,px,py,0,Align.center,false);
        font.getData().setScale(1);
    }

    private void panel(float x,float y,float w,float h) {
        ui.setColor(panel);
        ui.rect(x,y,w,h);
    }

    public void draw(VehicleState state) {
        layout();
        projection.setToOrtho2D(0,0,width,720);
        batch.setProjectionMatrix(projection);
        ui.setProjectionMatrix(projection);
        if (open) {
            if (map==null) {
                map=new Texture(Gdx.files.internal("local/map/world.png"),true);
                map.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
            }
            ScreenUtils.clear(.029f,.066f,.103f,1);
            batch.begin();
            batch.draw(map,left,bottom,mapWidth,mapHeight);
            batch.end();
        }
        float center=width*.5f, sidebar=width-160;
        boolean near=event.nearby(state);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        ui.begin(ShapeRenderer.ShapeType.Filled);
        if (open) {
            panel(width-320,0,320,720);
            ui.setColor(cyan);
            for (int i=event.startIndex();i<event.finishIndex();i++)
                ui.rectLine(x(event.x(i)),y(event.z(i)),x(event.x(i+1)),y(event.z(i+1)),4);
            ui.setColor(gold);
            ui.circle(x(1021.59674f),y(3185.5154f),12,32);
            ui.setColor(Color.WHITE);
            ui.circle(x(state.x),y(state.z),8,24);
            ui.setColor(event.mapAvailable()?cyan:Color.GRAY);
            ui.rect(width-302,44,284,76);
        } else if (event.finished()) {
            panel(center-315,145,630,430);
            ui.setColor(cyan);
            ui.rect(center-150,180,300,70);
        } else {
            if (!event.active() && !player.lowFuel()) panel(width-151,653,151,67);
            if (near || event.active()) panel(center-230,605,460,115);
        }
        ui.end();
        batch.begin();
        if (open) {
            label("CLOSE   X",sidebar,670,19,Color.WHITE);
            label("DRIFT",sidebar,548,17,gold);
            label(event.name(),sidebar,501,17,Color.WHITE);
            label(Math.round(event.metres())+" m",sidebar,452,19,cyan);
            label("BEST   "+(int)event.record(),sidebar,374,18,Color.WHITE);
            label("TICKETS   "+player.tickets(),sidebar,318,17,Color.WHITE);
            if (!event.eligibleCar()) label("DRIFT CAR REQUIRED",sidebar,250,14,gold);
            label(event.mapAvailable()?"FAST TRAVEL":(int)event.cooldownSeconds()+" s",
                    sidebar,93,18,panel);
        } else if (event.finished()) {
            label(event.name(),center,525,25,cyan);
            label("DRIFT SCORE   "+(int)event.score(),center,451,30,Color.WHITE);
            label("+"+event.creditsWon()+" CR      +"+event.xpWon()+" XP",center,366,23,gold);
            label("CONTINUE",center,228,20,panel);
        } else {
            if (!event.active() && !player.lowFuel()) label("MAP",width-75,698,19,cyan);
            if (near || event.active()) {
                label(event.name(),center,698,20,Color.WHITE);
                String line=event.active() ? "SCORE   "+(int)event.score() :
                        !event.eligibleCar()?"DRIFT CAR REQUIRED":player.tickets()<=0?"NO TICKETS":"START   /   1 TICKET";
                label(line,center,649,21,cyan);
            }
        }
        batch.end();
    }

    @Override public void dispose() {
        if (map!=null) map.dispose();
        font.dispose();
        batch.dispose();
        ui.dispose();
    }
}
