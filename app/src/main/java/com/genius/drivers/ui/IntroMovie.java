package com.genius.drivers.ui;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.opengl.EGL14;
import android.opengl.EGLContext;
import android.opengl.GLES11Ext;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Silent, looping Android asset playback. Call the public methods on the libGDX render thread. */
public final class IntroMovie implements Disposable {
    private static final int EXTERNAL = GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
    private static final String VERTEX =
            "attribute vec2 a_position;\n"
            + "uniform vec4 u_rect;\n"
            + "uniform mat4 u_surface;\n"
            + "varying vec2 uv;\n"
            + "void main(){\n"
            + " vec2 p=u_rect.xy+a_position*u_rect.zw;\n"
            + " gl_Position=vec4(2.0*p.x-1.0,1.0-2.0*p.y,0.0,1.0);\n"
            + " uv=(u_surface*vec4(a_position.x,1.0-a_position.y,0.0,1.0)).xy;\n"
            + "}\n";
    private static final String FRAGMENT =
            "#extension GL_OES_EGL_image_external : require\n"
            + "precision highp float;\n"
            + "uniform samplerExternalOES u_video;\n"
            + "varying vec2 uv;\n"
            + "void main(){gl_FragColor=texture2D(u_video,uv);}\n";

    private final HandlerThread worker = new HandlerThread("IntroMovie");
    private final Handler decoder;
    private final float[] transform = new float[16];
    private volatile boolean paused;
    private boolean disposed;
    private Clip clip;
    private Output output;
    private ShaderProgram shader;
    private Mesh quad;

    public IntroMovie() {
        worker.start();
        decoder = new Handler(worker.getLooper());
    }

    /** The texture belongs to one GL context. The decoder can continue on a replacement surface. */
    private final class Output {
        final EGLContext owner = EGL14.eglGetCurrentContext();
        final AtomicBoolean pending = new AtomicBoolean();
        final int texture;
        final SurfaceTexture frames;
        final Surface surface;
        boolean latched;

        Output() {
            if (EGL14.EGL_NO_CONTEXT.equals(owner)) throw new IllegalStateException("No GL context");
            GL20 gl = Gdx.gl;
            texture = gl.glGenTexture();
            if (texture == 0) throw new IllegalStateException("External texture unavailable");
            gl.glActiveTexture(GL20.GL_TEXTURE0);
            gl.glBindTexture(EXTERNAL, texture);
            gl.glTexParameteri(EXTERNAL, GL20.GL_TEXTURE_MIN_FILTER, GL20.GL_LINEAR);
            gl.glTexParameteri(EXTERNAL, GL20.GL_TEXTURE_MAG_FILTER, GL20.GL_LINEAR);
            gl.glTexParameteri(EXTERNAL, GL20.GL_TEXTURE_WRAP_S, GL20.GL_CLAMP_TO_EDGE);
            gl.glTexParameteri(EXTERNAL, GL20.GL_TEXTURE_WRAP_T, GL20.GL_CLAMP_TO_EDGE);
            gl.glBindTexture(EXTERNAL, 0);
            SurfaceTexture stream = null;
            try {
                stream = new SurfaceTexture(texture);
                stream.setOnFrameAvailableListener(ignored -> {
                    if (pending.compareAndSet(false, true)) Gdx.graphics.requestRendering();
                }, decoder);
                surface = new Surface(stream);
                frames = stream;
            } catch (RuntimeException e) {
                if (stream != null) stream.release();
                gl.glDeleteTexture(texture);
                throw e;
            }
        }

        void release() {
            frames.setOnFrameAvailableListener(null);
            surface.release();
            frames.release();
        }
    }

    /** Only the decoder thread touches MediaPlayer, including callbacks and release. */
    private final class Clip {
        private MediaPlayer player;
        private boolean prepared, playing;
        volatile boolean closed, error;
        volatile int milliseconds;

        void prepare(AssetFileDescriptor source, Output target) {
            try (AssetFileDescriptor asset = source) {
                if (closed) return;
                player = new MediaPlayer();
                player.setOnErrorListener((mp, what, extra) -> {
                    fail(new IllegalStateException("Video playback error " + what + "/" + extra));
                    return true;
                });
                player.setOnPreparedListener(mp -> {
                    if (closed || error) return;
                    try {
                        milliseconds = Math.max(0, mp.getDuration());
                        prepared = true;
                        updatePlayback();
                    } catch (RuntimeException e) {
                        fail(e);
                    }
                });
                player.setDataSource(asset.getFileDescriptor(), asset.getStartOffset(), asset.getLength());
                player.setSurface(target.surface);
                player.setLooping(true);
                player.setVolume(0, 0);
                player.prepareAsync();
            } catch (IOException | RuntimeException e) {
                fail(e);
            }
        }

        void replace(Output previous, Output next) {
            try {
                if (!closed && !error) player.setSurface(next.surface);
            } catch (RuntimeException e) {
                fail(e);
            } finally {
                previous.release();
            }
        }

        void updatePlayback() {
            if (closed || error || !prepared) return;
            try {
                if (paused && playing) {
                    player.pause();
                    playing = false;
                } else if (!paused && !playing) {
                    player.start();
                    playing = true;
                }
            } catch (RuntimeException e) {
                fail(e);
            }
        }

        void fail(Exception cause) {
            if (closed || error) return;
            error = true;
            Gdx.app.error("IntroMovie", "Could not play the startup clip", cause);
            Gdx.graphics.requestRendering();
        }

        void release(Output target) {
            try {
                if (player != null) player.release();
            } finally {
                target.release();
            }
        }
    }

    /** Accept an uncompressed APK asset for asynchronous preparation. Never opens a URL. */
    public boolean open(String internalPath) {
        if (disposed) throw new IllegalStateException("Disposed");
        closeClip();
        if (!(Gdx.app instanceof Context) || internalPath == null || !internalPath.endsWith(".mp4")
                || internalPath.startsWith("/") || internalPath.contains("..") || internalPath.contains(":"))
            return false;
        try {
            if (shader == null) {
                shader = new ShaderProgram(VERTEX, FRAGMENT);
                if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
                quad = new Mesh(true, 4, 0,
                        new VertexAttribute(VertexAttributes.Usage.Position, 2, "a_position"));
                quad.setVertices(new float[]{0,0, 0,1, 1,0, 1,1});
            }
            if (quad == null || !shader.isCompiled()) return false;
            Output target = new Output();
            Clip opened = new Clip();
            output = target;
            clip = opened;
            Context app = (Context)Gdx.app;
            AssetFileDescriptor source = app.getAssets().openFd(internalPath);
            if (decoder.post(() -> opened.prepare(source, target))) return true;
            source.close();
        } catch (IOException | RuntimeException e) {
            Gdx.app.error("IntroMovie", "Could not open the startup clip", e);
        }
        closeClip();
        return false;
    }

    /** Draw into an already fitted rectangle in normalized top-left coordinates. */
    public void draw(float x, float y, float width, float height) {
        Clip current = clip;
        if (current == null || current.error || paused || width <= 0 || height <= 0) return;
        try {
            if (!output.owner.equals(EGL14.eglGetCurrentContext())) {
                Output old = output;
                Output next = new Output();
                output = next;
                decoder.post(() -> current.replace(old, next));
            }
            GL20 gl = Gdx.gl;
            gl.glActiveTexture(GL20.GL_TEXTURE0);
            if (output.pending.getAndSet(false)) {
                output.frames.updateTexImage();
                output.frames.getTransformMatrix(transform);
                output.latched = true;
            }
            if (!output.latched) return;
            gl.glDisable(GL20.GL_DEPTH_TEST);
            gl.glDisable(GL20.GL_CULL_FACE);
            gl.glDisable(GL20.GL_BLEND);
            gl.glBindTexture(EXTERNAL, output.texture);
            try {
                shader.bind();
                shader.setUniformi("u_video", 0);
                shader.setUniformf("u_rect", x, y, width, height);
                shader.setUniformMatrix4fv("u_surface", transform, 0, 16);
                quad.render(shader, GL20.GL_TRIANGLE_STRIP);
            } finally {
                gl.glBindTexture(EXTERNAL, 0);
            }
        } catch (RuntimeException e) {
            current.fail(e);
        }
    }

    public boolean ready() {
        return clip != null && !clip.error && (output.latched || output.pending.get());
    }

    public boolean failed() { return clip != null && clip.error; }

    /** Seconds, or zero while duration is unavailable. */
    public float duration() { return clip == null ? 0 : clip.milliseconds * .001f; }

    public void pause() {
        paused = true;
        if (clip != null) decoder.post(clip::updatePlayback);
    }

    public void resume() {
        paused = false;
        if (clip != null) decoder.post(clip::updatePlayback);
    }

    private void closeClip() {
        if (clip == null) return;
        Clip previous = clip;
        Output target = output;
        previous.closed = true;
        clip = null;
        output = null;
        decoder.post(() -> previous.release(target));
        if (target.owner.equals(EGL14.eglGetCurrentContext())) Gdx.gl.glDeleteTexture(target.texture);
    }

    @Override public void dispose() {
        if (disposed) return;
        disposed = true;
        closeClip();
        worker.quitSafely();
        if (quad != null) quad.dispose();
        if (shader != null) shader.dispose();
    }
}
