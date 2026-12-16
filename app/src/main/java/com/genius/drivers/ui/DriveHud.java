package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import java.util.HashMap;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.progression.PlayerProgress;
import com.genius.drivers.simulation.SuperDriftController;
import com.genius.drivers.world.DriveView;
import com.genius.drivers.world.SpeedCameras;
import com.genius.drivers.world.DriveView.Canvas;
import com.genius.drivers.world.DriveView.Control;

/** Driving overlay. Input and rendering share the same normalized touch rectangles. */
public final class DriveHud implements Disposable {
    private final HashMap<String,Texture> pages = new HashMap<>();
    private final HashMap<String,TextureRegion> icons = new HashMap<>();
    public boolean metric, cockpit;
    public SpeedCameras.Camera reading;
    private static final Color WHITE = Color.valueOf("f7fbff");
    private static final Color SILVER = Color.valueOf("c6d0da");
    private static final Color GEAR = Color.valueOf("ffe360");
    private static final Color RED = Color.valueOf("ff3631");
    private static final Color CYAN = Color.valueOf("55dbff");
    private static final Color PANEL = Color.valueOf("091522a0");
    private static final Color PINK = Color.valueOf("ef498cdd");
    private static final Color GOLD = Color.valueOf("ffc54e");
    private static final Color INK = Color.valueOf("5a320a");
    private static final float REFUEL_WIDTH = 720, REFUEL_HEIGHT = 205, REFUEL_OFFSET = 25;
    private static final String[] MARKS = {"0","1","2","3","4","5","6","7","8","9","10"};
    private final Matrix4 projection = new Matrix4();
    private final ShapeRenderer shapes = new ShapeRenderer(4096);
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final StringBuilder speed = new StringBuilder(4);
    private final StringBuilder label = new StringBuilder(40);
    private PlayerProgress progress;
    private float width, height;

    public DriveHud() {
        String root="local/instruments/";
        for (JsonValue icon:new JsonReader().parse(Gdx.files.internal(root+"controls.json"))) {
            Texture t=pages.computeIfAbsent(icon.getString("texture"),key->{
                Texture image=new Texture(Gdx.files.internal(root+key),true);
                image.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
                return image;
            });
            int[] r=icon.require("rect").asIntArray();
            icons.put(icon.name,new TextureRegion(t,r[0],r[1],r[2],r[3]));
        }
        font.setUseIntegerPositions(false);
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
    }

    public void setProgress(PlayerProgress progress) {
        this.progress = progress;
    }

    public boolean tapRefuel(int x, int y) {
        return progress != null && progress.lowFuel()
                && insideRefuel(x, y, Gdx.graphics.getWidth(), Gdx.graphics.getHeight())
                && progress.refuelWithCredits();
    }

    static boolean insideRefuel(float x, float y, float w, float h) {
        float scale = Canvas.INSTRUMENTS.scale(w, h);
        return Math.abs(x - w/2) < REFUEL_WIDTH * scale/2
                && Math.abs(y - h/2 + REFUEL_OFFSET * scale) < REFUEL_HEIGHT * scale/2;
    }

    public void draw(DriveView view, SuperDriftController driver,boolean raceScreen) {
        draw(view,driver,raceScreen,true);
    }

    public void draw(DriveView view, SuperDriftController driver,boolean raceScreen,boolean pedals) {
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        beginCanvas(Canvas.TOOLBAR);
        strip(0,52,291,60,PANEL);
        shapes.end();
        batch.setProjectionMatrix(projection);
        batch.begin();
        icon(Control.PAUSE,"pause",false);
        icon(Control.HOME,"home",false);
        icon(Control.RESET,"reset",false);
        icon(Control.SETTINGS,"settings",false);
        batch.end();
        if (pedals) drawPedals(view);
        drawInstruments(driver,raceScreen);
    }

    private void drawPedals(DriveView view) {
        canvas(Canvas.PEDALS);
        batch.setProjectionMatrix(projection);
        batch.begin();
        if (!view.tilt) {
            icon(Control.LEFT,"turn",view.steer<0);
            icon(Control.RIGHT,"turn",view.steer>0);
        }
        icon(Control.THROTTLE,"gas",view.throttle>0);
        icon(Control.BRAKE,"brake",view.brake>0);
        icon(Control.HANDBRAKE,"hand",view.handbrake>0);
        batch.setColor(Color.WHITE);
        batch.end();
    }

    private void drawInstruments(SuperDriftController driver,boolean raceScreen) {
        Gdx.gl.glEnable(GL20.GL_BLEND);
        beginCanvas(Canvas.INSTRUMENTS);
        float dialX = width - 72, dialY = Math.max(65, height/2 - 252);
        shapes.setColor(.02f,.04f,.06f,.34f);
        if (!cockpit) shapes.circle(dialX,dialY,64,64);
        if (progress != null) drawProgressPanels(raceScreen);
        shapes.end();
        batch.setProjectionMatrix(projection);
        batch.begin();
        if (!cockpit) readout(dialX, dialY, driver);
        if (progress != null) drawProgressText(driver,raceScreen);
        batch.end();
    }

    private void strip(float top, float size, float solid, float fade, Color color) {
        shapes.setColor(color);
        shapes.rect(0, height-top-size, solid, size);
        shapes.rect(solid, height-top-size, fade, size, color, Color.CLEAR, Color.CLEAR, color);
    }

    private void drawProgressPanels(boolean raceScreen) {
        float scale = height / Canvas.HEIGHT;
        strip(71 * scale, 28 * scale, 254 * scale, 85 * scale, PANEL);
        strip(99 * scale, 14 * scale, 238 * scale, 80 * scale, PANEL);
        shapes.setColor(CYAN);
        shapes.rect(0, height - 113*scale, 238*scale*progress.levelProgress(), 14*scale);
        if (raceScreen) return;
        strip(123, 26, 126, 42, PINK);
        strip(153, 26, 81, 72, PANEL);
        strip(180, 26, 81, 72, PANEL);
        shapes.setColor(GOLD);
        shapes.rect(13, height-173, 30, 5);
        shapes.triangle(13, height-168, 19, height-158, 43, height-168);
        shapes.triangle(19, height-158, 37, height-158, 43, height-168);
        shapes.rect(4, height-204, 47, 21);
        shapes.setColor(GEAR);
        shapes.rect(9, height-202, 37, 17);
        shapes.rect(19, height-162, 18, 3);
        if (!progress.lowFuel()) return;
        shapes.setColor(.03f, .045f, .065f, .66f);
        shapes.rect(width/2 - 468, height/2 - 165, 936, 432);
        shapes.setColor(0, 0, 0, .48f);
        shapes.rect(width/2 - 468, height/2 + 187, 936, 80);
        shapes.rect((width-REFUEL_WIDTH)/2, (height-REFUEL_HEIGHT)/2 + REFUEL_OFFSET,
                REFUEL_WIDTH, REFUEL_HEIGHT);
    }

    private StringBuilder label(String prefix) {
        label.setLength(0);
        return label.append(prefix);
    }

    private void drawProgressText(SuperDriftController driver,boolean raceScreen) {
        float scale = height / Canvas.HEIGHT;
        text(label("LV: ").append(progress.level()).append(" XP: ").append(progress.xp()),
                2, height - 85*scale, 21*scale, WHITE, Align.left);
        text(label("").append(progress.xp()).append(" / ").append(progress.nextLevelXp()),
                2, height - 106*scale, 11*scale, WHITE, Align.left);
        if (raceScreen) return;
        text(label("CR ").append(progress.credits()), 4, height - 136, 20, WHITE, Align.left);
        text(label("").append(progress.gold()), 70, height - 166, 19, WHITE, Align.left);
        text("ONE", 27, height - 194, 9, INK);
        text(label("").append(progress.tickets()), 70, height - 193, 19, WHITE, Align.left);
        if (progress.lowFuel()) {
            text("OUT OF GAS!", width/2, height/2 + 244, 27, CYAN);
            text("PLEASE REFUEL", width/2, height/2 + 210, 27, WHITE);
            if (progress.credits() >= progress.refuelCost()) {
                text(label("REFUEL WITH ").append(progress.refuelCost()).append(" CREDITS!"),
                        width/2, height/2 + 55, 32, CYAN);
            } else {
                text("NOT ENOUGH CREDITS", width/2, height/2 + 55, 30, WHITE);
            }
            text(label("CR ").append(progress.credits()), width/2, height/2 - 17, 23, WHITE);
        } else if (reading!=null) {
            text(reading.name,width/2,height-165*scale,17,WHITE);
            text(label(reading.newRecord()?"NEW RECORD! : ":"SCORE : ").append(reading.mph()).append(" MPH"),
                    width/2,height-196*scale,22,reading.newRecord()?GEAR:WHITE);
        } else if (progress.notification() != null) {
            // Long messages also clear the right-hand event panel below the MAP button.
            text(progress.notification(), width/2, height - 196*scale, 22, WHITE);
        } else if (driver.driftScore() >= 100) {
            text(label("DRIFT ").append((int) driver.driftScore()), width/2, height - 140*scale, 25, GEAR);
        }
    }

    private void canvas(Canvas canvas) {
        float w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        float scale = canvas.scale(w, h);
        width = w / scale;
        height = h / scale;
        projection.setToOrtho2D(0, 0, width, height);
    }

    private void beginCanvas(Canvas layer) {
        canvas(layer);
        shapes.setProjectionMatrix(projection);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
    }

    private void icon(Control c,String name,boolean down) {
        float x=c.centerX(width),y=height-c.centerY(height);
        float w=Canvas.WIDTH*c.width,h=Canvas.HEIGHT*c.height;
        if (c==Control.RIGHT) w=-w;
        if (c.canvas()==Canvas.TOOLBAR) batch.setColor(1,1,1,.88f);
        else if (!down) batch.setColor(1,1,1,.48f);
        else if (c==Control.THROTTLE) batch.setColor(.37f,1,.46f,.98f);
        else batch.setColor(c==Control.LEFT || c==Control.RIGHT ? CYAN : RED);
        batch.draw(icons.get(name),x-w/2,y-h/2,w,h);
    }

    private void readout(float x,float y,SuperDriftController driver) {
        batch.setColor(1,1,1,.88f);
        batch.draw(icons.get("dial"),x-64,y-64,128,128);
        batch.setColor(Color.WHITE);
        batch.draw(icons.get("needle"),x-6,y-6.5f,6,6.5f,66,13,1,1,needleAngle(driver.rpm()));
        text("AT", x - 30, y + 16, 12, WHITE);
        text(gearLabel(driver.gear(), driver.shifting()), x, y + 27, 18, GEAR);
        speed.setLength(0);
        text(speed.append((int)(driver.mph()*(metric?1.609344f:1f))),x,y-26,18,WHITE);
        text(metric?"KM/H":"MPH",x,y-43,9,WHITE);
    }

    // Needle travel differs from the printed scale. Keep both independently calibrated.
    static float needleAngle(float rpm) {
        return MathUtils.lerp(574, 330, MathUtils.clamp(rpm / 10000f, 0, 1)) - 360;
    }

    static String gearLabel(int gear, boolean shifting) {
        if (shifting) return "-";
        if (gear == -1) return "R";
        if (gear < 1) return "N";
        return gear < MARKS.length ? MARKS[gear] : Integer.toString(gear);
    }

    private void text(CharSequence value, float x, float y, float height, Color color) {
        text(value, x, y, height, color, Align.center);
    }

    private void text(CharSequence value, float x, float y, float height, Color color, int align) {
        font.getData().setScale(height * font.getData().scaleY / font.getCapHeight());
        font.setColor(0, 0, 0, .79f);
        font.draw(batch, value, x + 1, y + height / 2 - 1, 0, align, false);
        font.setColor(color);
        font.draw(batch, value, x, y + height / 2, 0, align, false);
    }

    @Override public void dispose() {
        for (Texture page:pages.values()) page.dispose();
        font.dispose();
        batch.dispose();
        shapes.dispose();
    }
}
