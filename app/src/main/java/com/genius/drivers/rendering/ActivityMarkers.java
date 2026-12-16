package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.progression.PickupEvent;

/** Only the active solo event owns markers. Collection areas can have no finish line. */
public final class ActivityMarkers implements Disposable {
    private static final String GATES="local/open/gates.json";
    private final PickupEvent challenge;
    private CityMarkers flags;
    private CircuitMarkers smoke;
    private CityCrash crash;
    private final Vector3 impact=new Vector3();

    public ActivityMarkers(VehiclePhysics scene,int id,PickupEvent challenge) {
        this.challenge=challenge;
        if (challenge!=null && challenge.bomb())
            crash=new CityCrash(new JsonReader().parse(Gdx.files.internal(CityTexture.ROOT+"effects.json")));
        if (!Gdx.files.internal(GATES).exists()) return;
        JsonValue data=new JsonReader().parse(Gdx.files.internal(GATES));
        if (data.getInt("schemaVersion")!=1) throw new IllegalArgumentException("Gate data version");
        for (JsonValue row:data.require("events")) {
            if (row.getInt("sourceId")!=id) continue;
            float[] goal=row.require("goalPose").asFloatArray();
            JsonValue markers=row.require("sites");
            float[][] sites=new float[markers.size][];
            int index=0;
            for (JsonValue site:markers) sites[index++]=site.asFloatArray();
            if (row.getInt("eventType")==1) flags=new CityMarkers(null,scene,goal,sites);
            else smoke=new CircuitMarkers(goal,sites,null);
            break;
        }
    }

    public void draw(PerspectiveCamera camera,VehicleState state,float dt,float alpha) {
        if (flags!=null) flags.draw(camera,state,dt,alpha);
        if (smoke!=null) smoke.draw(camera,dt);
        if (crash!=null && challenge.failed()) {
            int i=challenge.impactIndex();
            crash.draw(camera,state,dt,i<0?null:impact.set(challenge.x(i),challenge.y(i),challenge.z(i)));
        }
    }

    @Override public void dispose() {
        if (flags!=null) flags.dispose();
        if (smoke!=null) smoke.dispose();
        if (crash!=null) crash.dispose();
    }
}
