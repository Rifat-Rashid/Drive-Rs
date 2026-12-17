package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.genius.drivers.world.RegionPacks;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.rendering.RoadDistance;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lazy offline directions. Disk reads and graph searches never run on the GL thread. */
final class WaypointGuide implements Disposable {
    private ExecutorService worker;
    private StreetMap streets;
    private CompletableFuture<StreetMap.Point[]> request;
    private StreetMap.Point[] path;
    private float pinX,pinZ,fromX,fromY,fromZ;
    private boolean unavailable;

    private static StreetMap load() {
        // Keep the compressed PNG off the Java heap during native decode. Pinning the
        // byte array for this 12-megapixel image can stall GC even on a worker thread.
        byte[] bytes=Gdx.files.internal(RoadDistance.FIELD).readBytes();
        ByteBuffer encoded=ByteBuffer.allocateDirect(bytes.length);
        encoded.put(bytes);
        Pixmap field=new Pixmap(encoded,0,bytes.length);
        StreetMap map;
        try {
            map=new StreetMap(field.getPixels(),field.getWidth(),field.getHeight(),
                    MinimapProjection.LEFT,MinimapProjection.TOP,MinimapProjection.TEXEL);
        } finally { field.dispose(); }
        RoadDistance.readSurfaces(map::heights);
        if (Gdx.files.internal("alpine/index.json").exists()) {
            try {
                map.connect(ByteBuffer.wrap(Gdx.files.internal("alpine/navigation.bin").readBytes()));
            } catch (RuntimeException e) {
                // A missing or mismatched optional file must not disable original directions.
                Gdx.app.error("Minimap","Cannot connect Alpine directions",e);
            }
        }
        if (RegionPacks.riviera()) {
            try {
                map.connectRegion(ByteBuffer.wrap(Gdx.files.internal("riviera/navigation.bin").readBytes()));
            } catch (RuntimeException e) {
                Gdx.app.error("Minimap","Cannot connect Riviera directions",e);
            }
        }
        return map;
    }

    StreetMap.Point[] preview() { return path; }

    void update(VehicleState car,MapWaypoint waypoint,boolean enabled) {
        if (!enabled || !waypoint.active) {
            path=null;
            return;
        }
        if (unavailable) return;
        boolean moved=waypoint.x!=pinX || waypoint.z!=pinZ;
        if (moved) path=null;
        if (request!=null) {
            if (!request.isDone()) return;
            try {
                if (!moved) path=request.join();
            } catch (RuntimeException e) {
                Gdx.app.error("Minimap","Cannot load directions",e);
                unavailable=true;
                return;
            } finally { request=null; }
        }
        float dx=car.x-fromX,dy=car.y-fromY,dz=car.z-fromZ;
        float delta=dx*dx+dz*dz+4*dy*dy;
        // Re-snap every few metres. Teleports must not display the previous street.
        if (path!=null && delta<36) return;
        if (delta>64*64) path=null;
        if (worker==null) worker=Executors.newSingleThreadExecutor(r->new Thread(r,"Waypoint roads"));
        fromX=car.x;
        fromY=car.y;
        fromZ=car.z;
        pinX=waypoint.x;
        pinZ=waypoint.z;
        request=CompletableFuture.supplyAsync(()->{
            if (streets==null) streets=load();
            if (Thread.currentThread().isInterrupted()) return null;
            return streets.route(fromX,fromY,fromZ,pinX,pinZ);
        },worker);
    }

    // A fixed-size local mask follows the car, so even a cross-island route has bounded GL cost.
    private static final int SIZE=512;
    private Pixmap pixels;
    private byte[] alpha;
    private Texture texture;
    private StreetMap.Point first,last;
    private float left,top,span;

    private float u(float x) { return (x-left)/span; }
    private float v(float z) { return (top-z)/span; }

    /** Distance to the nearest segment. Store a soft profile for a smooth, outlined stroke. */
    private void segment(float x,float y,float endX,float endY) {
        float dx=endX-x,dy=endY-y,length2=dx*dx+dy*dy;
        int minX=Math.max(0,(int)Math.min(x,endX)-11);
        int minY=Math.max(0,(int)Math.min(y,endY)-11);
        int maxX=Math.min(SIZE-1,(int)Math.max(x,endX)+11);
        int maxY=Math.min(SIZE-1,(int)Math.max(y,endY)+11);
        for (int j=minY;j<=maxY;j++) for (int i=minX;i<=maxX;i++) {
            float a=i+.5f-x,b=j+.5f-y;
            float t=length2==0?0:Math.max(0,Math.min(1,(a*dx+b*dy)/length2));
            a-=t*dx;
            b-=t*dy;
            float d=a*a+b*b;
            if (d>=121) continue;
            int at=j*SIZE+i;
            alpha[at]=(byte)Math.max(alpha[at]&255,255-(int)(Math.sqrt(d)*(255/11f)));
        }
    }

    boolean bind(VehicleState car,float range) {
        if (path==null || path.length<2) return false;
        if (first!=path[0] || last!=path[path.length-1] ||
                Math.abs(u(car.x)-.5f)>.06f || Math.abs(v(car.z)-.5f)>.06f || range>span*.43f) {
            first=path[0];
            last=path[path.length-1];
            span=range*2.5f;
            left=car.x-span*.5f;
            top=car.z+span*.5f;
            if (alpha==null) {
                alpha=new byte[SIZE*SIZE];
                pixels=new Pixmap(SIZE,SIZE,Pixmap.Format.Alpha);
            } else Arrays.fill(alpha,(byte)0);
            for (int i=1;i<path.length;i++) {
                StreetMap.Point p=path[i-1],q=path[i];
                float x=u(p.x),y=v(p.z);
                if (x<0 || x>1 || y<0 || y>1) break;
                segment(x*SIZE,y*SIZE,u(q.x)*SIZE,v(q.z)*SIZE);
            }
            pixels.getPixels().put(alpha).rewind();
            if (texture==null) {
                texture=new Texture(new PixmapTextureData(pixels,null,false,false,true));
                texture.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
            } else {
                texture.bind(1);
                Gdx.gl.glTexSubImage2D(GL20.GL_TEXTURE_2D,0,0,0,SIZE,SIZE,GL20.GL_ALPHA,
                        GL20.GL_UNSIGNED_BYTE,pixels.getPixels());
            }
        }
        texture.bind(1);
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
        return true;
    }

    void project(ShaderProgram shader,VehicleState state,float range) {
        shader.setUniformf("u_track",u(state.x),v(state.z),range/span,-range/span);
    }

    @Override public void dispose() {
        if (worker!=null) worker.shutdownNow();
        if (texture!=null) texture.dispose();
        if (pixels!=null) pixels.dispose();
    }
}
