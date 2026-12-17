package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.VehicleState;

/**
 * Enhanced Alpine weather. The fixed clock drives both world-space flakes and
 * the player's snow cover. Drawing a view never advances either simulation.
 */
final class AlpineSnowfall implements Disposable {
    // Shared with the shader. Every flake completes whole turns and whole
    // vertical cells during this interval, so a long drive has no reset seam.
    private static final int PERIOD=256, SPAN=60;
    private static final float TURN=(float)(2*Math.PI/PERIOD);
    private static final int LIMIT=11520;
    private ShaderProgram shader;
    private double seconds, driftX, driftZ;
    private float fall, windX, windZ, speed, loose, packed, thaw;

    void clear() {
        seconds=driftX=driftZ=0;
        fall=windX=windZ=speed=loose=packed=thaw=0;
    }

    private static float fraction(float v) {
        return v>=1 ? 1 : v>0 ? v : 0;
    }

    /** Snowfall is the local precipitation amount after altitude blending.
     * Winter is the local cold fraction, which can outlast the precipitation. */
    void advance(float dt,float snowfall,float winter,float speedMps,boolean covered) {
        if (!(dt>0) || !Float.isFinite(dt)) return;
        dt=Math.min(.25f,dt);
        float intensity=fraction(snowfall);
        fall=covered ? 0 : intensity;
        if (fall==0 && loose==0 && packed==0 && thaw==0) return;
        seconds=(seconds+dt)%PERIOD;
        float t=(float)seconds*TURN;
        float squall=intensity*intensity;
        float gust=(float)(.53+.30*Math.sin(31*t)+.17*Math.sin(71*t));
        windX=(.6f+7.9f*squall)*(.55f+.88f*gust);
        windZ=windX*(.27f+.23f*(float)Math.sin(17*t));
        // Both cell spans divide SPAN. Integrate gusts instead of multiplying
        // absolute time by the current wind, which would teleport the flakes.
        driftX=(driftX+dt*windX)%SPAN;
        driftZ=(driftZ+dt*windZ)%SPAN;

        // Art-directed deposition and thaw rates (per second). Fast air strips
        // loose dust first. Snow already on the roof survives short galleries.
        float airflow=fraction((Math.abs(speedMps)-2)/34);
        speed+=(airflow-speed)*Math.min(1,dt*3.5f);
        float warm=1-fraction(winter);
        float catchRate=fall*(1-.82f*speed);
        float settle=.071f*loose;
        loose=fraction(loose+dt*(.225f*catchRate*(1-loose)-settle
                -loose*(.022f+1.22f*speed*speed+.62f*warm)));
        packed=fraction(packed+dt*(settle*(1-packed)
                -packed*(.007f+.126f*speed+.19f*warm)));
        thaw=fraction(thaw+dt*(warm*(loose+packed)*.92f*(1-thaw)-thaw*(.28f+.23f*speed)));
        if (loose<.0001f && fall==0) loose=0;
        if (packed<.0001f && loose==0) packed=0;
        if (thaw<.0001f && packed==0 && loose==0) thaw=0;
    }

    boolean visible() { return fall>.002f; }
    float powder() { return loose; }
    float crust() { return packed; }
    float melt() { return thaw; }

    int particles() {
        return visible() ? (int)Math.ceil(LIMIT*(.07f+.93f*fall)) : 0;
    }

    void bind(ShaderProgram vehicle) {
        vehicle.setUniformf("u_carSnow",packed,loose,thaw,speed);
    }

    /** After the outdoor resolve, before glass and the cabin. Reuse opaque
     * scene depth and the existing dipped-beam atlas. No particle buffers. */
    void draw(Camera camera,VehicleState state,Headlamps lights,float night,boolean cockpit) {
        if (!visible()) return;
        if (shader==null) shader=Headlamps.program("alpineSnowfall");
        shader.bind();
        lights.bind(shader);
        shader.setUniformMatrix("u_viewProjection",camera.combined);
        shader.setUniformf("u_eye",camera.position);
        shader.setUniformf("u_look",camera.direction);
        shader.setUniformf("u_velocity",state.vx,state.vy,-state.vz);
        shader.setUniformf("u_windDrift",windX,windZ,(float)driftX,(float)driftZ);
        shader.setUniformf("u_viewport",camera.viewportWidth,camera.viewportHeight);
        shader.setUniformf("u_snow",(float)seconds/PERIOD,fall,night,cockpit?1.9f:.64f);
        int count=particles();
        shader.setUniformf("u_count",(float)count);
        GL20 gl=Gdx.gl;
        gl.glDepthMask(false);
        gl.glEnable(GL20.GL_BLEND);
        gl.glBlendFuncSeparate(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA,
                GL20.GL_ONE,GL20.GL_ONE_MINUS_SRC_ALPHA);
        gl.glDrawArrays(GL20.GL_TRIANGLES,0,3*count);
        gl.glDisable(GL20.GL_BLEND);
        gl.glDepthMask(true);
    }

    @Override public void dispose() {
        if (shader!=null) shader.dispose();
        shader=null;
        clear();
    }
}
