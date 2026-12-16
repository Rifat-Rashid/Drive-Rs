package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.util.Random;

/** One tip per garage scene. The enclosing MenuCanvas owns the font textures. */
final class GarageTip {
    private static final String ASSETS = "local/intro/";
    private static final float HIDDEN = -1400, SHOWN = -894;
    private static final float SLIDE = .5f, HOLD = 6;
    private static final float WIDTH = 2340;
    // The source blends in linear space, while the menu draws into an sRGB backbuffer.
    private static final float SHADE = 1 - (float) Math.pow(1 - 192 / 255f, 1 / 2.2);
    private static final float SUBTITLE = (float) Math.pow(96 / 255f, 1 / 2.2);

    private final Random random;
    private final String[] heading, titles;
    private final String[][] lines;
    private final float[] centers;
    private final float lineHeight;
    private final int[] choices;
    private int selected = -1;
    private float time;

    GarageTip() {
        this(new JsonReader().parse(Gdx.files.internal(ASSETS + "garage-tips.json")), new Random());
    }

    GarageTip(JsonValue data, Random random) {
        this.random = random;
        String label = data.getString("heading");
        heading = new String[label.length()];
        for (int i = 0; i < label.length(); i++) heading[i] = String.valueOf(label.charAt(i));
        centers = data.require("centers").asFloatArray();
        lineHeight = data.getFloat("lineHeight");
        choices = data.require("choices").asIntArray();
        JsonValue tips = data.require("tips");
        if (centers.length != heading.length || choices.length == 0 || !(lineHeight > 0))
            throw new IllegalArgumentException("Invalid garage tip layout");
        titles = new String[tips.size];
        lines = new String[tips.size][];
        for (int i = 0; i < tips.size; i++) {
            JsonValue item = tips.get(i);
            titles[i] = item.getString("title");
            lines[i] = item.require("lines").asStringArray();
        }
        for (int id : choices) {
            if (id < 0 || id >= tips.size)
                throw new IllegalArgumentException("Missing garage tip " + id);
        }
    }

    /** Snapshot the starter flag once on entry. Changing vehicles does not restart the tip. */
    void reset(boolean starterCashAwarded) {
        time = starterCashAwarded ? -2 : -15;
        // Keep repeated scene entries. Picking uniformly among distinct texts changes the odds.
        selected = choices[random.nextInt(choices.length)];
    }

    int selected() {
        return selected;
    }

    void advance(float dt) {
        if (selected >= 0 && dt > 0) time = Math.min(time + dt, 2 * SLIDE + HOLD);
    }

    /** The two local X tweens ease out on entry and ease in on exit. */
    float offset() {
        if (selected < 0 || time <= 0 || time >= 2 * SLIDE + HOLD) return HIDDEN;
        float t = time < SLIDE ? (SLIDE - time) / SLIDE :
                Math.max(0, (time - SLIDE - HOLD) / SLIDE);
        return SHOWN + (HIDDEN - SHOWN) * t * t;
    }

    /** Draw inside a 1080-high menu batch, preserving the source canvas's width scaling. */
    void draw(MenuCanvas ui, float width) {
        float offset = offset();
        if (offset + WIDTH / 2 + 192 <= 0 || width <= 0) return;

        ui.face("garageLight", ASSETS + "garage-light");
        ui.face("garageRegular", ASSETS + "garage-regular");
        float scale = width / WIDTH;
        float center = (WIDTH / 2 + offset) * scale;
        float left = center - 192 * scale;
        float top = 540 + (12 - 230) * scale;
        float size = 36 * scale;
        float w = 384 * scale;
        rounded(ui, left, top, w, 460 * scale, 15.2f * scale, 0);
        rounded(ui, left, top + 90 * scale, w, 360 * scale, 4 * scale, 19 / 255f);
        rounded(ui, left, top + 42.1f * scale, w, 50 * scale, 4 * scale, 0);
        for (int i = 0; i < heading.length; i++) {
            if (" ".equals(heading[i])) continue;
            ui.text("garageLight", heading[i], center + centers[i] * scale, top + 25 * scale,
                    size, true, 1, 1, 237 / 255f, 92 / 255f);
        }
        ui.text("garageLight", titles[selected], center, top + 67.1f * scale, size, true, SUBTITLE);
        String[] body = lines[selected];
        float y = top + (270 - (body.length - 1) * lineHeight / 2) * scale;
        for (String line : body) {
            ui.text("garageRegular", line, center, y, size, true, 1);
            y += lineHeight * scale;
        }
    }

    // The original panel and inset use different corner radii. Keep the central fill
    // and the paired edge strips disjoint so translucent areas are composited once.
    private static void rounded(MenuCanvas ui, float x, float y, float w, float h,
                                float radius, float gray) {
        int count = (int) Math.ceil(radius);
        float dy = radius / count;
        ui.fill(x, y + radius, w, h - 2 * radius, gray, gray, gray, SHADE);
        for (int i = 0; i < count; i++) {
            float d = radius - (i + .5f) * dy;
            float inset = radius - (float) Math.sqrt(radius * radius - d * d);
            ui.fill(x + inset, y + i * dy, w - 2 * inset, dy, gray, gray, gray, SHADE);
            ui.fill(x + inset, y + h - (i + 1) * dy, w - 2 * inset, dy, gray, gray, gray, SHADE);
        }
    }
}
