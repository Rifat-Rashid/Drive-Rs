package com.genius.drivers.vehicles;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.progression.PlayerProgress;
import java.util.ArrayList;
import java.util.List;

/** The garage can preview any finish. Only owned paint is applied on exit. */
public final class PaintShop {
    public static final class Finish {
        public final String name;
        public final boolean stock;
        public final float[] color;
        public final float metal, gloss;
        private final int baseCost;

        Finish(JsonValue item) {
            name=item.getString("name");
            stock=item.getInt("level")==0;
            color=item.require("colour").asFloatArray();
            metal=item.getFloat("metallic");
            gloss=item.getFloat("smoothness");
            baseCost=item.getInt("cost");
            if (stock != (baseCost==0) || baseCost<0) throw new IllegalArgumentException("Finish price");
        }
    }

    public static Material factory(JsonValue definition) {
        Material result=new Material();
        result.select(definition,null);
        return result;
    }

    public static final class Material {
        public float[] base, inner, outer;
        public float glossIn, glossOut, metallic, highlight;
        public boolean layered;

        void select(JsonValue factory, Finish paint) {
            layered = factory.has("_ColIn");
            base = factory.get("_Color").asFloatArray();
            inner = layered ? factory.get("_ColIn").asFloatArray() : base;
            outer = layered ? factory.get("_ColOut").asFloatArray() : base;
            glossIn = factory.getFloat("_GlossIn",factory.getFloat("_Glossiness"));
            glossOut = factory.getFloat("_GlossOut",glossIn);
            metallic = factory.getFloat("_Metallic");
            highlight = factory.getFloat("_Highlight",0);
            if (paint==null || paint.stock) return;
            base=inner=outer=paint.color;
            glossIn = layered ? paint.metal : paint.gloss;
            glossOut = paint.gloss;
            if (!layered) metallic=paint.metal;
        }
    }

    private final List<Finish> solid = new ArrayList<>(), metallic = new ArrayList<>();
    private final Preferences store;
    private final PlayerProgress progress;
    private final JsonValue catalog;
    private JsonValue factory;
    private String prefix;
    private boolean permitted;
    private float priceScale;
    private Finish fitted, preview;
    public final Material material = new Material();
    public boolean open, metal;

    public PaintShop(Preferences store,PlayerProgress progress) {
        this(store,progress,new JsonReader().parse(Gdx.files.internal("local/paint/stock.json")),
                new JsonReader().parse(Gdx.files.internal("local/paint/swatches.json")));
    }

    PaintShop(Preferences store,PlayerProgress progress,JsonValue catalog,JsonValue options) {
        this.store=store;
        this.progress=progress;
        this.catalog=catalog;
        for (JsonValue item:options) {
            ("PAINT".equals(item.getString("panel")) ? solid : metallic).add(new Finish(item));
        }
    }

    public static float priceScale(float ratio) {
        return ratio>.90f ? 1.8f : ratio>.45f ? 1.6f : ratio>.25f ? 1.4f :
                ratio>.20f ? 1.2f : ratio>.14f ? 1.1f : 1;
    }

    public boolean editable() { return permitted && available(); }
    public boolean available() { return factory!=null; }

    public void select(String id, boolean offer, JsonValue material,boolean permitted) {
        this.permitted=permitted;
        factory=null;
        for (JsonValue item:catalog) if (item.getString("id").equals(id)) factory=item;
        if (offer) factory = material==null || material.isNull()?null:material;
        if (factory==null) {
            open=false;
            fitted=preview=null;
            return;
        }
        priceScale=priceScale(factory.getFloat("powerToWeightRatio"));
        prefix="paint."+id+".";
        String code=store.getString(prefix+"selected","");
        fitted=solid.get(0);
        for (Finish option:solid) if (option.name.equals(code) && owns(option)) fitted=option;
        for (Finish option:metallic) if (option.name.equals(code) && owns(option)) fitted=option;
        close();
    }

    public void close() {
        open=false;
        metal=metallic.contains(fitted) && !fitted.stock;
        preview=fitted;
        material.select(factory,fitted);
    }

    public List<Finish> options() { return metal ? metallic : solid; }
    public Finish current() { return preview; }
    public int credits() { return progress.credits(); }
    public int cost() { return cost(preview); }
    public int cost(Finish item) { return (int)(item.baseCost*priceScale); }
    public boolean owned() { return owns(preview); }
    public boolean owns(Finish item) {
        return item.stock || store.getBoolean(prefix+"19."+item.name,false);
    }

    public void preview(int index) {
        if (!open || index<0 || index>=options().size()) return;
        preview=options().get(index);
        material.select(factory, preview);
        if (owned()) fit();
    }

    public boolean buy() {
        if (!editable() || !open || owned() || credits()<cost()) return false;
        if (!progress.spendCredits(cost())) return false;
        store.putBoolean(prefix+"19."+preview.name,true);
        fit();
        return true;
    }

    private void fit() {
        fitted=preview;
        store.putString(prefix+"selected",fitted.name).flush();
    }
}
