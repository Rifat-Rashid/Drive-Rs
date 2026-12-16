package com.genius.drivers;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.progression.CityEvent;
import com.genius.drivers.progression.PlayerProgress;
import com.genius.drivers.rendering.DriveRenderer;
import com.genius.drivers.ui.CityHud;
import com.genius.drivers.ui.CourseLoading;
import com.genius.drivers.rendering.CityMarkers;

/** Common city scenery plus one selected event layout and its temporary vehicle. */
final class CitySession implements Disposable {
    private static final int WHEEL_LAYERS=6465177;
    private final JsonValue rules;
    private final String selected;
    final CityHud hud=new CityHud();
    final int car;
    CityEvent course;
    private CourseLoading loader=new CourseLoading();
    CityMarkers markers;
    boolean loading=true;

    CitySession(JsonValue item,JsonValue vehicles,int activeCar) {
        String name=item.getString("eventName");
        if (!name.matches("[A-Z0-9_]+")) throw new IllegalArgumentException("Invalid course");
        rules=new JsonReader().parse(Gdx.files.internal("local/circuits/city/"+name+"/event.json"));
        course=new CityEvent(rules);
        if (!course.eventName().equals(name) || course.levelRequired()!=item.getInt("level")
                || course.tickets()!=item.getInt("tickets") || course.goldFallback()!=item.getInt("goldFallback"))
            throw new IllegalArgumentException("Course requirements disagree");
        selected=vehicles.get(activeCar).getString("id");
        String id=course.stunt()?course.carOverride():selected;
        int ix=0;
        for (JsonValue v:vehicles) {
            if (id.equals(v.getString("id"))) break;
            ix++;
        }
        if (ix==vehicles.size) throw new IllegalArgumentException("Missing event vehicle");
        car=ix;
    }

    boolean enter(PlayerProgress progress) { return progress.enterCity(course,selected); }

    boolean retry(PlayerProgress progress,DriveRenderer renderer,VehiclePhysics scene) {
        if (!course.canRetry(progress.tickets(),progress.gold())) return false;
        CityEvent next=new CityEvent(rules);
        if (!progress.enterCity(next,selected)) return false;
        markers.dispose();
        course=next;
        markers=new CityMarkers(course,scene);
        renderer.resetProps();
        return true;
    }

    boolean load(DriveRenderer renderer,VehiclePhysics scene) {
        if (loader!=null) {
            boolean ready=renderer.loadTrack();
            loader.draw("city",renderer.trackProgress());
            if (ready) {
                loader.dispose();
                loader=null;
            }
            return false;
        }
        boolean elapsed=hud.loading();
        if (markers==null) markers=new CityMarkers(course,scene);
        if (!elapsed) return false;
        loading=false;
        return true;
    }

    void configure(VehiclePhysics scene) {
        if (course.stunt()) return;
        JsonValue data=new JsonReader().parse(Gdx.files.internal("local/circuits/city/trigger.json"));
        if (data.getInt("schemaVersion")!=1) throw new IllegalArgumentException("City trigger version");
        scene.setFlagTrigger(data.require("cars").require(selected).asFloatArray(),
                data.require("bodyLayers").getInt(selected));
    }

    boolean driving() { return course.active() && !course.exploding(); }

    /** Layer 15 only is insufficient for roofs and some elevated platforms. */
    void position(VehiclePhysics scene,float[] pose,boolean recover) {
        if (!recover || !course.recover(pose)) course.spawn(pose);
        float y=pose[1]+5;
        float gap=scene.linecastDistance(pose[0],y,pose[2],pose[0],pose[1]-20,pose[2],WHEEL_LAYERS);
        if (!Float.isFinite(gap)) throw new IllegalStateException("Missing event platform "+course.eventName());
        pose[1]=y-gap;
    }

    @Override public void dispose() {
        if (loader!=null) loader.dispose();
        if (markers!=null) markers.dispose();
        hud.dispose();
    }
}
