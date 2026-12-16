package com.genius.drivers;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehiclePhysics;
import com.genius.drivers.progression.CircuitRace;
import com.genius.drivers.rendering.DriveRenderer;
import com.genius.drivers.rendering.CircuitMarkers;
import com.genius.drivers.simulation.RaceField;
import com.genius.drivers.ui.CircuitHud;
import com.genius.drivers.ui.CourseLoading;

final class CircuitSession implements Disposable {
    private enum State { LOAD_TRACK, LOAD_CARS, MODE, INTRO, DRIVE, RESULT }
    private State state=State.LOAD_TRACK;
    private final String root,sceneName;
    private CourseLoading loader=new CourseLoading();
    final CircuitRace race;
    final JsonValue course;
    final int worldIndex;
    final CircuitHud hud=new CircuitHud();
    final float[] cameraPose=new float[6];
    private final int carClass;
    RaceField field;
    private CircuitMarkers markers;
    int mode;

    static boolean available(JsonValue selected) {
        if (!"RACE1".equals(selected.getString("eventName"))) return false;
        String id=selected.getString("title").toLowerCase(java.util.Locale.ROOT);
        return id.matches("[a-z0-9]+") && Gdx.files.internal("local/circuits/"+id+"/race.json").exists();
    }

    CircuitSession(JsonValue selected,int carClass) {
        course=null;
        worldIndex=-1;
        sceneName=selected.getString("sceneName");
        root="local/circuits/"+selected.getString("title").toLowerCase(java.util.Locale.ROOT)+"/";
        JsonReader reader=new JsonReader();
        race=new CircuitRace(reader.parse(Gdx.files.internal(root+"race.json")),
                reader.parse(Gdx.files.internal(root+"route.json")));
        if (selected.getInt("level")!=race.levelRequired()) throw new IllegalStateException("Course level");
        this.carClass=carClass;
    }

    CircuitSession(JsonValue selected,JsonValue poses,int index,int carClass) {
        sceneName="MainSceneNewWorldRelease";
        root=null;
        course=selected;
        worldIndex=index;
        race=new CircuitRace(course,course.require("route"),poses);
        this.carClass=carClass;
    }

    void start(DriveRenderer renderer,VehiclePhysics scene,float[] spawn) {
        if (course==null) renderer.circuit(root,null,scene);
        else {
            race.grid(0,.5f,spawn);
            renderer.worldRace(course,scene);
            if (!renderer.stream(spawn[0],spawn[2])) throw new IllegalStateException("Race grid outside world");
        }
    }
    boolean loading() { return state==State.LOAD_TRACK || state==State.LOAD_CARS; }
    boolean selecting() { return state==State.MODE; }
    boolean racing() { return state==State.DRIVE; }
    boolean finished() { return state==State.RESULT; }

    /** Return true once, when the caller should place the player on the pavement. */
    boolean load(DriveRenderer renderer,VehiclePhysics scene,float[] spawn) {
        if (state==State.LOAD_TRACK) {
            if (course!=null) renderer.stream(spawn[0],spawn[2]);
            boolean ready=renderer.loadTrack();
            if (course!=null) loader.drawScene(sceneName,renderer.trackProgress());
            else loader.draw("track",renderer.trackProgress(),sceneName);
            if (!ready) return false;
            loader.dispose();
            loader=null;
            field=course==null ? new RaceField(race,scene,carClass)
                    : new RaceField(race,scene,carClass,new java.util.Random(),course);
            field.place(spawn);
            state=State.LOAD_CARS;
            return true;
        }
        boolean ready=renderer.loadCompetitors(field);
        if (hud.loading() && ready) state=State.MODE;
        return false;
    }

    void choose(int value) {
        if (value<0 || value>2 || !selecting()) throw new IllegalArgumentException("Race mode");
        markers=new CircuitMarkers(race);
        mode=value;
        state=State.INTRO;
    }

    void restart(float[] spawn) {
        if (course==null || !finished()) throw new IllegalStateException("Not a world result");
        field.restart(spawn);
        state=State.INTRO;
    }

    void beforeStep() {
        if (state==State.INTRO && race.advanceIntro(VehiclePhysics.STEP)) state=State.DRIVE;
        field.step();
    }

    void afterStep() {
        field.afterStep();
        if (race.finished()) state=State.RESULT;
    }

    boolean flyby(PerspectiveCamera camera) {
        if (state!=State.INTRO || !race.introPose(cameraPose)) return false;
        camera.position.set(cameraPose[0],cameraPose[1],-cameraPose[2]);
        camera.up.set(Vector3.Y);
        camera.lookAt(cameraPose[3],cameraPose[4],-cameraPose[5]);
        camera.update();
        return true;
    }

    void drawMarkers(PerspectiveCamera camera,float seconds) {
        markers.draw(camera,seconds);
    }

    @Override public void dispose() {
        if (loader!=null) loader.dispose();
        if (markers!=null) markers.dispose();
        if (field!=null) field.dispose();
        hud.dispose();
    }
}
