package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import static com.genius.drivers.ui.GarageLayout.HEIGHT;
import static com.genius.drivers.ui.GarageLayout.WIDTH;

/** Garage entry notices and the choices that precede the first vehicle selection. */
public final class FirstVisit {
    /** The game owns the profile and applies each driving preference as soon as it changes. */
    public interface Listener {
        /** Mark the presentation as seen. The starter cars and credits are already in the profile. */
        void starterShown();
        /** Index of the selected card, in controller mode order. */
        void physics(int mode);
        void controls(boolean tilt);
    }

    enum Panel { NONE, PHYSICS, CONTROLS }

    private static final String ROOT = "local/intro/setup/";
    private static final float START = 2, INTERVAL = 2.5f, DURATION = 2, EXIT = 1 / 6f;
    private static final int NOTICES = 5;
    private static final float[] CENTERS = {338, 960, 1582, 564, 1356};
    private static final int[] COLORS = {0x00b41d, 0xe0a400, 0xb4000b, 0xff66a2, 0x00a8f3};
    private static final int[] ACCENTS = {0x007814, 0xca8e00, 0x930700};
    private static final int[] ACCENT_WIDTHS = {462, 206, 334};
    private static final float SHADE = 1 - (float) Math.pow(1 - 192 / 255f, 1 / 2.2);
    private Listener listener;
    private Panel panel = Panel.NONE;
    private boolean showNotices, needsPhysics, needsControls;
    private float time;
    private Labels labels;

    void setListener(Listener listener) {
        this.listener = listener;
    }

    void enter(boolean starterCashAwarded, boolean hasSelectedPhysics, boolean hasSelectedControls) {
        if (listener == null && !(starterCashAwarded && hasSelectedPhysics && hasSelectedControls))
            throw new IllegalStateException("First visit requires a settings listener");
        time = 0;
        panel = Panel.NONE;
        showNotices = !starterCashAwarded;
        needsPhysics = !hasSelectedPhysics;
        needsControls = !hasSelectedControls;
    }

    void advance(float dt) {
        if (!(dt > 0)) return;
        float before = time;
        time += dt;
        if (showNotices && before < START && time >= START) listener.starterShown();
    }

    int notification() {
        if (!showNotices || time < START) return -1;
        int index = (int) ((time - START) / INTERVAL);
        return index < NOTICES && time - START - index * INTERVAL < DURATION + EXIT ? index : -1;
    }

    // The starter animation changes opacity only. It doesn't gate the button's input.
    boolean playVisible() {
        return panel != Panel.PHYSICS && (!showNotices || time < START || time >= START + 10);
    }

    boolean upgradesAvailable() {
        return !needsPhysics && !needsControls;
    }

    Panel panel() {
        return panel;
    }

    boolean back() {
        if (panel == Panel.NONE) return false;
        panel = Panel.NONE;
        return true;
    }

    /** True when the current owned vehicle can be selected without another prompt. */
    boolean play() {
        panel = needsPhysics ? Panel.PHYSICS : needsControls ? Panel.CONTROLS : Panel.NONE;
        return panel == Panel.NONE;
    }

    // Touch coordinates arrive in 1080-high units. The prompt grids scale with width.
    static int card(Panel panel, float width, float x, float y) {
        if (panel == Panel.NONE || !(width > 0)) return -1;
        float scale = WIDTH / width;
        float localY = (y - HEIGHT / 2) * scale + 302;
        if (localY < 104 || localY >= 464) return -1;
        boolean physics = panel == Panel.PHYSICS;
        float half = physics ? 295 : 300;
        for (int i = physics ? 0 : 3; i < (physics ? 3 : 5); i++) {
            float dx = x * scale - CENTERS[i];
            if (dx >= -half && dx < half) return i;
        }
        return -1;
    }

    boolean choose(float width, float x, float y) {
        int id = card(panel, width, x, y);
        if (id < 0) return false;
        if (panel == Panel.PHYSICS) {
            listener.physics(id);
            needsPhysics = false;
        } else {
            listener.controls(id == 3);
            needsControls = false;
        }
        return play();
    }

    void draw(MenuCanvas ui, float width) {
        int index = notification();
        if (panel == Panel.NONE && index < 0) return;
        if (labels == null) labels = new Labels();
        if (index >= 0) {
            ui.begin(width, HEIGHT);
            drawNotification(ui, width, index, time - START - index * INTERVAL);
            ui.end();
        }
        if (panel != Panel.NONE) {
            float height = HEIGHT * WIDTH / width;
            ui.begin(WIDTH, height);
            drawPanel(ui, height / 2 - 302);
            ui.end();
        }
    }

    private static final class Labels {
        final String physics, controls, tip;
        final String[] titles, headings = new String[NOTICES];
        final String[][] descriptions = new String[5][], messages = new String[NOTICES][];

        Labels() {
            JsonValue data = new JsonReader().parse(Gdx.files.internal(ROOT + "labels.json"));
            physics = data.getString("physics");
            controls = data.getString("controls");
            tip = data.getString("tip");
            titles = data.require("titles").asStringArray();
            for (int i = 0; i < descriptions.length; i++)
                descriptions[i] = data.require("descriptions").getString(i).split("\n");
            for (int i = 0; i < NOTICES; i++) {
                JsonValue pair = data.require("notifications").get(i);
                headings[i] = pair.getString(0);
                messages[i] = pair.getString(1).split("\n");
            }
        }
    }

    private void drawPanel(MenuCanvas ui, float top) {
        boolean physics = panel == Panel.PHYSICS;
        ui.shade(0, top, WIDTH, 540, .5f);
        gradient(ui, 960, top, 720, 50, 0);
        String title = physics ? labels.physics : labels.controls;
        ui.text("title", title, 961, top + 26, 30, true, .5f, .316f, .599f, .736f, 1, 1.5f);
        ui.text("title", title, 960, top + 25, 30, true, 1, 1, 1, 1, 1, 1.5f);
        if (physics) {
            for (int i = 0; i < 3; i++) drawCard(ui, top, i);
            ui.face("garageFooter", "local/intro/tap");
            ui.text("garageFooter", labels.tip, 960, top + 505, 24, true, .9f, 1, 1, 1, 1, 1.2f);
        } else {
            drawCard(ui, top, 3);
            drawCard(ui, top, 4);
        }
    }

    private static void gradient(MenuCanvas ui, float center, float y, float w, float h, int color) {
        ui.asset(ROOT + "dual.png", center - w / 2, y, w, h, 1, 0,
                (color >> 16) / 255f, ((color >> 8) & 255) / 255f, (color & 255) / 255f);
    }

    static float previewPhase(float time) {
        float t = 1 - Math.abs(time % 2 - 1);
        return t < .5f ? 2 * t * t : 1 - 2 * (1 - t) * (1 - t);
    }

    private void drawCard(MenuCanvas ui, float top, int id) {
        float center = CENTERS[id], w = id < 3 ? 590 : 600, x = center - w / 2;
        if (id < 3) {
            ui.asset(ROOT + "physics.png", x, top + 136, w, 328, 1);
            float pad = id == 0 ? x + 96 : x + w - 96;
            ui.asset(id == 0 ? ROOT + "left.png" : ROOT + "right.png",
                    pad - 128, top + 86.1f, 256, 256, 1);
        } else {
            float phase = previewPhase(time);
            float scale = id == 3 ? 1 : 1 + .05f * phase;
            float angle = id == 3 ? 10 * phase - 5 : 0;
            ui.asset(id == 3 ? ROOT + "tilt.png" : ROOT + "arrows.png",
                    center - 300 * scale, top + 284 - 130 * scale, 600 * scale, 260 * scale,
                    1, angle, 1, 1, 1);
        }
        ui.asset(ROOT + "bottom.png", x, top + 208, w, 256, SHADE, 0, 0, 0, 0);
        int c = COLORS[id];
        ui.fill(x, top + 100.51f, w, 40, (c >> 16) / 255f, ((c >> 8) & 255) / 255f,
                (c & 255) / 255f, 1);
        if (id < 3) gradient(ui, center, top + 100.51f, ACCENT_WIDTHS[id], 40, ACCENTS[id]);
        ui.text("label", labels.titles[id], center, top + 122, 28, true, 1);
        String[] lines = labels.descriptions[id];
        for (int j = 0; j < lines.length; j++) {
            float y = top + 442 - (lines.length - 1 - j) * 32.69f;
            ui.text("label", lines[j], center, y, 24, true, 1);
        }
    }

    private static float smooth(float t) {
        return t * t * (3 - 2 * t);
    }

    static float popupScale(float age) {
        if (age >= DURATION) return 1 - .2f * smooth((age - DURATION) / EXIT);
        float t = age * 6;
        if (t < 1) return .8f + .25f * smooth(t) + .1f * t * t * (t - 1);
        if (t < 2) {
            t -= 1;
            return 1.05f + .05f * smooth(t) + .1f * t * (t - 1) * (t - 1);
        }
        if (t < 2.5f) return 1.10f - .1f * smooth(2 * (t - 2));
        return 1;
    }

    private void drawNotification(MenuCanvas ui, float width, int index, float age) {
        float scale = (float) Math.sqrt(width / WIDTH);
        float x = 72 * scale;
        scale *= popupScale(age);
        float top = HEIGHT / 2 - 128 * scale;
        float alpha = age < DURATION ? smooth(Math.min(1, age * 3)) :
                1 - smooth((age - DURATION) / EXIT);
        ui.shade(x, top, 640 * scale, 256 * scale, SHADE * alpha);
        ui.shade(x, top, 640 * scale, 64 * scale, .27f * alpha);
        ui.text("heading", labels.headings[index], x + 312.5f * scale, top + 32 * scale,
                42 * scale, true, alpha, 1, 135 / 255f, 60 / 255f, 1, 4.2f * scale);
        String[] lines = labels.messages[index];
        for (int i = 0; i < lines.length; i++) {
            ui.text("heading", lines[i], x + 320 * scale, top + (116 + 42.2027f * i) * scale,
                    36 * scale, true, alpha);
        }
    }
}
