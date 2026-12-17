package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.math.collision.BoundingBox;
import java.util.ArrayList;
import java.util.Arrays;

/** Depth-only actors. Compare against the last rasterized pose so small
 * suspension tremors can settle without hiding slow, accumulated motion. */
final class ShadowBatch {
    // Half a millimetre is under 5% of one focused shadow texel.
    private static final float TOLERANCE=.0005f;
    private static final class Draw {
        Geometry.Part part;
        final Matrix4 model=new Matrix4();
    }

    // Both depth maps are fully opaque, including vehicle glass. No material
    // sampling, foliage motion, alpha testing or cutout discard is needed.
    static ShaderProgram program() {
        ShaderProgram shader=new ShaderProgram("#version 300 es\n"
                +"layout(location=0) in vec3 a_position;\n"
                +"uniform mat4 u_light, u_model;\n"
                +"void main(){ gl_Position=u_light*(u_model*vec4(a_position,1.)); }",
                "#version 300 es\nvoid main(){}");
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        return shader;
    }

    private ArrayList<Draw> pending=new ArrayList<>(), saved=new ArrayList<>();
    private int count, size=-1;
    private final Vector3 origin=new Vector3(), direction=new Vector3(), up=new Vector3();
    private boolean changed;

    void begin(Camera camera,boolean dirty) {
        count=0;
        // Each batch owns a fixed-size orthographic camera. Require the same
        // light direction. Even a subtle turn can move a long shadow.
        changed=dirty || size<0 || !direction.equals(camera.direction) || !up.equals(camera.up)
                || camera.position.dst2(origin)>TOLERANCE*TOLERANCE;
    }

    // Bound the displacement of every vertex of the mesh, including the
    // effects of steering, wheel spin, suspension, scaling and active aero.
    static boolean stable(BoundingBox box,Matrix4 a,Matrix4 b) {
        float x=Math.max(Math.abs(box.min.x),Math.abs(box.max.x));
        float y=Math.max(Math.abs(box.min.y),Math.abs(box.max.y));
        float z=Math.max(Math.abs(box.min.z),Math.abs(box.max.z));
        float[] m=a.val, n=b.val;
        float displacement2=0;
        for (int i=0;i<3;i++) {
            float bound=Math.abs(m[i+12]-n[i+12])+x*Math.abs(m[i]-n[i])
                    +y*Math.abs(m[i+4]-n[i+4])+z*Math.abs(m[i+8]-n[i+8]);
            displacement2+=bound*bound;
        }
        return displacement2<=TOLERANCE*TOLERANCE;
    }

    void add(Geometry.Part part,Matrix4 model) {
        if (count==pending.size()) pending.add(new Draw());
        Draw draw=pending.get(count);
        draw.part=part;
        draw.model.set(model);
        if (!changed) {
            changed=count>=size || saved.get(count).part!=part
                    || !stable(part.bounds,saved.get(count).model,model);
        }
        count++;
    }

    boolean update(Camera camera) {
        boolean redraw=changed || size!=count;
        int release=redraw ? size : count;
        if (redraw) {
            origin.set(camera.position);
            direction.set(camera.direction);
            up.set(camera.up);
            ArrayList<Draw> old=saved;
            saved=pending;
            pending=old;
            size=count;
        }
        // The unused tail was cleared on the prior swap. A busy intersection
        // must not permanently increase the cost of every empty-road frame.
        for (int i=0;i<release;i++) pending.get(i).part=null;
        return redraw;
    }

    boolean empty() { return size==0; }

    // Use the exact poses which populate the depth texture, including wheel
    // replacements, active body panels, nearby competitors and moving props.
    void bounds(BoundingBox out) {
        out.inf();
        for (int i=0;i<size;i++) {
            Draw draw=saved.get(i);
            out.ext(draw.part.bounds,draw.model);
        }
    }

    void draw(ShaderProgram shader,Matrix4 light) {
        if (empty()) return;
        shader.bind();
        shader.setUniformMatrix("u_light",light);
        Matrix4 previous=null;
        for (int i=0;i<size;i++) {
            Draw draw=saved.get(i);
            if (previous==null || !Arrays.equals(previous.val,draw.model.val)) {
                shader.setUniformMatrix("u_model",draw.model);
                previous=draw.model;
            }
            draw.part.mesh.render(shader,GL20.GL_TRIANGLES);
        }
    }
}
