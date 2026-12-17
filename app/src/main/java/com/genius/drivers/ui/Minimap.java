package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.rendering.RoadDistance;
import com.genius.drivers.world.RegionPacks;
import com.genius.drivers.progression.DriftEvent;
import com.genius.drivers.progression.PickupEvent;
import com.genius.drivers.progression.WorldProgress;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.progression.PlayerProgress;

/** Single-quad moving map. Only the active route needs a dynamically generated texture. */
final class Minimap implements Disposable {
    final MinimapProjection view=new MinimapProjection();
    final WaypointGuide guide=new WaypointGuide();
    private Texture roads, route, alpine, riviera;
    private boolean hasAlpine, hasRiviera;
    private ShaderProgram shader;
    private DriftEvent course;
    private Pixmap path;
    private float left, top;
    private static final float STEP=2; // metres per route texel

    private void load() {
        shader=new ShaderProgram(Gdx.files.internal("shaders/type.vert"),
                Gdx.files.internal("shaders/minimap.frag"));
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        roads=RoadDistance.acquire();
        hasAlpine=Gdx.files.internal("alpine/index.json").exists() &&
                Gdx.files.internal("alpine/roads.png").exists();
        hasRiviera=RegionPacks.riviera() &&
                Gdx.files.internal("riviera/roads.png").exists();
    }

    private static Texture bindRoads(Texture field,String path,int unit) {
        if (field==null) {
            field=new Texture(Gdx.files.internal(path),false);
            field.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
        }
        field.bind(unit);
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
        return field;
    }

    private void setCourse(DriftEvent next) {
        if (course==next) return;
        if (route!=null) {
            route.dispose();
            path.dispose();
            route=null;
            path=null;
        }
        course=next;
        if (next==null) return;

        // Stamp the whole polyline once on entry. The disc clips it even at sharp turns.
        int start=next.startIndex(), end=next.finishIndex();
        left=next.startX();
        top=next.startZ();
        float right=left,bottom=top;
        for (int i=start+1;i<=end;i++) {
            left=Math.min(left,next.x(i));
            right=Math.max(right,next.x(i));
            bottom=Math.min(bottom,next.z(i));
            top=Math.max(top,next.z(i));
        }
        left-=20;
        top+=20;
        path=new Pixmap((int)Math.ceil((right+20-left)/STEP),
                (int)Math.ceil((top+20-bottom)/STEP),Pixmap.Format.Alpha);
        path.setColor(1,1,1,1);
        for (int i=start;i<end;i++) {
            float x=(next.x(i)-left)/STEP,z=(top-next.z(i))/STEP;
            float dx=(next.x(i+1)-next.x(i))/STEP,dz=(next.z(i)-next.z(i+1))/STEP;
            int count=Math.max(1,(int)Math.ceil(Math.sqrt(dx*dx+dz*dz)));
            for (int j=0;j<=count;j++)
                path.fillCircle((int)(x+dx*j/count),(int)(z+dz*j/count),5);
        }
        // Retain the small mask so a GL context recreation can re-upload it.
        route=new Texture(new PixmapTextureData(path,null,false,false,true));
        route.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
    }

    private void marker(VehicleState state,PlayerProgress player) {
        float dx=0,dz=0,kind=0;
        if (course!=null) {
            dx=course.finishX()-state.x;
            dz=course.finishZ()-state.z;
            kind=3;
        } else {
            float nearest=view.range*view.range;
            for (PickupEvent item:player.pickups()) {
                if (item.active()) {
                    kind=3;
                    dx=item.finishX()-state.x;
                    dz=item.finishZ()-state.z;
                    if (item.area()) {
                        float best=Float.MAX_VALUE;
                        for (int j=0;j<item.itemCount();j++) if (item.visible(j)) {
                            float x=item.x(j)-state.x,z=item.z(j)-state.z;
                            if (x*x+z*z<best) { best=x*x+z*z; dx=x; dz=z; }
                        }
                        if (best==Float.MAX_VALUE) kind=0;
                    }
                    shader.setUniformf("u_marker",view.right(dx,dz),view.ahead(dx,dz),kind);
                    return;
                }
                float x=item.mapX()-state.x,z=item.mapZ()-state.z;
                if (x*x+z*z<nearest && item.mapAvailable()) {
                    nearest=x*x+z*z;
                    dx=x; dz=z; kind=2;
                }
            }
            WorldProgress world=player.world();
            for (int i=0;i<world.size();i++) {
                if (!world.isRace(i) || !world.unlocked(i)) continue;
                JsonValue p=world.course(i).require("mapPosition");
                float x=p.getFloat(0)-state.x,z=p.getFloat(2)-state.z;
                if (x*x+z*z<nearest) {
                    nearest=x*x+z*z;
                    dx=x; dz=z; kind=1;
                }
            }
            for (int i=0;i<player.eventCount();i++) {
                DriftEvent item=player.event(i);
                float x=item.mapX()-state.x, z=item.mapZ()-state.z;
                float distance=x*x+z*z;
                if (distance<nearest && item.mapAvailable()) {
                    nearest=distance;
                    dx=x;
                    dz=z;
                    kind=item.timed()?1:2;
                }
            }
        }
        shader.setUniformf("u_marker",view.right(dx,dz),view.ahead(dx,dz),kind);
    }

    void draw(SpriteBatch batch,VehicleState state,PlayerProgress player,float width,MapWaypoint waypoint) {
        view.update(width,state);
        if (view.scale<=0) return;
        if (roads==null) load();
        setCourse(player.event().active()?player.event():null);
        boolean east=hasAlpine && state.x+view.range>=MinimapProjection.ALPINE_LEFT && state.z+view.range>=-3000;
        boolean south=hasRiviera && state.z-view.range<=MinimapProjection.RIVIERA_TOP;
        if (east) alpine=bindRoads(alpine,"alpine/roads.png",2);
        if (south) riviera=bindRoads(riviera,"riviera/roads.png",3);
        boolean guided=route==null && waypoint.active && guide.bind(state,view.range);
        if (route!=null) {
            route.bind(1);
            Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
        }
        batch.setShader(shader);
        batch.begin();
        shader.setUniformf("u_half",MinimapProjection.EXTENT,MinimapProjection.RADIUS);
        shader.setUniformf("u_heading",view.east,view.north);
        shader.setUniformf("u_roads",MinimapProjection.u(state.x),MinimapProjection.v(state.z),
                view.range/MinimapProjection.WIDTH,-view.range/MinimapProjection.HEIGHT);
        shader.setUniformi("u_alpine",east?2:0);
        if (east) {
            float w=alpine.getWidth()*MinimapProjection.ALPINE_TEXEL;
            float h=alpine.getHeight()*MinimapProjection.ALPINE_TEXEL;
            shader.setUniformf("u_east",(state.x-MinimapProjection.ALPINE_LEFT)/w,
                    (MinimapProjection.ALPINE_TOP-state.z)/h,view.range/w,-view.range/h);
        } else shader.setUniformf("u_east",0,0,0,0);
        shader.setUniformi("u_riviera",south?3:0);
        if (south) {
            float w=riviera.getWidth()*MinimapProjection.RIVIERA_DX;
            float h=riviera.getHeight()*MinimapProjection.RIVIERA_DZ;
            shader.setUniformf("u_south",(state.x-MinimapProjection.RIVIERA_LEFT)/w,
                    (MinimapProjection.RIVIERA_TOP-state.z)/h,view.range/w,-view.range/h);
        } else shader.setUniformf("u_south",0,0,0,0);
        shader.setUniformi("u_route",route!=null || guided?1:0);
        shader.setUniformi("u_guided",guided?1:0);
        if (guided) guide.project(shader,state,view.range);
        else if (route!=null) {
            float w=path.getWidth()*STEP,h=path.getHeight()*STEP;
            shader.setUniformf("u_track",(state.x-left)/w,(top-state.z)/h,view.range/w,-view.range/h);
        } else shader.setUniformf("u_track",0,0,0,0);
        marker(state,player);
        if (waypoint.active) {
            boolean far=view.projectWaypoint(waypoint.x-state.x,waypoint.z-state.z);
            shader.setUniformf("u_waypoint",view.waypointX,view.waypointY,far?2:1);
        } else shader.setUniformf("u_waypoint",0,0,0);
        float side=MinimapProjection.EXTENT*view.scale;
        batch.draw(roads,view.x-side,view.y-side,2*side,2*side);
        batch.end();
        batch.setShader(null);
    }

    @Override public void dispose() {
        guide.dispose();
        setCourse(null);
        if (alpine!=null) alpine.dispose();
        if (riviera!=null) riviera.dispose();
        if (roads!=null) {
            RoadDistance.release(roads);
            roads=null;
        }
        if (shader!=null) shader.dispose();
    }
}
