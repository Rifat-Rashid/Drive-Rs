package com.genius.drivers.rendering;

import android.content.Context;
import android.content.Intent;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.genius.drivers.MainActivity;
import java.nio.ByteBuffer;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Exercise the display-depth contract with the real post shaders and no content pack. */
@RunWith(AndroidJUnit4.class)
public final class PostPresentationTest {
    private static int pixel(int quarter) {
        ByteBuffer rgba=ByteBuffer.allocateDirect(4);
        Gdx.gl.glReadPixels(Gdx.graphics.getBackBufferWidth()*quarter/4,Gdx.graphics.getBackBufferHeight()/2,
                1,1,GL20.GL_RGBA,GL20.GL_UNSIGNED_BYTE,rgba);
        return rgba.getInt(0);
    }

    private static int[] frame(EnhancedPost post,ShaderProgram probe,boolean colorOnly,float initialDepth) {
        GL20 gl=Gdx.gl;
        gl.glDisable(GL20.GL_CULL_FACE);
        gl.glDepthMask(true);
        gl.glClearDepthf(initialDepth);
        gl.glClear(GL20.GL_DEPTH_BUFFER_BIT);
        PerspectiveCamera camera=new PerspectiveCamera(60,post.width(),post.height());
        post.begin(camera,new Matrix4());
        // The left half is nearer than the probe at 0.5, the right is farther.
        gl.glClearColor(0,0,1,0);
        gl.glClearDepthf(.75f);
        gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
        gl.glEnable(GL20.GL_SCISSOR_TEST);
        gl.glScissor(0,0,post.width()/2,post.height());
        gl.glClearColor(1,0,0,0);
        gl.glClearDepthf(.25f);
        gl.glClear(GL20.GL_COLOR_BUFFER_BIT|GL20.GL_DEPTH_BUFFER_BIT);
        gl.glDisable(GL20.GL_SCISSOR_TEST);
        gl.glClearDepthf(1);
        if (colorOnly) post.resolve(camera,true);
        else post.resolve(camera);
        int left=pixel(1),right=pixel(3);
        assertEquals(255,left&255);
        assertEquals(255,right&255);
        assertNotEquals(left,right);
        gl.glEnable(GL20.GL_DEPTH_TEST);
        probe.bind();
        gl.glDrawArrays(GL20.GL_TRIANGLES,0,3);
        int green=0x00ff00ff;
        assertEquals(colorOnly && initialDepth>.5f ? green : left,pixel(1));
        assertEquals(colorOnly && initialDepth<.5f ? right : green,pixel(3));
        assertEquals(GL20.GL_NO_ERROR,gl.glGetError());
        return new int[]{left,right};
    }

    @Test public void colorMatchesAndOnlyDefaultResolveReplacesDisplayDepth() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent launch=new Intent(app,MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("run","bench");
        try (ActivityScenario<MainActivity> activity=ActivityScenario.launch(launch)) {
            FutureTask<Void> test=new FutureTask<>(()->{
                EnhancedPost post=new EnhancedPost();
                ShaderProgram probe=EnhancedPost.program(EnhancedPost.source("post.vert"),
                        "#version 300 es\nprecision highp float; out vec4 result;"
                                +"void main(){result=vec4(0.,1.,0.,1.);}");
                try {
                    post.prepare();
                    int[] reference=frame(post,probe,false,1);
                    assertArrayEquals(reference,frame(post,probe,true,1));
                    assertArrayEquals(reference,frame(post,probe,true,0));
                    assertArrayEquals(reference,frame(post,probe,false,0));
                } finally {
                    Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
                    probe.dispose();
                    post.dispose();
                }
                return null;
            });
            activity.onActivity(host->host.postRunnable(test));
            test.get(60,TimeUnit.SECONDS);
        }
    }
}
