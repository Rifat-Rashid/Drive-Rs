package com.genius.drivers.rendering;

import android.content.Context;
import android.content.Intent;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.genius.drivers.MainActivity;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNoException;

/** Read the outdoor vertex program's diffuse return and sky fraction before tone mapping. */
@RunWith(AndroidJUnit4.class)
public final class IrradianceTest {
    private static int[] sample(ShaderProgram shader,float x,float y,float z) {
        shader.setUniformf("point",x,y,-z);
        Gdx.gl.glDrawArrays(GL20.GL_TRIANGLES,0,3);
        ByteBuffer pixel=ByteBuffer.allocateDirect(4);
        Gdx.gl.glReadPixels(0,0,1,1,GL20.GL_RGBA,GL20.GL_UNSIGNED_BYTE,pixel);
        return new int[]{pixel.get(0)&255,pixel.get(1)&255,pixel.get(2)&255,pixel.get(3)&255};
    }

    private static void check() {
        String vertex=EnhancedPost.source("surface.vert").replace("void main()", "void drawMesh()")
                +"\nuniform vec3 point;\nvoid main(){\n"
                +"ray=vec3(0.,0.,4.); indirectLight=transport(point,vec3(1.,0.,0.));\n"
                +"gl_Position=vec4(gl_VertexID==1?3.:-1.,gl_VertexID==2?3.:-1.,0.,1.);\n}";
        ShaderProgram shader=EnhancedPost.program(vertex,"#version 300 es\nprecision highp float;\n"
                +"in vec4 indirectLight; out vec4 result; void main(){result=indirectLight;}");
        RenderTarget target=new RenderTarget(1,1,false);
        IrradianceField field=new IrradianceField();
        target.begin();
        try {
            Gdx.gl.glDisable(GL20.GL_BLEND);
            Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
            Gdx.gl.glDisable(GL20.GL_CULL_FACE);
            shader.bind();
            field.bind(shader,true);
            int[] sand=sample(shader,-3794,13,2153);
            int[] grass=sample(shader,-3210,26,1575);
            assertTrue("Warm sand",sand[0]>sand[1] && sand[1]>sand[2]);
            assertTrue("Green verge",grass[1]>grass[0] && grass[0]>grass[2]);
            int[] upper=sample(shader,-1244,26,1343);
            int[] lower=sample(shader,-1244,16,1343);
            assertTrue("Deck clearance",upper[3]>190 && lower[3]+60<upper[3]);
            assertTrue("Mountain tunnel",sample(shader,4094,26,-1816)[3]<80);
            field.bind(shader,false);
            assertArrayEquals(new int[]{0,0,0,255},sample(shader,4094,26,-1816));
            assertEquals(GL20.GL_NO_ERROR,Gdx.gl.glGetError());
        } finally {
            target.end();
            target.dispose();
            field.dispose();
            shader.dispose();
            Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
        }
    }

    @Test public void localReturnAndBridgeClearance() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        try (InputStream stream=app.getAssets().open("local/highlands/irradiance.png")) {
            assertTrue(stream.read()>=0);
        } catch (IOException e) { assumeNoException(e); }
        Intent start=new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("run","bench");
        try (ActivityScenario<MainActivity> activity=ActivityScenario.launch(start)) {
            FutureTask<Void> task=new FutureTask<>(IrradianceTest::check,null);
            activity.onActivity(host->host.postRunnable(task));
            task.get(60,TimeUnit.SECONDS);
        }
    }
}
