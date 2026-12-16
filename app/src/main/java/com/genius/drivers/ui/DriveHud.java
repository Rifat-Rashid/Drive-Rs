package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.progression.PlayerProgress;
import com.genius.drivers.simulation.SuperDriftController;
import com.genius.drivers.world.DriveView;
import com.genius.drivers.world.DriveView.Canvas;
import com.genius.drivers.world.DriveView.Control;

/** Driving overlay. Input and rendering share the same normalized touch rectangles. */
public final class DriveHud implements Disposable {
    private static final float SQRT2 = (float) Math.sqrt(2);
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

    public void draw(DriveView view, SuperDriftController driver, boolean paused) {
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        if (!paused) {
            beginCanvas(Canvas.TOOLBAR);
            toolbar();
            shapes.end();
            beginCanvas(Canvas.PEDALS);
            pedal(Control.LEFT, view.steer < 0);
            pedal(Control.RIGHT, view.steer > 0);
            pedal(Control.THROTTLE, view.throttle > 0);
            pedal(Control.BRAKE, view.brake > 0);
            handbrake(view.handbrake > 0);
            shapes.end();
        }
        beginCanvas(Canvas.INSTRUMENTS);
        float dialX = width - 72, dialY = Math.max(65, height/2 - 252);
        if (paused) {
            shapes.setColor(.02f, .035f, .05f, .65f);
            shapes.rect(0, 0, width, height);
        } else {
            dial(dialX, dialY, driver);
            if (progress != null) drawProgressPanels();
        }
        shapes.end();
        batch.setProjectionMatrix(projection);
        batch.begin();
        if (paused) {
            text("PAUSED", width / 2, height / 2 + 19, 33, WHITE);
            text("Tap to resume", width / 2, height / 2 - 25, 17, CYAN);
        } else {
            readout(dialX, dialY, driver);
            if (progress != null) drawProgressText(driver);
        }
        batch.end();
    }

    private void strip(float top, float size, float solid, float fade, Color color) {
        shapes.setColor(color);
        shapes.rect(0, height-top-size, solid, size);
        shapes.rect(solid, height-top-size, fade, size, color, Color.CLEAR, Color.CLEAR, color);
    }

    private void drawProgressPanels() {
        float scale = height / Canvas.HEIGHT;
        strip(71 * scale, 28 * scale, 254 * scale, 85 * scale, PANEL);
        strip(99 * scale, 14 * scale, 238 * scale, 80 * scale, PANEL);
        shapes.setColor(CYAN);
        shapes.rect(0, height - 113*scale, 238*scale*progress.levelProgress(), 14*scale);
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

    private void drawProgressText(SuperDriftController driver) {
        float scale = height / Canvas.HEIGHT;
        text(label("LV: ").append(progress.level()).append(" XP: ").append(progress.xp()),
                2, height - 85*scale, 21*scale, WHITE, Align.left);
        text(label("").append(progress.xp()).append(" / ").append(progress.nextLevelXp()),
                2, height - 106*scale, 11*scale, WHITE, Align.left);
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
        } else if (progress.notification() != null) {
            text(progress.notification(), width/2, height - 120, 22, WHITE);
        } else if (driver.driftScore() >= 100) {
            text(label("DRIFT ").append((int) driver.driftScore()), width/2, height - 120, 25, GEAR);
        }
    }

    private void beginCanvas(Canvas canvas) {
        float w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        float scale = canvas.scale(w, h);
        width = w / scale;
        height = h / scale;
        projection.setToOrtho2D(0, 0, width, height);
        shapes.setProjectionMatrix(projection);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
    }

    private float x(Control c) { return c.centerX(width); }
    private float y(Control c) { return height - c.centerY(height); }

    private void toolbar() {
        float px = x(Control.PAUSE), py = y(Control.PAUSE);
        float rx = x(Control.RESET), ry = y(Control.RESET);
        shapes.setColor(.04f, .08f, .12f, .32f);
        shapes.rect(0, height - 52, rx, 52);
        shapes.rect(rx, height - 52, 68, 52, shapes.getColor(), Color.CLEAR, Color.CLEAR, shapes.getColor());
        shapes.setColor(1, 1, 1, .79f);
        shapes.rect(px - 12, py - 17, 6, 34);
        shapes.rect(px + 6, py - 17, 6, 34);
        shapes.triangle(157,py+1,176,py+19,195,py+1);
        shapes.rect(163,py-16,26,18);
        shapes.setColor(.04f,.08f,.12f,.85f);
        shapes.rect(172,py-16,8,12);
        shapes.setColor(1,1,1,.79f);
        arc(rx, ry, 15.5f, 135, 444, 3.5f);
        shapes.triangle(rx - 17, ry + 16, rx - 5, ry + 17, rx - 6, ry + 5);
    }

    private void pedal(Control c, boolean down) {
        float x = x(c), y = y(c), w = Canvas.WIDTH * c.width - 2, h = Canvas.HEIGHT * c.height - 2;
        boolean steer = c == Control.LEFT || c == Control.RIGHT;
        float r = steer ? 11 : 8;
        if (down) shapes.setColor(.15f, .72f, .94f, .27f);
        else shapes.setColor(.02f, .04f, .06f, .095f);
        shapes.rect(x - w / 2 + r, y - h / 2, w - 2*r, h);
        shapes.rect(x - w / 2, y - h / 2 + r, r, h - 2*r);
        shapes.rect(x + w / 2 - r, y - h / 2 + r, r, h - 2*r);
        shapes.arc(x + w/2 - r, y + h/2 - r, r, 0, 90, 6);
        shapes.arc(x - w/2 + r, y + h/2 - r, r, 90, 90, 6);
        shapes.arc(x - w/2 + r, y - h/2 + r, r, 180, 90, 6);
        shapes.arc(x + w/2 - r, y - h/2 + r, r, 270, 90, 6);
        shapes.setColor(1, 1, 1, down ? .95f : .42f);
        outline(x, y, w, h, r, steer ? 4 : 3);
        if (steer) {
            chevron(x, y, c == Control.LEFT ? 180 : 0, 29, 7, 4);
        } else if (c == Control.BRAKE) {
            outline(x, y + h / 2 - 20, w * .5f, 9, 3, 2.5f);
            outline(x, y + h / 2 - 38, w * .5f, 9, 3, 2.5f);
        } else {
            chevron(x, y + h/2 - 21, 90, 14, 3.3f, 2);
            chevron(x, y + h/2 - 36, 90, 10, 2.5f, 1.8f);
        }
    }

    /** A hollow arrow with round caps. The tip points in the specified direction. */
    private void chevron(float x, float y, float direction, float span, float radius, float stroke) {
        float dx = MathUtils.cosDeg(direction), dy = MathUtils.sinDeg(direction);
        float tx = x + span/2 * dx, ty = y + span/2 * dy;
        float ix = tx - radius * SQRT2 * dx, iy = ty - radius * SQRT2 * dy;
        arc(tx, ty, radius, direction - 45, direction + 45, stroke);
        for (int side = -1; side <= 1; side += 2) {
            float arm = direction + 135 * side;
            float ex = tx + span * SQRT2 * MathUtils.cosDeg(arm);
            float ey = ty + span * SQRT2 * MathUtils.sinDeg(arm);
            float nx = radius * MathUtils.cosDeg(direction + 45 * side);
            float ny = radius * MathUtils.sinDeg(direction + 45 * side);
            shapes.rectLine(tx + nx, ty + ny, ex + nx, ey + ny, stroke);
            shapes.rectLine(ix, iy, ex - nx, ey - ny, stroke);
            arc(ex, ey, radius, arm - 90, arm + 90, stroke);
        }
    }

    private void handbrake(boolean down) {
        float x = x(Control.HANDBRAKE), y = y(Control.HANDBRAKE);
        if (down) shapes.setColor(RED);
        else shapes.setColor(1, 1, 1, .53f);
        arc(x, y, 28, 0, 360, 5);
        arc(x, y, 40, 135, 225, 5);
        arc(x, y, 40, -45, 45, 5);
        shapes.rect(x - 3.5f, y - 4, 7, 22);
        shapes.circle(x, y - 13, 3.8f, 12);
    }

    private void dial(float x, float y, SuperDriftController driver) {
        shapes.setColor(.02f, .04f, .06f, .34f);
        shapes.circle(x, y, 64, 64);
        float redline = markAngle(driver.maxRpm());
        shapes.setColor(.9f, .94f, 1, .72f);
        arc(x, y, 64, redline, markAngle(0), 1.6f);
        shapes.setColor(RED);
        arc(x, y, 64, 0, redline, 2.5f);
        for (int i = 0; i <= 20; ++i) {
            float a = markAngle(i * 500), dx = MathUtils.cosDeg(a), dy = MathUtils.sinDeg(a);
            shapes.setColor(a < redline ? RED : SILVER);
            float r = i % 2 == 0 ? 58 : 61;
            shapes.rectLine(x + r*dx, y + r*dy, x + 64*dx, y + 64*dy, 1.5f);
        }
        shapes.setColor(CYAN);
        arc(x, y, 11, 0, 360, 1.5f);
        float a = needleAngle(driver.rpm()), dx = MathUtils.cosDeg(a), dy = MathUtils.sinDeg(a);
        shapes.setColor(RED);
        shapes.triangle(x - 2*dy, y + 2*dx, x + 2*dy, y - 2*dx, x + 58*dx, y + 58*dy);
        shapes.setColor(WHITE);
        shapes.circle(x, y, 4.5f, 12);
    }

    private void readout(float x, float y, SuperDriftController driver) {
        for (int i = 0; i < MARKS.length; ++i) {
            float a = markAngle(i * 1000);
            text(MARKS[i], x + 52 * MathUtils.cosDeg(a), y + 52 * MathUtils.sinDeg(a), 8, SILVER);
        }
        text("AT", x - 30, y + 16, 12, WHITE);
        text(gearLabel(driver.gear(), driver.shifting()), x, y + 27, 18, GEAR);
        speed.setLength(0);
        text(speed.append((int) driver.mph()), x, y - 26, 18, WHITE);
        text("MPH", x + 44, y - 26, 11, WHITE);
    }

    private static float markAngle(float rpm) {
        return 259f * (1 - MathUtils.clamp(rpm / 10000f, 0, 1));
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

    private void outline(float x, float y, float w, float h, float r, float stroke) {
        float left = x - w/2 + r, right = x + w/2 - r, top = y + h/2 - r, bottom = y - h/2 + r;
        shapes.rectLine(left, top+r, right, top+r, stroke);
        shapes.rectLine(left, bottom-r, right, bottom-r, stroke);
        shapes.rectLine(left-r, top, left-r, bottom, stroke);
        shapes.rectLine(right+r, top, right+r, bottom, stroke);
        arc(right, top, r, 0, 90, stroke);
        arc(left, top, r, 90, 180, stroke);
        arc(left, bottom, r, 180, 270, stroke);
        arc(right, bottom, r, 270, 360, stroke);
    }

    private void arc(float x, float y, float radius, float start, float end, float stroke) {
        int segments = Math.max(6, (int) Math.ceil((end - start) * radius / 240f));
        float inner = radius - stroke/2, outer = radius + stroke/2;
        float dx = MathUtils.cosDeg(start), dy = MathUtils.sinDeg(start);
        for (int i = 1; i <= segments; i++) {
            float a = start + (end - start) * i / segments;
            float nx = MathUtils.cosDeg(a), ny = MathUtils.sinDeg(a);
            shapes.triangle(x + inner*dx, y + inner*dy, x + outer*dx, y + outer*dy,
                    x + inner*nx, y + inner*ny);
            shapes.triangle(x + outer*dx, y + outer*dy, x + outer*nx, y + outer*ny,
                    x + inner*nx, y + inner*ny);
            dx = nx;
            dy = ny;
        }
    }

    @Override public void dispose() {
        font.dispose();
        batch.dispose();
        shapes.dispose();
    }
}
