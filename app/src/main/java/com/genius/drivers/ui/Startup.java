package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.input.NativeInputConfiguration;
import com.badlogic.gdx.input.TextInputWrapper;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.Random;

/** Silent local title screen. Starting the next scene is the caller's responsibility. */
public final class Startup implements Disposable {
    private static final String ROOT = "local/intro/";
    private static final String PROFILE = "profileName";
    private final MenuCanvas ui = new MenuCanvas();
    private final Layout layout;
    private final Session session;
    private final Caption heading, title, tap;
    private final String profile;
    private final float headingTop, titleY, tapY, strip, scanlines;
    private IntroMovie movie;
    private boolean disposed;

    public Startup(Preferences save) {
        JsonValue data = new JsonReader().parse(Gdx.files.internal(ROOT+"intro.json"));
        Graphics.DisplayMode display = Gdx.graphics.getDisplayMode();
        boolean tablet = tablet(Gdx.graphics.getWidth(),Gdx.graphics.getHeight(),display.width,display.height);
        Random random = new Random();
        JsonValue clip = selectClip(data,tablet,random);
        layout = new Layout(data,tablet,clip.getFloat("width"));
        session = new Session(save,data,random);
        heading = new Caption(data,"heading");
        title = new Caption(data,"title");
        tap = new Caption(data,"tap");
        headingTop = data.getFloat("headingTop");
        titleY = data.getFloat("titleY");
        tapY = data.getFloat("tapY");
        profile = data.require("labels").getString("profile");
        strip = data.getFloat("stripHeight");
        scanlines = blackOpacity(data.getFloat("scanlineAlpha"));
        ui.face("profile",ROOT+"profile");
        ui.face("tap",ROOT+"tap");
        movie = new IntroMovie();
        if (!movie.open(clip.getString("path"))) releaseMovie();
    }

    static boolean tablet(int width,int height,int displayWidth,int displayHeight) {
        return width < 1.5f*height || displayWidth < 1.5f*displayHeight;
    }

    static JsonValue selectClip(JsonValue data,boolean tablet,Random random) {
        JsonValue choices = data.require(tablet ? "iPadVideos" : "phoneVideos");
        return data.require("clips").get(choices.getInt(random.nextInt(choices.size)));
    }

    static final class Layout {
        final float refWidth, refHeight, margin, fit;
        final float offset, bottom, fieldWidth, fieldHeight;
        float scale, width, height, fieldX, fieldY, videoHeight;

        Layout(JsonValue data,boolean tablet,float clipWidth) {
            refWidth = data.require("referenceSize").getFloat(0);
            refHeight = data.require("referenceSize").getFloat(1);
            margin = data.require("videoMargins").getFloat(tablet ? 1 : 0);
            fit = (tablet ? 960 : 1560)/clipWidth;
            offset = data.getFloat("profileCenterX");
            bottom = data.getFloat("profileBottom");
            fieldWidth = data.getFloat("profileWidth");
            fieldHeight = data.getFloat("profileHeight");
        }

        void size(float w,float h) {
            scale = (float)Math.sqrt(w/refWidth*h/refHeight);
            width = w/scale;
            height = h/scale;
            fieldX = width/2+offset-fieldWidth/2;
            fieldY = height-bottom-fieldHeight;
            // The video canvas matches width. Both render targets fit the 720p source by width.
            videoHeight = (1-2*margin*w/refWidth/h)*fit;
        }

        boolean hit(float px,float py) {
            float x = px/scale-fieldX, y = py/scale-fieldY;
            return x>=0 && x<fieldWidth && y>=0 && y<fieldHeight;
        }
    }

    static float outQuad(float t) {
        t = Math.max(0,Math.min(1,t));
        return t*(2-t);
    }

    static final class Caption {
        final String text;
        final float size, delay, duration;

        Caption(JsonValue data,String name) {
            text = data.require("labels").getString(name);
            JsonValue animation = data.require("animations").require(name);
            size = animation.getFloat("size");
            delay = animation.getFloat("delay");
            duration = animation.getFloat("duration");
        }

        String typed(float time) {
            return text.substring(0,Math.round(text.length()*outQuad((time-delay)/duration)));
        }

        float pulse(float time) {
            float phase = Math.max(0,time-delay)/duration%2;
            return outQuad(phase<=1 ? phase : 2-phase);
        }
    }

    enum Action { NONE, EDIT, CLOSE_EDITOR, START }

    /** Only an up event on the same control as the press can activate it. */
    static final class Session {
        private final Preferences save;
        private final Random random;
        private final String prefix;
        private final int digits, limit;
        private final float delay;
        private boolean pressed, onField, editing, dismissed, started;
        String name;
        float elapsed;

        Session(Preferences save,JsonValue data,Random random) {
            this.save = save;
            this.random = random;
            prefix = data.getString("profilePrefix");
            digits = data.getInt("profileDigits");
            limit = data.getInt("profileLimit");
            delay = data.getFloat("offlineDelay");
            String stored = save.getString(PROFILE,"");
            name = normalize("PLAYER1".equals(stored) ? "" : stored);
        }

        private String normalize(String value) {
            value = value.replace("\r","").replace("\n","");
            if (value.length()>limit) {
                int end = Character.isHighSurrogate(value.charAt(limit-1)) ? limit-1 : limit;
                value = value.substring(0,end);
            }
            if (!value.trim().isEmpty()) return value;
            StringBuilder generated = new StringBuilder(prefix);
            for (int i=0;i<digits;i++) generated.append(random.nextInt(10));
            return generated.toString();
        }

        private void persist() {
            if (!name.equals(save.getString(PROFILE,""))) save.putString(PROFILE,name).flush();
        }

        Action update(float dt,boolean touched,boolean held,boolean field) {
            elapsed += dt;
            if (started) return Action.NONE;
            if (dismissed) {
                // Ignore a tap delivered together with the native keyboard's close callback.
                dismissed = false;
                return Action.NONE;
            }
            if (editing) return touched ? Action.CLOSE_EDITOR : Action.NONE;
            if (touched && !pressed) {
                pressed = true;
                onField = field;
            }
            if (!pressed || held) return Action.NONE;
            pressed = false;
            if (onField!=field) return Action.NONE;
            if (field) {
                editing = true;
                return Action.EDIT;
            }
            if (elapsed<delay) return Action.NONE;
            started = true;
            persist();
            return Action.START;
        }

        void finishEdit(String result) {
            if (!editing) return;
            editing = false;
            dismissed = true;
            if (result!=null) {
                name = normalize(result);
                persist();
            }
        }
    }

    private void edit() {
        // The backend reads the initial selection on the Android UI thread and posts
        // writeResults and the close callback together to the rendering thread.
        class Editor implements TextInputWrapper {
            final String initial = session.name;
            String result;
            public String getText() { return initial; }
            public int getSelectionStart() { return 0; }
            public int getSelectionEnd() { return initial.length(); }
            public void writeResults(String text,int start,int end) { result = text; }
        }
        Editor editor = new Editor();
        Gdx.input.openTextInputField(new NativeInputConfiguration().setTextInputWrapper(editor)
                .setMaxLength(session.limit).setMultiLine(false).setPreventCorrection(true)
                .setCloseCallback(confirmed -> {
                    if (!disposed) session.finishEdit(confirmed ? editor.result : null);
                    return false;
                }));
    }

    /** Returns true once, on an accepted start tap. Codec failure leaves the UI fully usable. */
    public boolean draw(float dt) {
        layout.size(Gdx.graphics.getWidth(),Gdx.graphics.getHeight());
        Action action = session.update(dt,Gdx.input.justTouched(),Gdx.input.isTouched(0),
                layout.hit(Gdx.input.getX(),Gdx.input.getY()));
        if (action==Action.EDIT) edit();
        if (action==Action.CLOSE_EDITOR) Gdx.input.closeTextInputField(true);
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        Gdx.gl.glClearColor(0,0,0,1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        if (movie!=null) {
            movie.draw(0,(1-layout.videoHeight)/2,1,layout.videoHeight);
            if (movie.failed()) releaseMovie();
        }
        float w = layout.width, h = layout.height, t = session.elapsed;
        ui.begin(w,h);
        ui.image("scanlines",0,0,w,h,1,scanlines);
        ui.shade(0,0,w,strip,1);
        ui.shade(0,h-strip,w,strip,1);
        String top = heading.typed(t);
        caption("title",top,w/2+1,headingTop+4,heading.size,.36f,1);
        caption("title",top,w/2,headingTop+2,heading.size,.82f,1);
        caption("title",title.typed(t),w/2,h/2+titleY+2,title.size,.93f,1);
        float line = 770*outQuad(t-1.8f);
        ui.fill((w-line)/2,h/2-156,line,4,.93f,.93f,.93f,1);
        caption("tap",tap.text,w/2,h/2+tapY+2,tap.size,.93f,tap.pulse(t));
        drawProfile();
        ui.end();
        return action==Action.START;
    }

    private void caption(String face,String text,float x,float y,float size,float tint,float alpha) {
        if (!text.isEmpty() && alpha>0) ui.text(face,text,x,y,size,true,alpha,tint,tint,tint,1,size*.05f);
    }

    // Convert the black overlay from linear-space blending to the menu's sRGB backbuffer.
    private static float blackOpacity(float alpha) {
        return 1-(float)Math.pow(1-alpha,1/2.2);
    }

    private void drawProfile() {
        float x = layout.fieldX, y = layout.fieldY, w = layout.fieldWidth, h = layout.fieldHeight;
        ui.shade(x-192,y,192,h,1);
        ui.shade(x,y,w,h,blackOpacity(192/255f));
        ui.text("profile",profile,x-96,y+h/2,32,true,1,.92f,.92f,.92f);
        float size = 32*Math.min(1,(w-20)/ui.width("profile",session.name,32));
        ui.text("profile",session.name,x+w/2,y+h/2,size,true,1,.92f,.92f,.92f);
    }

    public void pause() {
        session.pressed = false;
        if (session.editing) Gdx.input.closeTextInputField(false);
        if (movie!=null) movie.pause();
    }

    public void resume() {
        if (movie!=null) movie.resume();
    }

    private void releaseMovie() {
        movie.dispose();
        movie = null;
    }

    @Override public void dispose() {
        if (disposed) return;
        disposed = true;
        if (session.editing) Gdx.input.closeTextInputField(false);
        if (movie!=null) releaseMovie();
        ui.dispose();
    }
}
