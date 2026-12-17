package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix3;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.ObjectMap;

/**
 * The ordinary surface program also collects the common uniforms of an Enhanced
 * view. Choose a prelinked program at each pass boundary. This keeps wind updates,
 * street-light selection, texture binds and trail uploads once per camera.
 */
final class SurfacePrograms extends ShaderProgram {
    enum Pass { ROADS, TERRAIN, VEGETATION, HIGHLANDS, VEHICLES, GENERAL }

    // The world collector tests cutouts first. Preserve the full material path
    // for unusual imports (for instance a circuit containing glass) as a batch.
    static Pass world(int pass,WorldDrawList.Pass queue) {
        for (int i=0;i<queue.size;i++) {
            Geometry.Part p=queue.get(i).part;
            int flags=pass==0 ? p.flags&~(AlpinePack.LAKE|AlpinePack.LIGHTS)
                    : pass==2 ? p.flags&~AlpinePack.TWO_SIDED : p.flags;
            flags &= ~AlpinePack.WINTER_MATERIALS;
            if (flags!=(pass==2 ? 1 : 0) || (p.terrain!=null)!=(pass==1)) return Pass.GENERAL;
        }
        return pass==0 ? Pass.ROADS : pass==1 ? Pass.TERRAIN : Pass.VEGETATION;
    }

    static String specialize(String source,Pass pass) {
        if (pass==Pass.GENERAL) return source;
        int line=source.indexOf('\n')+1;
        return source.substring(0,line)+"#define OUTDOOR\n#define "+pass.name()+"\n"+source.substring(line);
    }

    private final ShaderProgram[] programs=new ShaderProgram[Pass.values().length];
    private final Uniform[][] inputs=new Uniform[programs.length][];
    private final ObjectMap<String,Uniform> common=new ObjectMap<>();
    private boolean recording, specialized;
    private long view;

    SurfacePrograms() {
        this(EnhancedPost.source("surface.vert"),EnhancedPost.source("surface.frag")
                .replace("// HEADLAMPS",EnhancedPost.source("headlamps.glsl"))
                .replace("// ALPINE WINTER",EnhancedPost.source("alpineWinter.glsl"))
                .replace("// ALPINE CAR SNOW",EnhancedPost.source("alpineCarSnow.glsl")));
    }

    private SurfacePrograms(String vertex,String fragment) {
        super(vertex,fragment);
        if (!isCompiled()) throw new IllegalStateException(getLog());
        for (String name:getUniforms()) common.put(name,new Uniform(name));
        for (Pass pass:Pass.values()) {
            ShaderProgram program=pass==Pass.GENERAL ? this :
                    new Material(vertex,specialize(fragment,pass));
            programs[pass.ordinal()]=program;
            String[] names=program.getUniforms();
            Uniform[] active=new Uniform[names.length];
            for (int i=0;i<names.length;i++) active[i]=common.get(names[i]);
            inputs[pass.ordinal()]=active;
            // Some shared binders run within a pass. Resolve only the known
            // surface interface as optional, never change ShaderProgram.pedantic.
            if (program!=this)
                for (String name:getUniforms()) program.fetchUniformLocation(name,false);
        }
    }

    void beginView(boolean outdoor) {
        recording=specialized=outdoor;
        view++;
        if (!outdoor) bind();
    }

    ShaderProgram select(Pass pass) {
        recording=false;
        if (!specialized) return this;
        ShaderProgram program=programs[pass.ordinal()];
        program.bind();
        for (Uniform input:inputs[pass.ordinal()])
            if (input!=null && input.view==view) input.apply(program);
        return program;
    }

    @Override public void dispose() {
        for (ShaderProgram program:programs) if (program!=this) program.dispose();
        super.dispose();
    }

    // Values live only until the last pass of this view starts. Matrix and
    // light-list storage belongs to the camera's binders and remains stable
    // throughout that interval. Vector setters below copy their components.
    private static final class Uniform {
        final String name;
        long view;
        int width,integer,offset,length;
        float x,y,z,w;
        float[] array;
        Matrix3 m3;
        Matrix4 m4;

        Uniform(String name) { this.name=name; }

        void apply(ShaderProgram shader) {
            if (shader instanceof Material && !((Material)shader).changed(this)) return;
            int location=shader.getUniformLocation(name);
            switch (width) {
                case 0: shader.setUniformi(location,integer); break;
                case 1: shader.setUniformf(location,x); break;
                case 2: shader.setUniformf(location,x,y); break;
                case 3: shader.setUniformf(location,x,y,z); break;
                case 4: shader.setUniformf(location,x,y,z,w); break;
                case 9: shader.setUniformMatrix(location,m3); break;
                case 16: shader.setUniformMatrix(location,m4); break;
                case -3: shader.setUniform3fv(location,array,offset,length); break;
                case -4: shader.setUniform4fv(location,array,offset,length); break;
                default: throw new AssertionError(name);
            }
        }
    }

    // The same camera is replayed into several linked programs. Keep a shadow of
    // the last recorded scalar/vector values in each program, including changes
    // made between draws. Matrices and arrays are mutable and always sent.
    private static final class Material extends ShaderProgram {
        private final ObjectMap<String,Value> values=new ObjectMap<>();

        Material(String vertex,String fragment) {
            super(vertex,fragment);
            if (!isCompiled()) throw new IllegalStateException(getLog());
            for (String name:getUniforms()) values.put(name,new Value());
        }

        @Override protected int createProgram() {
            // Called during superclass construction and on context restoration.
            // The new program can have the very same numerical GL handle.
            if (values!=null) for (Value value:values.values()) value.valid=false;
            return super.createProgram();
        }

        boolean changed(Uniform u) {
            if (u.width<0 || u.width>4) return true;
            Value v=values.get(u.name);
            return v==null || v.changed(u.integer,u.x,u.y,u.z,u.w);
        }

        // Shared binders and individual parts set uniforms by name. Respect
        // their writes as well, especially u_brake, u_capture and u_resolve.
        @Override public void setUniformi(String name,int i) {
            Value v=values.get(name);
            if (v==null || v.changed(i,0,0,0,0)) super.setUniformi(name,i);
        }
        @Override public void setUniformf(String name,float x) {
            Value v=values.get(name);
            if (v==null || v.changed(0,x,0,0,0)) super.setUniformf(name,x);
        }
        @Override public void setUniformf(String name,float x,float y) {
            Value v=values.get(name);
            if (v==null || v.changed(0,x,y,0,0)) super.setUniformf(name,x,y);
        }
        @Override public void setUniformf(String name,float x,float y,float z) {
            Value v=values.get(name);
            if (v==null || v.changed(0,x,y,z,0)) super.setUniformf(name,x,y,z);
        }
        @Override public void setUniformf(String name,float x,float y,float z,float w) {
            Value v=values.get(name);
            if (v==null || v.changed(0,x,y,z,w)) super.setUniformf(name,x,y,z,w);
        }
    }

    static final class Value {
        boolean valid;
        private int integer;
        private float x,y,z,w;
        boolean changed(int integer,float x,float y,float z,float w) {
            if (valid && this.integer==integer && this.x==x && this.y==y && this.z==z && this.w==w)
                return false;
            this.integer=integer;
            this.x=x;
            this.y=y;
            this.z=z;
            this.w=w;
            valid=true;
            return true;
        }
    }

    private Uniform store(String name,int width) {
        Uniform input=common.get(name);
        if (input==null) throw new IllegalArgumentException("Unknown surface uniform "+name);
        input.width=width;
        input.view=view;
        return input;
    }

    @Override public void setUniformi(String name,int v) {
        if (!recording) super.setUniformi(name,v);
        else store(name,0).integer=v;
    }
    @Override public void setUniformf(String name,float x) {
        if (!recording) super.setUniformf(name,x);
        else store(name,1).x=x;
    }
    @Override public void setUniformf(String name,float x,float y) {
        if (!recording) super.setUniformf(name,x,y);
        else { Uniform u=store(name,2); u.x=x; u.y=y; }
    }
    @Override public void setUniformf(String name,float x,float y,float z) {
        if (!recording) super.setUniformf(name,x,y,z);
        else { Uniform u=store(name,3); u.x=x; u.y=y; u.z=z; }
    }
    @Override public void setUniformf(String name,float x,float y,float z,float w) {
        if (!recording) super.setUniformf(name,x,y,z,w);
        else { Uniform u=store(name,4); u.x=x; u.y=y; u.z=z; u.w=w; }
    }
    @Override public void setUniformMatrix(String name,Matrix3 m) {
        if (!recording) super.setUniformMatrix(name,m);
        else store(name,9).m3=m;
    }
    @Override public void setUniformMatrix(String name,Matrix4 m) {
        if (!recording) super.setUniformMatrix(name,m);
        else store(name,16).m4=m;
    }
    @Override public void setUniform3fv(String name,float[] values,int offset,int length) {
        if (!recording) super.setUniform3fv(name,values,offset,length);
        else { Uniform u=store(name,-3); u.array=values; u.offset=offset; u.length=length; }
    }
    @Override public void setUniform4fv(String name,float[] values,int offset,int length) {
        if (!recording) super.setUniform4fv(name,values,offset,length);
        else { Uniform u=store(name,-4); u.array=values; u.offset=offset; u.length=length; }
    }
}
