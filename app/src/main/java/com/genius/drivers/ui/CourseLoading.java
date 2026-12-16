package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.Random;

/** Shared scene photograph, tips and measured loading progress. */
public final class CourseLoading implements Disposable {
    private static final String ROOT = "local/circuits/loader/";
    private static final String VERTEX =
            "attribute vec4 a_position;\nattribute vec4 a_color;\nattribute vec2 a_texCoord0;\n"
            + "uniform mat4 u_projTrans;\nvarying vec4 tint;\nvarying vec2 uv;\n"
            + "void main(){ tint=a_color; tint.a*=255.0/254.0; uv=a_texCoord0;"
            + " gl_Position=u_projTrans*a_position; }\n";
    // The original UI blends in linear space. Account for dark overlays on an sRGB backbuffer.
    private static final String FRAGMENT =
            "#ifdef GL_ES\nprecision highp float;\n#endif\n"
            + "varying vec4 tint;\nvarying vec2 uv;\nuniform sampler2D u_texture;\n"
            + "uniform float u_arc;\n"
            + "void main(){ vec4 p=texture2D(u_texture,uv)*tint;"
            + " if(u_arc>0.0){ vec2 q=uv-vec2(0.5);"
            + " if(mod(atan(-q.x,q.y)+6.2831853,6.2831853)>u_arc) discard; }"
            + " if(tint.r==0.0) p.a=1.0-pow(max(0.0,1.0-p.a),1.0/2.2);"
            + " else if(p.a<1.0) p.a=pow(p.a,1.0/2.2);"
            + " gl_FragColor=p; }\n";

    private static final class Font {
        final Texture image;
        final float size, ascent, lineHeight;
        final int[][] glyph = new int[128][];

        Font(String name, JsonValue metrics) {
            image = texture(name, false);
            size = metrics.getFloat("size");
            ascent = metrics.getFloat("ascent");
            lineHeight = metrics.getFloat("lineHeight");
            for (JsonValue row : metrics.require("glyphs")) glyph[row.getInt(0)] = row.asIntArray();
        }

        float width(String text, float points) {
            int units = 0;
            for (int i = 0; i < text.length(); i++) units += glyph[text.charAt(i)][6];
            return units * points / size;
        }

        void draw(SpriteBatch batch, String text, float x, float middle, float points) {
            float scale = points / size;
            float baseline = middle - (ascent - .5f * lineHeight) * scale;
            for (int i = 0; i < text.length(); i++) {
                int[] g = glyph[text.charAt(i)];
                if (g[2] > 0) {
                    batch.draw(image, x + g[4]*scale, baseline + (g[5]-g[3])*scale,
                            g[2]*scale, g[3]*scale, g[1], 1, g[2], g[3], false, false);
                }
                x += g[6]*scale;
            }
        }
    }

    private final JsonValue catalog = new JsonReader().parse(Gdx.files.internal(ROOT + "catalog.json"));
    private final String[] tips = catalog.require("tips").asStringArray();
    private final Font bold = new Font("bold", catalog.require("bold"));
    private final Font book = new Font("book", catalog.require("book"));
    private final float titleSize = catalog.getFloat("titleSize"), tipSize = catalog.getFloat("tipSize");
    private final float percentSize = catalog.getFloat("percentSize"), match = catalog.getFloat("match");
    private final float rotation = catalog.getFloat("LoadingCircleSpeed");
    private final float smoothing = catalog.getFloat("SceneSmoothLoad");
    private final float tipSeconds = catalog.getFloat("TimePerTip");
    private final float fadeSeconds = 1f / catalog.getFloat("FadeTipsSpeed");
    private final float arc = (float)(2 * Math.PI * catalog.getFloat("ringFraction"));
    private final float repeats = catalog.getFloat("repeats");
    private final Texture vignette = texture("vignette", false);
    private final Texture corner = texture("corner", false);
    private final Texture ring = texture("ring", false);
    private final Texture stripes = texture("stripes", true);
    private final ShaderProgram shader = new ShaderProgram(VERTEX, FRAGMENT);
    private final Matrix4 projection = new Matrix4();
    private final SpriteBatch batch;
    private final Random random = new Random();
    private Texture photo;
    private int tip, percent = -1;
    private String label, scene;
    private float turn, tipTime, smoothed, lastProgress;

    public CourseLoading() {
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        batch = new SpriteBatch(128, shader);
        stripes.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
    }

    private static Texture texture(String name, boolean mipmap) {
        Texture image = new Texture(Gdx.files.internal(ROOT + name + ".png"), mipmap);
        image.setFilter(mipmap ? Texture.TextureFilter.MipMapLinearLinear : Texture.TextureFilter.Linear,
                Texture.TextureFilter.Linear);
        return image;
    }

    private void start(String nextScene) {
        if (photo != null) photo.dispose();
        scene = nextScene;
        photo = texture("photo" + random.nextInt(catalog.getInt("photos")), true);
        tip = random.nextInt(tips.length);
        smoothed = turn = tipTime = 0;
    }

    /** Supply actual progress in the range 0..1. The loading owner controls when to leave. */
    public void draw(String courseType, float progress) {
        draw(courseType, progress, "SilverstoneRelease");
    }

    public void draw(String courseType, float progress, String sceneName) {
        if (!"city".equals(courseType) && !"track".equals(courseType))
            throw new IllegalArgumentException("Unknown course type");
        drawScene("city".equals(courseType) ? "CityEvents01" : sceneName,progress);
    }

    public void drawScene(String key, float progress) {
        String title = catalog.require("names").getString(key);
        float value = Math.max(0, Math.min(progress, 1));
        if (!key.equals(scene) || (value == 0 && lastProgress > 0)) start(key);
        lastProgress = value;
        float dt = Gdx.graphics.getDeltaTime();
        smoothed += (value - smoothed) * Math.min(1, dt * smoothing);
        int rounded = Math.round(smoothed*100);
        if (percent != rounded) {
            percent = rounded;
            label = rounded + "%";
        }
        turn = (turn + dt * rotation) % 360;
        tipTime += dt;
        if (tipTime >= tipSeconds + fadeSeconds) {
            tip = (tip + 1 + random.nextInt(tips.length-1)) % tips.length;
            tipTime = -.75f - fadeSeconds;
        }
        float alpha = tipTime < 0 ? Math.max(0, 1 + tipTime / fadeSeconds)
                : Math.min(1, 1 + (tipSeconds - tipTime) / fadeSeconds);
        float screenW = Gdx.graphics.getWidth(), screenH = Gdx.graphics.getHeight();
        float scale = (float)(Math.pow(screenW / 1600, 1-match) * Math.pow(screenH / 900, match));
        float w = screenW / scale, h = screenH / scale;
        float fit = Math.min(w / photo.getWidth(), (h+180) / photo.getHeight());
        float pw = photo.getWidth() * fit, ph = photo.getHeight() * fit;
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        batch.setProjectionMatrix(projection.setToOrtho2D(0, 0, w, h));
        batch.begin();
        shader.setUniformf("u_arc", 0);
        batch.setColor(0, 0, 0, 1);
        batch.draw(corner, 0, 0, w, h, 0, 0, 1, 1, false, false);
        batch.setColor(1, 1, 1, 1);
        batch.draw(photo, (w-pw)*.5f, (h-ph)*.5f, pw, ph);
        batch.setColor(0, 0, 0, 1);
        batch.draw(corner, 0, h-287, 546, 287, 0, 1, 194.98709f / 200, 0);
        batch.setColor(0, 0, 0, .50980395f);
        batch.draw(corner, 20, h-92, bold.width(title, titleSize)+10, 56, 0, 0, 1, 1, false, false);
        batch.setColor(.9632353f, .9632353f, .9632353f, 1);
        bold.draw(batch, title, 25, h-66.5f, titleSize);
        drawIndicator(w);
        batch.setColor(.83823526f, .83823526f, .83823526f, alpha);
        book.draw(batch, tips[tip], w-26.5f-book.width(tips[tip], tipSize), 139.5f, tipSize);
        batch.setColor(0, 0, 0, 1);
        batch.draw(vignette, 0, 0, w, h);
        batch.draw(vignette, 0, 0, w, h);
        batch.end();
    }

    private void drawIndicator(float width) {
        float span = width - 256;
        batch.setColor(1, 1, 1, .1764706f);
        batch.draw(stripes, 128, 52.2f, span, 32, 0, 1, repeats, 0);
        if (smoothed > 0) {
            batch.setColor(.58431375f, .58431375f, .58431375f, 1);
            batch.draw(stripes, 128, 52.2f, span * smoothed, 32, 0, 1, repeats, 0);
        }
        float x = width - 121;
        batch.setColor(1, 1, 1, .39215687f * .93f);
        batch.draw(ring, x, 17.5f, 100, 100);
        batch.flush();
        shader.setUniformf("u_arc", arc);
        batch.setColor(1, .39215687f, 0, .93f);
        batch.draw(ring, x, 17.5f, 50, 50, 100, 100, 1, 1, -turn,
                0, 0, ring.getWidth(), ring.getHeight(), false, false);
        batch.flush();
        shader.setUniformf("u_arc", 0);
        batch.setColor(1, 1, 1, .93f);
        bold.draw(batch, label, x+48.1f-bold.width(label, percentSize)*.5f, 66.1f, percentSize);
    }

    @Override public void dispose() {
        if (photo != null) photo.dispose();
        vignette.dispose();
        corner.dispose();
        ring.dispose();
        stripes.dispose();
        bold.image.dispose();
        book.image.dispose();
        batch.dispose();
        shader.dispose();
    }
}
