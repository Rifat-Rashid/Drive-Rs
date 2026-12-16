package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.*;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.rendering.PackTexture;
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
    private DriftEvent event;
    private static final String[] MEDALS = {"GOLD","SILVER","BRONZE","FINISHED"};
    private static final int PITCH=93;
    private final Vector2 point = new Vector2(), last = new Vector2();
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

    static String time(float seconds) {
        int ticks=Math.round(seconds*100);
        int s=ticks/100%60, fraction=ticks%100;
        return ticks/6000+":"+(s<10?"0":"")+s+"."+(fraction<10?"0":"")+fraction;
    }

    private void select(int i) {
        if (player.selectEvent(i)) event=player.event();
    }

    public Action input(VehicleState state) {
        if (Gdx.input.isKeyJustPressed(com.badlogic.gdx.Input.Keys.BACK)) {
            if (open) { open=false; return Action.CLOSE; }
            if (event.finished()) return Action.DISMISS;
        }
        if (!open && !event.active() && !event.finished() && !event.nearby(state)) {
            for (int i=0;i<player.eventCount();i++) {
                if (player.event(i).nearby(state)) { select(i); break; }
            }
        }
        if (!Gdx.input.justTouched()) return Action.NONE;
        layout();
        float px=Gdx.input.getX()*width/Gdx.graphics.getWidth();
        float py=720-Gdx.input.getY()*720f/Gdx.graphics.getHeight();
        if (open) {
            if (px>width-300 && py>592) { open=false; return Action.CLOSE; }
            boolean button=px>=width-302 && px<width-18 && py>44 && py<120;
            for (int i=0;i<player.eventCount();i++) {
                DriftEvent course=player.event(i);
                boolean icon=Vector2.dst2(px,py,x(course.mapX()),y(course.mapZ()))<35*35;
                boolean card=px>width-302 && px<width-18 && Math.abs(py-(562-i*PITCH))<42;
                if (card || icon) { select(i); return Action.NONE; }
            }
            if (button && event.mapAvailable()) {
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

    private void routePoint(Vector2 out, int i, VehicleState state, float x, float y) {
        // A north-up inset of the nearby course with the car at its centre.
        out.set(event.x(i)-state.x,event.z(i)-state.z).scl(.4f).add(x,y);
    }

    private void course(VehicleState state) {
        float cx=width-116,cy=604;
        ui.setColor(panel);
        ui.circle(cx,cy,102,56);
        ui.setColor(cyan);
        int from=Math.max(event.startIndex(),event.currentWaypoint()-20);
        int to=Math.min(event.finishIndex(),event.currentWaypoint()+24);
        routePoint(last,from,state,cx,cy);
        for (int i=from+1;i<=to;i++) {
            routePoint(point,i,state,cx,cy);
            if (last.dst2(cx,cy)<9604 && point.dst2(cx,cy)<9604)
                ui.rectLine(last.x,last.y,point.x,point.y,5);
            last.set(point);
        }
        if (to==event.finishIndex() && point.dst2(cx,cy)<9604) {
            ui.setColor(gold);
            ui.circle(point.x,point.y,7,16);
        }
        float dx=2*(state.qx*state.qz+state.qw*state.qy);
        float dz=1-2*(state.qx*state.qx+state.qy*state.qy);
        ui.setColor(Color.WHITE);
        ui.triangle(cx+dx*13,cy+dz*13,cx-dx*9+dz*8,cy-dz*9-dx*8,cx-dx*9-dz*8,cy-dz*9+dx*8);
    }

    public void draw(VehicleState state) {
        layout();
        projection.setToOrtho2D(0,0,width,720);
        batch.setProjectionMatrix(projection);
        ui.setProjectionMatrix(projection);
        if (open) {
            if (map==null) {
                map=PackTexture.open("local/map/world.png");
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
            for (int i=0;i<player.eventCount();i++) {
                DriftEvent item=player.event(i);
                boolean selected=item==event;
                float mx=x(item.mapX()),my=y(item.mapZ()),middle=562-i*PITCH;
                ui.setColor(panel);
                ui.circle(mx,my,selected?19:14,24);
                ui.setColor(selected?gold:Color.WHITE);
                ui.circle(mx,my,selected?13:9,24);
                ui.setColor(selected?.085f:.046f,selected?.18f:.09f,selected?.22f:.12f,1);
                ui.rect(width-302,middle-41,284,82);
                if (selected) { ui.setColor(gold); ui.rect(width-302,middle-41,4,82); }
            }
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
            if (event.active()) course(state);
        }
        ui.end();
        batch.begin();
        if (open) {
            label("CLOSE   X",sidebar,670,19,Color.WHITE);
            for (int i=0;i<player.eventCount();i++) {
                DriftEvent item=player.event(i);
                int middle=562-i*PITCH;
                label(item.name(),sidebar,middle+23,14,item==event?gold:Color.WHITE);
                label((item.timed()?"TIME TRIAL":"DRIFT")+"    "+Math.round(item.metres())+" m",
                        sidebar,middle-8,13,cyan);
            }
            label("BEST    "+(event.playCount()==0?"--":event.timed()?time(event.record()):Integer.toString((int)event.record())),
                    sidebar,304,16,Color.WHITE);
            if (event.timed()) {
                for (int i=0;i<3;i++) label(MEDALS[i]+"    "+event.targetSeconds(i)+" s",sidebar,252-i*37,15,i==0?gold:Color.WHITE);
            } else {
                label("TICKETS   "+player.tickets(),sidebar,246,17,Color.WHITE);
                label(event.eligibleCar()?"1 TICKET":"DRIFT CAR REQUIRED",sidebar,190,14,gold);
            }
            label(event.mapAvailable()?"FAST TRAVEL":(int)event.cooldownSeconds()+" s",
                    sidebar,93,18,panel);
        } else if (event.finished()) {
            label(event.name(),center,525,25,cyan);
            label(event.timed() ? time(event.elapsed()) : "DRIFT SCORE   "+(int)event.score(),center,456,30,Color.WHITE);
            label(MEDALS[event.medal()],center,405,16,cyan);
            label("+"+event.creditsWon()+" CR      +"+event.xpWon()+" XP",center,366,23,gold);
            label("CONTINUE",center,228,20,panel);
        } else {
            if (!event.active() && !player.lowFuel()) label("MAP",width-75,698,19,cyan);
            if (near || event.active()) {
                label(event.name(),center,698,20,Color.WHITE);
                String line;
                if (event.active()) {
                    if (event.recoverySeconds()>0) line="RETURN TO COURSE   "+(int)Math.ceil(event.recoverySeconds());
                    else if (event.timed()) line="LAP "+event.lap()+"/"+event.laps()+"      "+time(event.elapsed());
                    else line="SCORE   "+(int)event.score();
                } else if (!event.eligibleCar()) line="DRIFT CAR REQUIRED";
                else if (player.tickets()<event.ticketCost()) line="NO TICKETS";
                else line=event.timed()?"START TIME TRIAL":"START   /   1 TICKET";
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
