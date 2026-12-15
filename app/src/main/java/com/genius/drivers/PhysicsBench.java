package com.genius.drivers;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.*;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.physics.*;

/** Self-contained suspension drop test for installations without local driving data. */
final class PhysicsBench implements Disposable {
    private final VehiclePhysics physics;
    private final DriveCommand input;
    private final ShapeRenderer lines = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final float[] height = new float[500], load = new float[500];
    private int samples;
    private float pending;

    PhysicsBench() {
        StringBuilder record = new StringBuilder("{physics:{mass:1000,drag:0,angularDrag:0,com:[0,0,0],"
                + "boxes:[{center:[0,0,0],size:[1.6,0.5,3]}],wheels:[");
        for (int i=0; i<4; i++) {
            if (i>0) record.append(',');
            record.append("{position:[").append((i&1)==0?"-0.7":"0.7").append(",-0.1,")
                    .append(i<2?"1":"-1").append("],radius:0.3,travel:0.3,spring:30000,damper:3000,")
                    .append("target:0.5,appPoint:0,mass:20,damping:0.25,forward:[0.4,1,0.8,0.5,1],sideways:[0.2,1,0.5,0.75,1]}");
        }
        VehicleConfig test = VehicleConfig.read(new JsonReader().parse(record.append("]}}").toString()));
        physics = new VehiclePhysics(test);
        input = new DriveCommand(test);
        physics.addPlane(0);
        restart();
    }

    private void restart() {
        physics.reset(0,1.25f,0,0);
        samples=0;
        pending=0;
    }

    void resize(int w,int h) {
        Matrix4 m = new Matrix4().setToOrtho2D(0,0,1280,720);
        lines.setProjectionMatrix(m);
        batch.setProjectionMatrix(m);
    }

    private void text(String message,float x,float y,float size) {
        font.getData().setScale(size);
        font.draw(batch,message,x,y);
    }

    void render() {
        if (Gdx.input.justTouched()) restart();
        pending+=Math.min(.1f,Gdx.graphics.getDeltaTime());
        VehicleState state = physics.state();
        while (samples<height.length && pending>=VehiclePhysics.STEP) {
            physics.step(input);
            height[samples]=state.y;
            load[samples]=state.load[0]+state.load[1]+state.load[2]+state.load[3];
            if (!Float.isFinite(state.y+load[samples])) throw new IllegalStateException("Invalid suspension result");
            samples++;
            pending-=VehiclePhysics.STEP;
            if (samples==height.length) Gdx.app.log("DriveBench","height="+state.y+" totalLoad="+load[samples-1]);
        }
        ScreenUtils.clear(.039f,.067f,.098f,1);
        lines.begin(ShapeRenderer.ShapeType.Filled);
        lines.setColor(.115f,.17f,.23f,1);
        for (int i=0;i<6;i++) {
            lines.rect(82,152+i*59,1110,1);
            lines.rect(82+i*222,152,1,296);
        }
        for (int i=1;i<samples;i++) {
            float x=82+i*2.22f;
            lines.setColor(.34f,.88f,.8f,1);
            lines.rectLine(x-2.22f,152+height[i-1]*220,x,152+height[i]*220,4);
            lines.setColor(1,.72f,.31f,1);
            lines.rectLine(x-2.22f,152+load[i-1]*.004f,x,152+load[i]*.004f,3);
        }
        lines.end();
        batch.begin();
        font.setColor(Color.WHITE);
        text("Suspension drop test",78,654,3);
        font.setColor(.68f,.78f,.86f,1);
        text("Physics diagnostics   /   1,000 kg test body   /   100 Hz",82,587,1.7f);
        text("No local driving data loaded. Tap to repeat the five-second test.",82,79,1.5f);
        font.setColor(.34f,.88f,.8f,1);
        text("Body height   "+Math.round(1000*state.y)+" mm",82,510,1.8f);
        font.setColor(1,.72f,.31f,1);
        text("Wheel load   "+(samples>0?Math.round(load[samples-1]):0)+" N",650,510,1.8f);
        batch.end();
    }

    @Override public void dispose() {
        physics.close();
        lines.dispose();
        font.dispose();
        batch.dispose();
    }
}
