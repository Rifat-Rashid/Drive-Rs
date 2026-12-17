package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;

/** Enhanced in-car view. The instrument panel and wheel are new cabin designs.
 * The exterior, world, physics state and chase camera use their usual units. */
public final class Cockpit implements Disposable {
    public boolean active;
    public float light=1, maxRpm=8000;

    private final Vector3 seat=new Vector3();
    private final Quaternion rotation=new Quaternion();
    private final Matrix4 model=new Matrix4(),wheelPose=new Matrix4();
    private String vehicle;
    private float width,height,length,origin;
    private int left,right;
    private boolean seated,metric;
    private ShaderProgram shader;
    private CabinGtao gtao;
    private Texture type;
    private Mesh cabin,wheel,needle;
    private CockpitDesign design;
    private Windshield windshield;
    private EnhancedPost post;
    private Texture outdoor;
    private float glassTime,rain;

    void advanceGlass(float delta) { glassTime+=delta; }

    void glass(EnhancedPost post,float amount,VehicleState state) {
        glass(post,amount,0,state);
    }

    void glass(EnhancedPost post,float amount,float snowfall,VehicleState state) {
        this.post=post;
        rain=Math.min(1,amount+snowfall);
        outdoor=rain>0 ? post.resolved() : null;
        if (rain>0 && windshield==null) windshield=new Windshield();
        if (windshield!=null)
            windshield.rain.advance(glassTime,amount,snowfall,state,seat.x>.12f?-1:1);
        glassTime=0;
    }

    public void select(String id,float[] size,VehicleConfig config) {
        if (!id.equals(vehicle)) releaseMeshes();
        if (windshield!=null) windshield.rain.clear();
        vehicle=id;
        width=size[0];
        height=size[1];
        length=size[2];
        left=right=-1;
        // Use the same primary front pair as WheelControl, including multi-axle trucks.
        for (int i=0;i<config.count;i++) {
            if (config.wheelZ[i]<=0) continue;
            if (config.wheelX[i]<0 && left<0) left=i;
            if (config.wheelX[i]>=0 && right<0) right=i;
        }
        origin=config.radius[left]-config.wheelY[left]
                +config.suspensionDistance[left]*(1-config.target[left]);
        seated=false;
    }

    static void seat(Vector3 local,String id,float width,float height,float length,float origin,JsonValue occupant) {
        if (occupant!=null) {
            // Eye estimate from the head of the seated driver mesh. Its local +Z
            // after coordinate conversion points toward the back of the seat.
            local.set(-.211f,.827f,.452f).mul(new Matrix4(occupant.asFloatArray()));
        } else {
            float side=id.equals("NissanGTR") ? 1 : -1;
            local.set(side*width*.18f,height*.83f-origin,length*.041f);
            // Align the custom models with their modeled seat bolsters.
            if (id.equals("LaFerrari")) local.set(-.329f,.307f,-.035f);
            if (id.equals("PaganiHuayra")) local.set(-.351f,.376f,.274f);
            if (id.equals("VeyronSS")) local.set(-.36f,.384f,.276f);
        }
    }

    private void ensureSeat() {
        if (!seated) {
            JsonValue car=new JsonReader().parse(Gdx.files.internal("local/showcase/showcase.json")).get(vehicle);
            seat(seat,vehicle,width,height,length,origin,car==null?null:car.get("driver"));
            seated=true;
        }
    }

    public void position(PerspectiveCamera camera,VehicleState s) {
        ensureSeat();
        pose(s,rotation,seat,camera.position,camera.direction,camera.up);
        camera.fieldOfView=58;
        camera.update();
    }

    static void pose(VehicleState state,Quaternion q,Vector3 seat,Vector3 eye,Vector3 direction,Vector3 up) {
        Coordinates.rotation(q,state.qx,state.qy,state.qz,state.qw);
        eye.set(seat).mul(q).add(state.x,state.y,-state.z);
        direction.set(0,-.093f,-1).nor().mul(q);
        up.set(0,1,-.093f).nor().mul(q);
    }

    static float speed(float mph,boolean metric) {
        return Math.abs(mph)*(metric?1.609344f:1);
    }

    static int gearGlyph(int gear,boolean shifting) {
        return shifting?12:gear==-1?10:gear<1?11:Math.min(gear,9);
    }

    static float steering(float left,float right) {
        // Visual quick rack. Positive front wheel angles turn clockwise in this view.
        return MathUtils.clamp(-5.5f*(left+right),-405,405);
    }

    static float angle(float value,float end) {
        return 218-256*MathUtils.clamp(value/end,0,1);
    }

    /** The loading screen covers this single draw. This also uploads the three
     * buffers and exercises both shader programs on deferred drivers. */
    void preload(EnhancedPost post,boolean metric) {
        ensureSeat();
        if (cabin==null || this.metric!=metric) {
            prepare(metric);
            this.post=post;
            float aspect=(float)Gdx.graphics.getWidth()/Gdx.graphics.getHeight();
            drawPanel(aspect,0,0,0,0,false);
            this.post=null;
        }
        else gtao.prepare(post);
    }

    private void prepare(boolean metric) {
        if (shader==null) {
            String vertex=EnhancedPost.source("cockpit.vert");
            shader=EnhancedPost.program(vertex,EnhancedPost.source("cockpit.frag")
                    .replace("// GTAO",EnhancedPost.source("gtao.glsl")));
            gtao=new CabinGtao(vertex);
            type=new Texture(Gdx.files.internal("local/type/label.png"));
            type.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        }
        if (cabin!=null && this.metric==metric) return;
        releaseMeshes();
        ensureSeat();
        this.metric=metric;
        design=new CockpitDesign(vehicle,seat.x,height,metric);
        JsonValue face=new JsonReader().parse(Gdx.files.internal("local/type/metrics.json")).require("label");
        cabin=design.dashboard(face).upload();
        wheel=design.wheel().upload();
        needle=design.needle().upload();
    }

    /** Composite after the outdoor resolve. A fresh depth range keeps the analogue
     * instruments crisp and does not feed the moving hands back into scene history. */
    public void draw(PerspectiveCamera camera,DriveCommand input,float mph,float rpm,
                     int gear,boolean shifting,boolean metric) {
        if (!active) return;
        prepare(metric);
        drawPanel(camera.viewportWidth/camera.viewportHeight,
                steering(input.steerDegrees[left],input.steerDegrees[right]),mph,rpm,gear,shifting);
    }

    private void drawPanel(float aspect,float steer,float mph,float rpm,int gear,boolean shifting) {
        GL20 gl=Gdx.gl;
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glEnable(GL20.GL_DEPTH_TEST);
        gl.glDepthFunc(GL20.GL_LESS);
        gl.glDepthMask(true);
        gl.glDisable(GL20.GL_BLEND);
        wheelPose.setToTranslation(0,-259,-493).rotate(Vector3.X,-9).rotate(Vector3.Z,steer);
        Texture occlusion=gtao.render(post,aspect,cabin,wheel,wheelPose).getColorBufferTexture();
        gl.glClear(GL20.GL_DEPTH_BUFFER_BIT);
        gl.glEnable(GL20.GL_BLEND);
        gl.glBlendFuncSeparate(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA,GL20.GL_ONE,GL20.GL_ONE_MINUS_SRC_ALPHA);
        if (outdoor!=null) {
            gl.glDisable(GL20.GL_DEPTH_TEST);
            windshield.draw(outdoor,seat.x>.12f?-1:1,height>1.77f,light,rain);
            gl.glEnable(GL20.GL_DEPTH_TEST);
            outdoor=null;
        }
        shader.bind();
        occlusion.bind(3);
        type.bind(0);
        shader.setUniformi("u_face",0);
        shader.setUniformi("u_gtao",3);
        shader.setUniformf("u_sceneScale",(float)post.width()/Gdx.graphics.getBackBufferWidth(),
                (float)post.height()/Gdx.graphics.getBackBufferHeight());
        shader.setUniformf("u_aspect",aspect);
        shader.setUniformf("u_light",MathUtils.clamp(light,.1f,1));
        shader.setUniformf("u_engine",rpm/10000f,maxRpm/10000f);
        int reading=Math.min(999,(int)speed(mph,metric));
        shader.setUniformf("u_digits",reading>=100?reading/100:-1,reading>=10?reading/10%10:-1,
                reading%10,gearGlyph(gear,shifting));
        model.idt();
        render(cabin);
        hand(-1,angle(rpm,10000));
        hand(1,angle(speed(mph,metric),design.limit));
        model.set(wheelPose);
        render(wheel);
        gl.glActiveTexture(GL20.GL_TEXTURE3);
        gl.glBindTexture(GL20.GL_TEXTURE_2D,0);
        gl.glActiveTexture(GL20.GL_TEXTURE0);
        gl.glDisable(GL20.GL_BLEND);
        gl.glDisable(GL20.GL_DEPTH_TEST);
        gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
    }

    private void hand(int side,float angle) {
        model.setToTranslation(side*CockpitDesign.X,CockpitDesign.Y,CockpitDesign.Z+5)
                .rotate(Vector3.Z,angle);
        render(needle);
    }

    private void render(Mesh mesh) {
        shader.setUniformMatrix("u_model",model);
        mesh.render(shader,GL20.GL_TRIANGLES);
    }

    private void releaseMeshes() {
        if (cabin!=null) cabin.dispose();
        if (wheel!=null) wheel.dispose();
        if (needle!=null) needle.dispose();
        cabin=wheel=needle=null;
    }

    /** Drop the transient view, including the rain sequence, on every exit. */
    public void leave() {
        if (windshield!=null) windshield.dispose();
        windshield=null;
        post=null;
        outdoor=null;
        glassTime=0;
    }

    @Override public void dispose() {
        leave();
        releaseMeshes();
        if (type!=null) type.dispose();
        if (shader!=null) shader.dispose();
        if (gtao!=null) gtao.dispose();
        type=null;
        shader=null;
        gtao=null;
    }
}
