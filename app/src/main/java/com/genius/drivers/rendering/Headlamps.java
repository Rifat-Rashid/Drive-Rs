package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix3;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

/** A parallel pair of off-axis, dipped projectors. The upper quarter of the
 * moving depth atlas carries these views, one above each vehicle sun tile. */
final class Headlamps {
    static final int HEIGHT=DriveLighting.VEHICLE_TILE/3;
    static final float NEAR=.32f, FAR=48f;
    static final float WIDTH=.72f, DOWN=.36f, UP=.12f;
    // From car-local x/d, y/d and 1/d directly to atlas UV and window depth.
    static final float SCALE_X=.25f/WIDTH, SCALE_Y=.25f/(UP+DOWN);
    static final float Z_SCALE=FAR/(FAR-NEAR);
    final PerspectiveCamera left=new PerspectiveCamera(), right=new PerspectiveCamera();
    private final Matrix4 inverseProjection=new Matrix4();
    private final Matrix3 axes=new Matrix3();
    final Vector3 origin=new Vector3();
    private float power;

    boolean active() { return power>0; }

    static ShaderProgram program(String name) {
        String beam=EnhancedPost.source("headlamps.glsl");
        return EnhancedPost.program(EnhancedPost.source(name+".vert").replace("// HEADLAMPS",beam),
                EnhancedPost.source(name+".frag").replace("// HEADLAMPS",beam));
    }

    Headlamps() {
        left.projection.setToProjection(-NEAR*WIDTH,NEAR*WIDTH,-NEAR*DOWN,NEAR*UP,NEAR,FAR);
        right.projection.set(left.projection);
        inverseProjection.set(left.projection).inv();
    }

    void project(PerspectiveCamera view,Matrix4 pose,Vector3 lamp) {
        view.near=NEAR;
        view.far=FAR;
        view.position.set(lamp).mul(pose);
        view.direction.set(0,0,-1).rot(pose);
        view.up.set(Vector3.Y).rot(pose);
        // Avoid subtracting nearly equal world coordinates to find the look
        // direction, especially at the edges of the 10 km world.
        view.view.setToLookAt(view.direction,view.up).translate(-view.position.x,-view.position.y,-view.position.z);
        view.combined.set(view.projection).mul(view.view);
        view.invProjectionView.set(pose).setTranslation(view.position).mul(inverseProjection);
    }

    boolean aim(Matrix4 pose,Vector3 a,Vector3 b,float intensity) {
        power=intensity;
        if (power<=0) return false;
        axes.set(pose);
        pose.getTranslation(origin);
        project(left,pose,a);
        project(right,pose,b);
        left.frustum.update(left.invProjectionView);
        right.frustum.update(right.invProjectionView);
        return true;
    }

    void bind(ShaderProgram shader) {
        shader.setUniformi("u_moving",DriveLighting.MOVING_UNIT);
        shader.setUniformf("u_headlights",power);
        if (power<=0) return;
        shader.setUniformMatrix("u_carAxes",axes);
        shader.setUniformf("u_leftLamp",left.position);
        shader.setUniformf("u_rightLamp",right.position);
        projection(shader);
    }

    static void projection(ShaderProgram shader) {
        shader.setUniformf("u_beamProjection",SCALE_X,SCALE_Y,Z_SCALE,NEAR*Z_SCALE);
    }
}
