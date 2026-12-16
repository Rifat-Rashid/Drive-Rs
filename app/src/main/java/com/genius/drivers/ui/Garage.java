package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.*;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.vehicles.PaintShop;
import com.genius.drivers.progression.PlayerProgress;
import com.genius.drivers.simulation.SuperDriftController.Mode;

public final class Garage implements Disposable {
    public enum Action { NONE, PREVIOUS, NEXT, MODE, SELECT, BUY, HOME }
    private final ShapeRenderer ui = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final Matrix4 projection = new Matrix4();
    private final Color cyan = Color.valueOf("72dfff");
    private final Color white = Color.valueOf("f5f6fb");
    private float width;
    private float angle;

    private final PaintShop paint;
    private final PlayerProgress player;
    private boolean confirm;
    private static final int COLUMNS=9, PITCH=42, SIDE=COLUMNS*PITCH;

    public Garage(PaintShop paint,PlayerProgress player) {
        this.player=player;
        this.paint=paint;
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
    }

    public Action back() {
        if (confirm) confirm=false;
        else if (paint.open) paint.close();
        else return Action.HOME;
        return Action.NONE;
    }

    public Action input(String id) {
        if (!Gdx.input.justTouched()) return Action.NONE;
        float x=Gdx.input.getX()/(float)Gdx.graphics.getWidth();
        float y=Gdx.input.getY()/(float)Gdx.graphics.getHeight();
        if (confirm) {
            confirm=false;
            if (Math.abs(x*width-(width/2+140))<115 && y*720>384 && y*720<456) return Action.BUY;
            return Action.NONE;
        }
        if (paint.open) {
            float dx=x*width-(width-SIDE-30), dy=y*720-168;
            if (y>.84f) {
                if (x<.3f) paint.close();
                else if (x*width>=width-245) paint.buy();
            } else if (dx>=0 && dx<SIDE && dy>=-48 && dy<0) {
                paint.metal=dx>SIDE/2f;
            } else if (dx>=0 && dx<SIDE && dy>=0 && dy<PITCH*10) {
                paint.preview((int)(dy/PITCH)*COLUMNS+(int)(dx/PITCH));
            }
            return Action.NONE;
        }
        if (y<.16f && x<.18f) return Action.HOME;
        if (y>.84f && Math.abs(x-.5f)<.09f) {
            if (paint.editable() && player.owns(id)) paint.open=true;
            return Action.NONE;
        }
        if (y<.23f && Math.abs(x-.31f)<.064f) return Action.PREVIOUS;
        if (y<.23f && Math.abs(x-.69f)<.064f) return Action.NEXT;
        if (y>.84f && x*width>=width-245) {
            if (player.owns(id)) return Action.SELECT;
            confirm=player.canBuy(id);
            return Action.NONE;
        }
        if (y>.77f && x<.28f) return Action.MODE;
        return Action.NONE;
    }

    public void camera(PerspectiveCamera camera, VehicleState state, float length, float delta) {
        angle = (angle+delta*.16f)%6.283185f;
        float yaw = angle + 1.47f;
        float radius = length * 1.24f;
        camera.position.set(state.x+radius*(float)Math.sin(yaw),state.y+length*.285f,
                -state.z-radius*(float)Math.cos(yaw));
        camera.up.set(0,1,0);
        camera.lookAt(state.x,state.y,-state.z);
        camera.fieldOfView=42;
        camera.update();
    }

    private void label(String s, float x, float y, float size, Color color, int align) {
        font.setColor(color);
        font.getData().setScale(size/font.getCapHeight());
        font.draw(batch,s,x,y,0,align,false);
        font.getData().setScale(1f);
    }

    public void draw(JsonValue car, Mode mode) {
        String id=car.getString("id");
        boolean owned=player.owns(id), canBuy=player.canBuy(id);
        String price=player.price(id)+" "+(player.currency(id)==PlayerProgress.Currency.GOLD?"GOLD":"CR");
        width = 720f*Gdx.graphics.getWidth()/Gdx.graphics.getHeight();
        projection.setToOrtho2D(0,0,width,720);
        ui.setProjectionMatrix(projection);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        ui.begin(ShapeRenderer.ShapeType.Filled);
        ui.setColor(.025f,.035f,.055f,.75f);
        ui.rect(0,610,width,110);
        ui.rect(0,0,width,118);
        ui.setColor(.02f,.025f,.035f,.68f);
        if (!paint.open) {
            for (int i=0;i<3;i++) ui.rect(width-286,488-i*57,286,48);
            if (owned && paint.editable()) ui.rect(width*.41f,17,width*.18f,83);
        } else {
            float left=width-SIDE-30;
            ui.rect(left-13,119,SIDE+26,484);
            ui.setColor(.04f,.58f,.82f,1);
            ui.rect(left+(paint.metal ? SIDE/2f : 0),562,SIDE/2f,36);
            int i=0;
            for (PaintShop.Finish finish:paint.options()) {
                float x=left+i%COLUMNS*PITCH, y=552-i/COLUMNS*PITCH;
                if (finish==paint.current() || (finish.stock && paint.current().stock)) {
                    ui.setColor(Color.WHITE);
                    ui.rect(x,y-PITCH,PITCH,PITCH);
                }
                ui.setColor(finish.color[0],finish.color[1],finish.color[2],1);
                ui.rect(x+3,y-PITCH+3,PITCH-6,PITCH-6);
                if (finish.stock) {
                    ui.setColor(.08f,.09f,.1f,1);
                    ui.rectLine(x+8,y-8,x+PITCH-8,y-PITCH+8,3);
                }
                i++;
            }
        }
        ui.setColor(.04f,.68f,.93f,.95f);
        if (!owned && !canBuy) ui.setColor(.17f,.21f,.27f,.95f);
        ui.rect(width-245,17,210,83);
        ui.setColor(white);
        if (!paint.open) for (int sign : new int[]{-1,1}) {
            float c=width*(.5f+.19f*sign);
            ui.rectLine(c-10*sign,643,c+10*sign,665,8);
            ui.rectLine(c-10*sign,687,c+10*sign,665,8);
        }
        if (!paint.open && owned) ui.triangle(width-89,38,width-89,79,width-51,58);
        if (confirm) {
            ui.setColor(.02f,.035f,.065f,.97f);
            ui.rect(width/2-306,224,612,272);
            ui.setColor(.04f,.68f,.93f,1);
            ui.rect(width/2+25,264,230,72);
        }
        ui.end();
        batch.setProjectionMatrix(projection);
        batch.begin();
        label(paint.open?"GARAGE":"<   HOME",38,677,21,white,Align.left);
        label(car.getString("name").toUpperCase(java.util.Locale.ROOT),width/2,694,28,white,Align.center);
        label(owned?"OWNED":price,width/2,646,15,cyan,Align.center);
        if (confirm) {
            label("BUY "+car.getString("name")+"?",width/2,459,22,white,Align.center);
            label(price,width/2,408,21,cyan,Align.center);
            label("CANCEL",width/2-140,312,18,white,Align.center);
            label("BUY",width/2+140,312,18,white,Align.center);
            batch.end();
            return;
        }
        if (paint.open) {
            float left=width-SIDE-30;
            label("CR "+paint.credits(),width-36,679,20,white,Align.right);
            label("PAINT",left+SIDE*.25f,588,17,white,Align.center);
            label("METALLIC",left+SIDE*.75f,588,17,white,Align.center);
            label("<   BACK",38,71,21,white,Align.left);
            label(paint.current().stock?"STOCK":paint.current().name,width/2,73,22,white,Align.center);
            String buy=paint.owned()?"APPLIED":(paint.cost()<=paint.credits()?"BUY  ":"NEED  ")+paint.cost()+" CR";
            label(buy,width-140,68,18,white,Align.center);
            batch.end();
            return;
        }
        label("CR "+player.credits()+"    GOLD "+player.gold(),width-32,681,16,white,Align.right);
        if (owned && paint.editable()) label("PAINT",width/2,71,21,white,Align.center);
        label("BHP",width-265,521,17,white,Align.left);
        label("WEIGHT",width-265,464,17,white,Align.left);
        label("DRIVETRAIN",width-265,407,17,white,Align.left);
        label(""+car.get("engine").getInt("horsepower"),width-24,521,17,white,Align.right);
        label(car.getInt("weight")+" kg",width-24,464,17,white,Align.right);
        label(new String[]{"FWD","RWD","AWD"}[car.get("controller").getInt("driveTrain")],width-24,407,17,white,Align.right);
        label("PHYSICS MODE",38,90,15,cyan,Align.left);
        label(new String[]{"SIMCADE","SIM","PRO SIM"}[mode.ordinal()]+"   >",38,56,23,white,Align.left);
        if (owned) label("SELECT",width-225,72,21,white,Align.left);
        else label(canBuy?"BUY":"LOCKED",width-140,71,20,white,Align.center);
        batch.end();
    }

    @Override public void dispose() {
        ui.dispose();
        batch.dispose();
        font.dispose();
    }
}
