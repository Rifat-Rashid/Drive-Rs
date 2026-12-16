package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.IntMap;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.progression.DriftEvent;
import com.genius.drivers.progression.PickupEvent;
import com.genius.drivers.progression.PlayerProgress;
import com.genius.drivers.progression.WorldProgress;

/** Map anchors can differ from trigger positions. Never use these coordinates for travel. */
final class WorldMapCards implements Disposable {
    private static final String ROOT = "local/icons27/";
    private static final String GRADIENT = "local/intro/setup/dual.png";
    private static final String[] FILES = {"fill", "frame", "circle", "lock", "cupBase", "cup", "ticket"};
    private static final String[] CLASSES = {"S2", "S1", "A", "B", "C", "D"};
    private static final int[] CLASS_X = {90, 38, -4, -36, -68, -100};
    private static final Color[] CLASS_COLORS = {Color.valueOf("00cf49"), Color.valueOf("fff336"),
            Color.valueOf("00e1ff"), Color.valueOf("5ca2b7"), Color.valueOf("ffa7c8"), Color.WHITE};
    private static final Color[] MEDALS = {Color.valueOf("ffce00"), Color.valueOf("cccccc"), Color.valueOf("9c5f14")};
    private static final Color RACE = Color.valueOf("49cdff"), DRIFT = Color.valueOf("fff651"),
            SELECTED = Color.valueOf("ffc54e"), GREY = Color.valueOf("cccccc"),
            DARK = Color.valueOf("000000bf"), SOLID = Color.valueOf("4d4d4d"),
            BUBBLE = Color.valueOf("00000080"), NUMBER = Color.valueOf("e5e5e5"),
            NEW = Color.valueOf("fff65f"), LOCK = Color.valueOf("ffffffc0"), BASE = Color.valueOf("ffffff60");

    private static final class Card {
        final int id;
        final float u, v;
        final String number;
        final int[] targets;
        int race = -1, eventIndex = -1, carClass = -1;
        String name;
        DriftEvent event;
        PickupEvent pickup;

        Card(JsonValue row) {
            id = row.getInt("sourceId");
            u = .5f + (row.getFloat("x") + 1127.6f) / 14280;
            v = .5f - (row.getFloat("y") - 12) / 7140;
            number = Integer.toString(row.getInt("number"));
            targets = row.has("targets") ? row.get("targets").asIntArray() : null;
        }
    }

    private final WorldProgress world;
    private final PlayerProgress player;
    private final IntMap<Card> byId = new IntMap<>();
    private final Array<Card> ordered = new Array<>();
    private final GlyphLayout layout = new GlyphLayout();
    private Texture fill, frame, circle, lock, cupBase, cup, ticket, gradient;
    private float pulse;

    WorldMapCards(PlayerProgress player) {
        this.player = player;
        world = player.world();
        FileHandle positions = Gdx.files.internal(ROOT + "positions.json");
        if (!positions.exists() || !Gdx.files.internal(GRADIENT).exists()) return;
        for (String file : FILES) if (!Gdx.files.internal(ROOT + file + ".png").exists()) return;
        for (JsonValue row : new JsonReader().parse(positions)) {
            Card card = new Card(row);
            byId.put(card.id, card);
            ordered.add(card);
        }
        for (int i = 0; i < world.size(); i++) {
            JsonValue race = world.course(i);
            Card card = byId.get(race.getInt("sourceId"));
            if (card == null) continue;
            card.race = i;
            card.name = race.getString("name");
            if (!race.getBoolean("allClassesUnlocked")) card.carClass = race.getInt("performanceClass");
        }
        for (int i = 0; i < player.eventCount(); i++) {
            DriftEvent event = player.event(i);
            Card card = byId.get(event.sourceId());
            if (card == null) continue;
            card.event = event;
            card.eventIndex = i;
            card.name = event.name();
        }
        for (PickupEvent pickup : player.pickups()) {
            Card card = byId.get(pickup.sourceId());
            if (card == null) continue;
            card.pickup = pickup;
            card.name = pickup.name();
        }
        // Fall back to the standard markers if a partial pack would leave a selectable course invisible.
        int count = 0;
        for (Card card : ordered) if (card.name != null) count++;
        if (count != world.size() + player.eventCount() + player.pickups().length) {
            byId.clear();
            ordered.clear();
        }
    }

    boolean available() { return ordered.size > 0; }
    float u(int id) { Card c = byId.get(id); return c == null ? Float.NaN : c.u; }
    float v(int id) { Card c = byId.get(id); return c == null ? Float.NaN : c.v; }

    private static Texture load(String path) {
        Texture texture = new Texture(Gdx.files.internal(path), true);
        texture.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
        return texture;
    }

    private void loadArt() {
        fill = load(ROOT + "fill.png");
        frame = load(ROOT + "frame.png");
        circle = load(ROOT + "circle.png");
        lock = load(ROOT + "lock.png");
        cupBase = load(ROOT + "cupBase.png");
        cup = load(ROOT + "cup.png");
        ticket = load(ROOT + "ticket.png");
        gradient = load(GRADIENT);
    }

    private static void image(SpriteBatch batch, Texture texture, Color tint,
                              float x, float y, float w, float h) {
        batch.setColor(tint);
        batch.draw(texture, x - w / 2, y - h / 2, w, h);
    }

    private void text(SpriteBatch batch, BitmapFont font, String title, Color tint, float x, float y,
                      float height, float width, boolean wrap) {
        font.getData().setScale(height * font.getScaleY() / font.getCapHeight());
        layout.setText(font, title, tint, width, Align.center, wrap);
        float fit = Math.max(layout.width / width, layout.height / (height * (wrap ? 3.7f : 1.1f)));
        if (fit > 1) {
            font.getData().setScale(font.getScaleY() / fit);
            layout.setText(font, title, tint, width, Align.center, wrap);
        }
        font.draw(batch, layout, x - width / 2, y + layout.height / 2);
    }

    /** Gold, silver, bronze, or no qualifying record. */
    private int medal(Card c) {
        if (c.race >= 0) {
            int place = world.bestPlace(c.race);
            return place > 0 && place <= 3 ? place - 1 : 3;
        }
        boolean timed = c.pickup != null ? c.pickup.bomb() : c.event.timed();
        float record = c.pickup != null ? c.pickup.record() : c.event.record();
        if (record > 0) for (int i = 0; i < 3; i++)
            if (timed ? record <= c.targets[i] : record >= c.targets[i]) return i;
        return 3;
    }

    void draw(SpriteBatch batch, BitmapFont font, boolean races, float left, float bottom,
              float mapWidth, int selectedSourceId, boolean detail) {
        if (!available() || mapWidth <= 0) return;
        if (fill == null) loadArt();
        float color = batch.getPackedColor(), sx = font.getScaleX(), sy = font.getScaleY();
        boolean integer = font.usesIntegerPositions();
        font.setUseIntegerPositions(false);
        pulse = (pulse + Gdx.graphics.getDeltaTime()) % 2;
        float right = 720f * Gdx.graphics.getWidth() / Gdx.graphics.getHeight() - 320;
        float scale = mapWidth / 14280f;
        // Keep the selected course above nearby markers, including in the condensed overview.
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < ordered.size; i++) {
            Card c = ordered.get(i);
            if (c.name == null || (c.race >= 0) != races) continue;
            boolean selected = c.id == selectedSourceId;
            if (selected != (pass == 1)) continue;
            float x = left + c.u * mapWidth, y = bottom + (1 - c.v) * mapWidth * .5f;
            float margin = detail ? 256 * scale : 18;
            if (x < -margin || x > right + margin || y < -margin || y > 720 + margin) continue;
            boolean open = races ? world.unlocked(c.race) : c.pickup != null || player.eventUnlocked(c.eventIndex);
            Color accent = !open ? GREY : races ? RACE : c.event != null && !c.event.timed() ? DRIFT : Color.WHITE;
            int award = open ? medal(c) : 3;
            if (detail) card(batch, font, c, x, y, scale, accent, open, selected, award);
            else overview(batch, x, y, accent, open, selected, award);
        }
        font.getData().setScale(sx, sy);
        font.setUseIntegerPositions(integer);
        batch.setPackedColor(color);
    }

    private void overview(SpriteBatch batch, float x, float y, Color accent,
                          boolean open, boolean selected, int award) {
        float side = selected ? 30 : open ? 21 : 15;
        if (selected) image(batch, fill, SELECTED, x, y, side + 6, side + 6);
        image(batch, fill, open ? Color.BLACK : DARK, x, y, side, side);
        image(batch, frame, accent, x, y, side, side);
        if (!open) image(batch, lock, LOCK, x, y, side * .53f, side * .65f);
        else if (award < 3) image(batch, cup, MEDALS[award], x, y, side * .72f, side * .72f);
        else image(batch, cupBase, accent, x, y, side * .72f, side * .72f);
    }

    private void card(SpriteBatch batch, BitmapFont font, Card c, float x, float y, float s,
                      Color accent, boolean open, boolean selected, int award) {
        if (selected) image(batch, frame, SELECTED, x, y, 294*s, 294*s);
        image(batch, circle, BUBBLE, x-149.4f*s, y+133.53f*s, 72*s, 72*s);
        text(batch, font, c.number, NUMBER, x-149.4f*s, y+133.53f*s, 44*s, 74*s, false);
        image(batch, fill, c.race >= 0 || c.event != null && !c.event.timed() ? DARK : SOLID,
                x, y, 256*s, 256*s);
        image(batch, frame, accent, x, y, 268.8f*s, 268.8f*s);
        text(batch, font, c.name, open ? Color.WHITE : GREY, x, y+79*s, 23*s, 232*s, true);
        if (!open) {
            image(batch, lock, LOCK, x, y+9*s, 104*s, 128*s);
            return;
        }
        image(batch, cupBase, BASE, x, y+3.8f*s, 102*s, 102*s);
        if (award < 3) image(batch, cup, MEDALS[award], x, y+4*s, 96*s, 96*s);
        if (c.race >= 0) {
            if (c.carClass >= 0) {
                image(batch, circle, BUBBLE, x, y-92*s, 72*s, 72*s);
                text(batch, font, CLASSES[c.carClass], CLASS_COLORS[c.carClass], x, y-92*s, 44*s, 72*s, false);
            } else {
                image(batch, gradient, BUBBLE, x, y-96*s, 280*s, 64*s);
                for (int i = 0; i < CLASSES.length; i++) {
                    text(batch, font, CLASSES[i], CLASS_COLORS[i], x+CLASS_X[i]*s, y-96*s,
                            29*s, (i < 2 ? 48 : 30)*s, false);
                }
            }
        }
        if (award == 3 && pulse < 1) {
            text(batch, font, "NEW!", NEW, x, y+166*s, 42*s, 220*s, false);
            image(batch, ticket, Color.WHITE, x, y+219.9f*s, 128*s, 66.5f*s);
        }
    }

    @Override public void dispose() {
        for (Texture texture : new Texture[]{fill, frame, circle, lock, cupBase, cup, ticket, gradient})
            if (texture != null) texture.dispose();
        fill = frame = circle = lock = cupBase = cup = ticket = gradient = null;
    }
}
