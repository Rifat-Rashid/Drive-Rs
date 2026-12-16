package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.*;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.SuperDriftController.Mode;

public final class Garage implements Disposable {
    public enum Action { NONE, PREVIOUS, NEXT, MODE, DRIVE }
    private final ShapeRenderer ui = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final Matrix4 projection = new Matrix4();
    private final Color cyan = Color.valueOf("72dfff");
    private final Color white = Color.valueOf("f5f6fb");
    private float width;
    private float angle;

    public Garage() {
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
    }

    public Action input() {
        if (!Gdx.input.justTouched()) return Action.NONE;
        float x=Gdx.input.getX()/(float)Gdx.graphics.getWidth();
        float y=Gdx.input.getY()/(float)Gdx.graphics.getHeight();
        if (y<.23f && Math.abs(x-.31f)<.064f) return Action.PREVIOUS;
        if (y<.23f && Math.abs(x-.69f)<.064f) return Action.NEXT;
        if (y>.77f && x>.76f) return Action.DRIVE;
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
        for (int i=0;i<3;i++) ui.rect(width-286,488-i*57,286,48);
        ui.setColor(.04f,.68f,.93f,.95f);
        ui.rect(width-245,17,210,83);
        ui.setColor(white);
        for (int sign : new int[]{-1,1}) {
            float c=width*(.5f+.19f*sign);
            ui.rectLine(c-10*sign,643,c+10*sign,665,8);
            ui.rectLine(c-10*sign,687,c+10*sign,665,8);
        }
        ui.triangle(width-89,38,width-89,79,width-51,58);
        ui.end();
        batch.setProjectionMatrix(projection);
        batch.begin();
        label("GARAGE",38,677,21,white,Align.left);
        label(car.getString("name").toUpperCase(java.util.Locale.ROOT),width/2,694,28,white,Align.center);
        label("OWNED",width/2,646,15,cyan,Align.center);
        label("BHP",width-265,521,17,white,Align.left);
        label("WEIGHT",width-265,464,17,white,Align.left);
        label("DRIVETRAIN",width-265,407,17,white,Align.left);
        label(""+car.get("engine").getInt("horsepower"),width-24,521,17,white,Align.right);
        label(car.getInt("weight")+" kg",width-24,464,17,white,Align.right);
        label(new String[]{"FWD","RWD","AWD"}[car.get("controller").getInt("driveTrain")],width-24,407,17,white,Align.right);
        label("PHYSICS MODE",38,90,15,cyan,Align.left);
        label(new String[]{"SIMCADE","SIM","PRO SIM"}[mode.ordinal()]+"   >",38,56,23,white,Align.left);
        label("DRIVE",width-212,72,24,white,Align.left);
        batch.end();
    }

    @Override public void dispose() {
        ui.dispose();
        batch.dispose();
        font.dispose();
    }
}
