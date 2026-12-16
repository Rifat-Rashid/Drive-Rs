package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;

/** View-independent twin plumes evaluated inside a small volume behind the diffuser. */
final class ExhaustFlames implements Disposable {
    private final ShaderProgram program=new ShaderProgram(Gdx.files.internal("shaders/flame.vert"),
            Gdx.files.internal("shaders/flame.frag"));
    private final Matrix4 inverse=new Matrix4();
    private final Vector3 eye=new Vector3();
    final Pulse pulse=new Pulse();

    ExhaustFlames() {
        if (!program.isCompiled()) throw new IllegalStateException(program.getLog());
    }

    /** Visual calibration in SI units. Runs on the same fixed clock as the transmission. */
    static final class Pulse {
        float clock, glow, flare;
        private float pressure;
        private int lastGear;
        private boolean loaded, shifting;

        void reset() {
            clock=glow=flare=pressure=0;
            lastGear=0;
            loaded=shifting=false;
        }

        void step(float dt,float speed,float rpm,float throttle,int gear,boolean shift) {
            clock=(clock+dt)%60;
            float airflow=Math.min(1,Math.max(0,(speed*3.6f-140)/38));
            float load=airflow*throttle*Math.min(1,Math.max(0,(rpm-2850)/1950));
            pressure+=(load-pressure)*Math.min(1,dt*(load>pressure?6:3));
            boolean accelerating=throttle>.55f && gear>0;
            flare=Math.max(0,flare-3.4f*dt);
            if (pressure>.18f && airflow>0 && gear>0) {
                if ((shift && !shifting && loaded) || (gear>lastGear && lastGear>0 && !shifting))
                    flare=Math.min(1,.55f+.78f*pressure);
                else if (loaded && !accelerating) flare=Math.max(flare,.78f*pressure);
            }
            glow=Math.min(1,load*(.4f+.6f*pressure));
            if (airflow==0 || gear<=0) glow=flare=0;
            shifting=shift;
            lastGear=gear;
            loaded=accelerating;
        }
    }

    void draw(Camera camera,Matrix4 pose) {
        if (pulse.glow+pulse.flare<.015f) return;
        GL20 gl=Gdx.gl;
        gl.glDepthMask(false);
        gl.glEnable(GL20.GL_BLEND);
        gl.glBlendFunc(GL20.GL_ONE,GL20.GL_ONE_MINUS_SRC_ALPHA);
        program.bind();
        program.setUniformMatrix("u_transform",inverse.set(camera.combined).mul(pose));
        program.setUniformf("u_localEye",eye.set(camera.position).mul(inverse.set(pose).inv()));
        program.setUniformf("u_flame",pulse.clock,pulse.glow,pulse.flare);
        gl.glDrawArrays(GL20.GL_TRIANGLES,0,36);
        gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        gl.glDisable(GL20.GL_BLEND);
        gl.glDepthMask(true);
    }

    @Override public void dispose() { program.dispose(); }
}
