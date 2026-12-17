package com.genius.drivers.rendering;

import android.content.Context;
import android.content.Intent;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Matrix4;
import com.genius.drivers.MainActivity;
import java.nio.ByteBuffer;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Exercise the actual D24, horizon and temporal shaders without a content pack. */
@RunWith(AndroidJUnit4.class)
public final class GtaoTest {
    private static ByteBuffer stripe(int w,int y) {
        ByteBuffer row=ByteBuffer.allocateDirect(32*4);
        Gdx.gl.glReadPixels(w/2-16,y,32,1,GL20.GL_RGBA,GL20.GL_UNSIGNED_BYTE,row);
        return row;
    }

    private static void panel(PerspectiveCamera camera,int x,int y,int w,int h,float z,float mask) {
        float[] m=camera.projection.val;
        GL20 gl=Gdx.gl;
        gl.glScissor(x,y,w,h);
        gl.glClearColor(140/255f,140/255f,140/255f,mask);
        gl.glClearDepthf(z==0 ? 1 : .5f*(1-m[Matrix4.M22]+m[Matrix4.M23]/z));
        gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
    }

    private static void scene(EnhancedPost post) {
        int w=post.width(),h=post.height();
        PerspectiveCamera camera=new PerspectiveCamera(60,w,h);
        camera.near=.16f;
        camera.far=1200;
        camera.update();
        GL20 gl=Gdx.gl;
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glDepthMask(true);
        post.begin(camera,new Matrix4());
        gl.glEnable(GL20.GL_SCISSOR_TEST);
        // World, loose actor and player have the same 15 cm ledge. The last
        // two stripes put an unrelated silhouette and the sky behind it.
        float[] masks={0,.5f,.75f,0,1};
        for (int i=0;i<5;i++) {
            int y=i*h/5,height=(i+1)*h/5-y;
            panel(camera,0,y,w,height,i==4?0:4,masks[i]);
            panel(camera,0,y,w/2,height,i==3?2:3.85f,masks[i]);
        }
        gl.glDisable(GL20.GL_SCISSOR_TEST);
        gl.glClearDepthf(1);
        post.resolve(camera);
        for (int i=0;i<5;i++) {
            ByteBuffer row=stripe(Gdx.graphics.getBackBufferWidth(),(2*i+1)*Gdx.graphics.getBackBufferHeight()/10);
            int darkest=255;
            for (int p=0;p<32;p++) {
                int r=row.get(4*p)&255;
                if (p<14 || i>=3) assertEquals("Foreground, distant or sky",140,r,1);
                if (p>=16) darkest=Math.min(darkest,r);
            }
            if (i<3) assertTrue("Expected bounded contact in mask "+i+": "+darkest,
                    darkest>=98 && darkest<137);
        }
    }

    private static Mesh plate(float x,float z) {
        CabinMesh plate=new CabinMesh();
        plate.panel(CabinMesh.MATTE,x,0,z,4000,2000);
        return plate.upload();
    }

    private static int contact(RenderTarget field) {
        field.begin();
        ByteBuffer pixels=stripe(field.getWidth(),field.getHeight()/2);
        field.end();
        int peak=0;
        for (int p=0;p<32;p++) peak=Math.max(peak,pixels.get(4*p)&255);
        return peak;
    }

    private static void cabin(EnhancedPost post) {
        CabinGtao cabin=new CabinGtao(EnhancedPost.source("cockpit.vert"));
        Mesh dash=plate(0,-750), wheel=plate(-2000,0);
        try {
            float aspect=(float)post.width()/post.height();
            Matrix4 pose=new Matrix4().setToTranslation(0,0,-730);
            RenderTarget field=cabin.render(post,aspect,dash,wheel,pose);
            int peak=contact(field);
            assertTrue("20 mm cabin contact",peak>20);
            assertEquals(peak,contact(cabin.render(post,aspect,dash,wheel,pose)));
            // Mutate the same pose object. A stale field would shadow the
            // dashboard even after the wheel moves beyond the cabin radius.
            pose.setToTranslation(0,0,-480);
            assertEquals(0,contact(cabin.render(post,aspect,dash,wheel,pose)));
        } finally {
            wheel.dispose();
            dash.dispose();
            cabin.dispose();
        }
    }

    @Test public void resolvesOnlyLocalContactsAndUpdatesCabinDepth() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent launch=new Intent(app,MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("run","bench");
        try (ActivityScenario<MainActivity> activity=ActivityScenario.launch(launch)) {
            FutureTask<Void> test=new FutureTask<>(()->{
                EnhancedPost post=new EnhancedPost();
                try {
                    post.prepare();
                    scene(post);
                    cabin(post);
                    assertEquals(GL20.GL_NO_ERROR,Gdx.gl.glGetError());
                } finally {
                    Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
                    post.dispose();
                }
                return null;
            });
            activity.onActivity(host->host.postRunnable(test));
            test.get(60,TimeUnit.SECONDS);
        }
    }
}
