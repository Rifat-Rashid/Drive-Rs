package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.*;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.world.SpeedCameras;
import com.genius.drivers.rendering.PackTexture;
import com.genius.drivers.progression.DriftEvent;
import com.genius.drivers.progression.PlayerProgress;
import com.genius.drivers.progression.WorldProgress;
import com.genius.drivers.progression.PickupEvent;
import com.genius.drivers.ui.RegionalAtlas.Sheet;

/** World map, route preview, drive-up entry and current event display. */
public final class EventMap extends InputAdapter implements Disposable {
    public enum Action { NONE, MAP, REGION, SPRINT, TRAVEL, TRAVEL_RACE, START_RACE, ENTER, DISMISS, CLOSE }
    private final ShapeRenderer ui = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();
    private final Matrix4 projection = new Matrix4();
    private final PlayerProgress player;
    private DriftEvent event;
    private PickupEvent special;

    public PickupEvent activity() { return special; }
    public boolean resultReady() { return event.finished() || special!=null && special.finished(); }
    private boolean active() { return event.active() || special!=null && special.active(); }
    private boolean nearby(VehicleState car) { return special==null?event.nearby(car):special.nearby(car); }
    private PickupEvent pickup(int index) { return player.pickups()[index-player.eventCount()]; }
    private float iconX(int i) { return i>=player.eventCount()?pickup(i).mapX():player.event(i).mapX(); }
    private float iconZ(int i) { return i>=player.eventCount()?pickup(i).mapZ():player.event(i).mapZ(); }
    private static final String[] MEDALS = {"GOLD","SILVER","BRONZE","FINISHED"};
    private static final int PITCH=65, PAGE=6;
    private final WorldProgress world;
    private final WorldMapCards cards;
    private final MapViewport viewport=new MapViewport();
    private final RegionalAtlas alps=new RegionalAtlas(Sheet.ALPS);
    private final RegionalAtlas riviera=new RegionalAtlas(Sheet.RIVIERA);
    private RegionalAtlas atlas;
    private boolean credits;
    private final AlpineSprint sprint=new AlpineSprint();
    private final MapGesture gesture=new MapGesture();
    private final MapWaypoint waypoint=new MapWaypoint();
    private Sheet waypointSheet=Sheet.WORLD;
    private boolean controlReleased;

    /** The full map and the three closer views share one focus in normalized map space. */
    static final class MapViewport {
        private static final float[] SCALES={0,.4f,.6f,.75f};
        int zoom;
        Sheet sheet=Sheet.WORLD;
        float u=.5f,v=.5f;
        float width(float overview) { return zoom==0?overview:sheet.width*SCALES[zoom]; }
        void focus(float x,float y) { u=MathUtils.clamp(x,0,1); v=MathUtils.clamp(y,0,1); }
        void move(float dx,float dy) {
            if (zoom>0) focus(u-dx/width(0),v-dy/(sheet.height*SCALES[zoom]));
        }
        void change(int step) { zoom=MathUtils.clamp(zoom+step,0,SCALES.length-1); }
    }

    @Override public boolean touchDragged(int x,int y,int pointer) {
        if (!open) return false;
        float k=720f/Gdx.graphics.getHeight();
        gesture.drag(pointer,x*k,720-y*k,viewport);
        return true;
    }

    @Override public boolean touchUp(int x,int y,int pointer,int button) {
        if (!open) return false;
        float k=720f/Gdx.graphics.getHeight();
        switch (gesture.release(pointer,x*k,720-y*k,Gdx.input.getCurrentEventTime())) {
            case PLACE:
                waypointSheet=viewport.sheet;
                if (atlas!=null) viewport.sheet.pin(waypoint,(gesture.x-left)/mapWidth,1-(gesture.y-bottom)/mapHeight);
                else waypoint.place(gesture.x,gesture.y,left,bottom,mapWidth);
                break;
            case CLEAR:
                waypoint.active=false;
                break;
            case CONTROL:
                tapX=gesture.x;
                tapY=gesture.y;
                controlReleased=true;
                break;
            default: break;
        }
        return true;
    }

    @Override public boolean touchCancelled(int x,int y,int pointer,int button) {
        if (!open) return false;
        cancelTouch();
        return true;
    }

    public void cancelTouch() {
        gesture.cancel();
        controlReleased=false;
    }
    private final IntArray entries=new IntArray();
    private boolean races;
    private int page,selectedRace=-1,nearRace=-1,carClass;
    private final Vector3 projected=new Vector3();
    private final Vector2 arrived=new Vector2();
    private boolean teleported;
    private PerspectiveCamera cameraView;
    private final Minimap minimap = new Minimap();
    private final Color cyan = Color.valueOf("7de8ff");
    private final Color gold = Color.valueOf("ffc54e");
    private final Color pink = Color.valueOf("ff4889");
    private final Color panel = new Color(.022f,.043f,.062f,.91f);
    private final SpeedCameras cameras;
    private Texture map,ring,camera,star;
    private float width, left, mapWidth, mapHeight, bottom;
    private boolean open;
    private float tapX,tapY;

    private boolean zoomControl(float px,float py) {
        return (atlas!=null || cards.available()) && px<92 && py>=480 && (py>=558 || viewport.zoom>0);
    }

    // Pointer zero may already be holding a pedal when a second finger taps the map.
    @Override public boolean touchDown(int x,int y,int pointer,int button) {
        float k=720f/Gdx.graphics.getHeight(),px=x*k,py=720-y*k;
        if (!open) {
            tapX=px;
            tapY=py;
            return false;
        }
        if (controlReleased) return true;
        boolean control=credits || px>=width-320 || zoomControl(px,py) || regionControl(px,py);
        long now=Gdx.input.getCurrentEventTime();
        // Finish a pending icon selection before a quick subsequent Fast Travel press.
        if (control && gesture.singleTap(now,true)) mapTap(gesture.x,gesture.y);
        if (control || (px>=left && px<=left+mapWidth && py>=bottom && py<=bottom+mapHeight))
            gesture.press(pointer,px,py,!control,now);
        return true;
    }

    public EventMap(PlayerProgress player,SpeedCameras cameras) {
        this.cameras=cameras;
        this.player=player;
        world=player.world();
        cards=new WorldMapCards(player);
        event=player.event();
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear);
    }

    public boolean visible() { return open; }

    public static float u(float x) { return .5f + (x-MapWaypoint.CENTER_X)/MapWaypoint.WIDTH; }
    public static float v(float z) { return .5f - (z-MapWaypoint.CENTER_Z)/MapWaypoint.HEIGHT; }
    private float x(float x) { return left+mapWidth*(atlas!=null?viewport.sheet.u(x):u(x)); }
    private float y(float z) { return bottom+mapHeight*(1-(atlas!=null?viewport.sheet.v(z):v(z))); }

    // Keep the event control and its hit area together when the mirror occupies the center.
    static final class Banner {
        float x,top,w,h;
        void set(float width,boolean mirror,boolean mapButton) {
            w=mirror?Math.min(380,width*.35f):460;
            x=mirror?width-w:(width-w)/2;
            top=mirror && mapButton?642:720;
            h=mirror?92:115;
        }
        boolean hit(float px,float py) {
            return px>=x && px<=x+w && py>=top-h && py<=top;
        }
    }
    private final Banner banner=new Banner();

    private void layout(boolean showMinimap,boolean mirror) {
        width=720f*Gdx.graphics.getWidth()/Gdx.graphics.getHeight();
        // Keep the western cape clear of the zoom controls and region buttons.
        mapWidth=viewport.width(Math.min(width-340,atlas==alps?1032:atlas==riviera?1120:1248));
        mapHeight=mapWidth*viewport.sheet.height/viewport.sheet.width;
        left=(width-320-mapWidth)*.5f;
        bottom=(atlas==riviera ? 376 : 360)-mapHeight/2;
        if (viewport.zoom>0) {
            left=MathUtils.clamp((width-320)/2-viewport.u*mapWidth,width-320-mapWidth,0);
            bottom=MathUtils.clamp(360-(1-viewport.v)*mapHeight,720-mapHeight,0);
        }
        banner.set(width,mirror,!showMinimap && mapAvailable());
    }

    static String time(float seconds) {
        int ticks=Math.round(seconds*100);
        int s=ticks/100%60, fraction=ticks%100;
        return ticks/6000+":"+(s<10?"0":"")+s+"."+(fraction<10?"0":"")+fraction;
    }

    public int raceSelection() { return selectedRace; }
    public void arrive(int index,VehicleState state) {
        selectedRace=nearRace=index;
        teleported=index>=0;
        arrived.set(state.x,state.z);
    }

    private void select(int index) {
        if (races) selectedRace=index;
        else if (index>=player.eventCount()) special=pickup(index);
        else if (player.selectEvent(index)) { special=null; event=player.event(); }
    }

    private void list(boolean showRaces) {
        entries.clear();
        races=showRaces;
        if (races) {
            for (int i=0;i<world.size();i++) if (world.isRace(i) && world.unlocked(i)) entries.add(i);
        } else {
            for (int i=0;i<player.eventCount();i++) if (player.eventUnlocked(i)) entries.add(i);
            for (int i=0;i<player.pickups().length;i++) entries.add(player.eventCount()+i);
        }
        page=0;
        for (int i=0;i<entries.size;i++) if (selected(entries.get(i))) { page=i/PAGE;return; }
        if (entries.size!=0) select(entries.first());
    }

    private boolean selected(int index) {
        if (races) return selectedRace==index;
        return index>=player.eventCount()?pickup(index)==special:special==null && player.event(index)==event;
    }

    private boolean travelAvailable() {
        return entries.size!=0 && (races ? world.unlocked(selectedRace) :
                special!=null?special.mapAvailable():event.mapAvailable());
    }

    private int source(int i) {
        if (races) return world.course(i).getInt("sourceId");
        return i>=player.eventCount()?pickup(i).sourceId():player.event(i).sourceId();
    }

    private void focusSelected() {
        if (entries.size==0) return;
        for (int i=0;i<entries.size;i++) {
            int id=entries.get(i);
            if (selected(id)) {
                viewport.focus(cards.u(source(id)),cards.v(source(id)));
                return;
            }
        }
    }

    private int nearestIcon(float px,float py) {
        float r=Math.max(24,mapWidth*128/14280);
        float best=r*r;
        int selected=-1;
        for (int j=0;j<entries.size;j++) {
            int i=entries.get(j);
            JsonValue p=races?world.course(i).require("mapPosition"):null;
            float d=cards.available()?Vector2.dst2(px,py,left+mapWidth*cards.u(source(i)),
                    bottom+mapHeight*(1-cards.v(source(i)))):Vector2.dst2(px,py,x(races?p.getFloat(0):iconX(i)),
                    y(races?p.getFloat(2):iconZ(i)));
            if (d<best) { best=d;selected=j; }
        }
        return selected;
    }

    private void choose(int index) {
        if (index<0 || index>=entries.size) return;
        page=index/PAGE;
        select(entries.get(index));
        if (cards.available()) {
            if (viewport.zoom==0) viewport.change(1);
            focusSelected();
        }
    }

    static boolean canEnter(float squared,float mph,float range,boolean active) {
        return active?squared<=range*range:(squared<range*range && mph<range);
    }

    private void proximity(VehicleState state,float mph) {
        if (teleported && arrived.dst2(state.x,state.z)>16) teleported=false;
        if (teleported) return;
        int best=-1;
        float distance=Float.MAX_VALUE;
        for (int i=0;i<world.size();i++) {
            if (!world.isRace(i) || !world.unlocked(i)) continue;
            JsonValue row=world.course(i),p=row.require("mapPosition");
            float d=cameraView.position.dst2(p.getFloat(0),p.getFloat(1),-p.getFloat(2));
            if (d<distance && canEnter(d,mph,row.getFloat("buttonRange"),nearRace==i)) {
                best=i;
                distance=d;
            }
        }
        nearRace=best;
        if (best>=0) selectedRace=best;
    }

    private static final String[] CLASSES={"S2","S1","A","B","C","D"};
    private String gate(int index) {
        if (!world.accepts(index,carClass))
            return "CLASS "+CLASSES[world.course(index).getInt("performanceClass")]+" REQUIRED";
        return world.eligible(index,carClass)?"START RACE!":"NO TICKETS";
    }

    private void routes(VehicleState state) {
        ui.setColor(cyan);
        if (races && entries.size!=0) {
            JsonValue row=world.course(selectedRace),pt=row.require("route").get(row.getInt("startPoint"));
            for (int i=row.getInt("startPoint");i<row.getInt("finPoint");i++,pt=pt.next) {
                ui.rectLine(x(pt.getFloat(0)),y(pt.getFloat(2)),x(pt.next.getFloat(0)),y(pt.next.getFloat(2)),4);
            }
        } else if (!races && special!=null) {
            if (!special.area()) {
                ui.circle(x(special.finishX()),y(special.finishZ()),6,12);
            }
        } else if (!races) {
            for (int i=event.startIndex();i<event.finishIndex();i++)
                ui.rectLine(x(event.x(i)),y(event.z(i)),x(event.x(i+1)),y(event.z(i+1)),4);
        }
        ui.setColor(Color.WHITE);
        ui.circle(x(state.x),y(state.z),8,24);
        ui.setColor(.022f,.043f,.062f,1);
        ui.rect(width-320,0,320,720);
        if (cards.available()) {
            panel(18,636,64,66);
            panel(18,558,64,66);
            if (viewport.zoom>0) panel(18,480,64,66);
        }
        for (int j=0;j<entries.size;j++) {
            int i=entries.get(j);
            boolean chosen=selected(i);
            JsonValue pos=races ? world.course(i).require("mapPosition") : null;
            float mx=x(races?pos.getFloat(0):iconX(i));
            float my=y(races?pos.getFloat(2):iconZ(i));
            if (!cards.available()) {
                ui.setColor(panel);
                ui.circle(mx,my,chosen?18:13,24);
                ui.setColor(chosen?gold:cyan);
                ui.circle(mx,my,chosen?13:9,24);
            }
            if (j/PAGE!=page) continue;
            float middle=548-(j%PAGE)*PITCH;
            ui.setColor(chosen?.085f:.046f,chosen?.18f:.09f,chosen?.22f:.12f,1);
            ui.rect(width-302,middle-28,284,56);
            if (chosen) { ui.setColor(gold); ui.rect(width-302,middle-28,4,56); }
        }
        ui.setColor(cyan);
        ui.rect(width-(races?302:160),587,142,4);
        ui.setColor(travelAvailable()?cyan:Color.GRAY);
        ui.rect(width-302,30,284,69);
    }

    private void names(float cx) {
        label("CLOSE    X",cx,696,17,Color.WHITE);
        label("RACES",cx-71,633,16,races?cyan:Color.WHITE);
        label("EVENTS",cx+71,633,16,races?Color.WHITE:cyan);
        if (cards.available()) {
            label("+",50,684,30,Color.WHITE);
            label("-",50,606,30,Color.WHITE);
            if (viewport.zoom>0) label("ALL",50,521,14,cyan);
        } else for (int i=0;i<(races?world.size():player.eventCount());i++) {
            if (races?world.unlocked(i):player.eventUnlocked(i)) continue;
            JsonValue pos=races?world.course(i).require("mapPosition"):null;
            float mx=x(races?pos.getFloat(0):iconX(i));
            float my=y(races?pos.getFloat(2):iconZ(i));
            label("?",mx+1,my+6,14,panel);
            label("?",mx,my+7,14,cyan);
        }
        for (int j=page*PAGE;j<entries.size && j<(page+1)*PAGE;j++) {
            int i=entries.get(j);
            String title, detail;
            if (races) {
                JsonValue r=world.course(i);
                title=r.getString("name");
                detail=(r.getBoolean("allClassesUnlocked")?"ALL CLASSES":"CLASS "+CLASSES[r.getInt("performanceClass")])
                        +"    "+Math.round(r.getFloat("totalMetres"))+" m";
                if (world.completed(i)) detail+="    #"+world.bestPlace(i);
            } else if (i>=player.eventCount()) {
                PickupEvent item=pickup(i);
                title=item.name();
                detail=item.bomb()?"AVOID BOMBS":"COLLECT    "+item.itemCount()+" ITEMS";
            } else {
                DriftEvent item=player.event(i);
                title=item.name();
                detail=(item.timed()?"TIME TRIAL":"DRIFT")+"    "+Math.round(item.metres())+" m";
            }
            int middle=548-(j%PAGE)*PITCH;
            label(title,cx,middle+18,Math.min(14,273f/(title.length()*.96f)),selected(i)?gold:Color.WHITE);
            label(detail,cx,middle-4,12,cyan);
        }
        if (entries.size>PAGE) {
            label("<",cx-105,179,21,cyan);
            label((page+1)+" / "+((entries.size+PAGE-1)/PAGE),cx,175,14,Color.WHITE);
            label(">",cx+105,179,21,cyan);
        }
        if (entries.size==0) return;
        String best=races?(world.plays(selectedRace)>0?time(world.bestTime(selectedRace)):"--"):
                special!=null?(special.record()==0?"--":special.bomb()?time(special.record()):Integer.toString((int)special.record())):
                event.playCount()==0?"--":event.timed()?time(event.record()):Integer.toString((int)event.record());
        label("BEST    "+best,cx,137,15,gold);
        label(travelAvailable()?"FAST TRAVEL":(int)event.cooldownSeconds()+" s",cx,74,18,panel);
        if (!races && special==null && event.timed() && entries.size<=3) {
            for (int i=0;i<3;i++) label(MEDALS[i]+"    "+event.targetSeconds(i)+" s",cx,329-i*37,15,i==0?gold:Color.WHITE);
        }
    }

    private void landmarks() {
        if (cameraView==null || active() || player.lowFuel()) return;
        for (int i=0;i<world.size();i++) {
            if (!world.isRace(i) || !world.unlocked(i) || i==nearRace) continue;
            JsonValue row=world.course(i),p=row.require("mapPosition"),offset=row.require("promptOffset");
            projected.set(p.getFloat(0),p.getFloat(1),-p.getFloat(2));
            float d=cameraView.position.dst(projected);
            if (d>row.getFloat("loadRange")) continue;
            projected.add(offset.getFloat(0),offset.getFloat(1),-offset.getFloat(2));
            if (!cameraView.frustum.pointInFrustum(projected)) continue;
            cameraView.project(projected,0,0,width,720);
            if (projected.y>594 || projected.y<134) continue;
            label("RACE",projected.x+1,projected.y-1,15,panel);
            label("RACE",projected.x,projected.y,15,cyan);
            label(Math.round(d)+" m",projected.x,projected.y-22,13,Color.WHITE);
        }
    }

    private boolean regionControl(float px,float py) {
        return px>=14 && px<=209 && ((alps.available() && py>=18 && py<84)
                || (riviera.available() && py>=84 && py<=150));
    }

    private Sheet location(float x,float z) {
        return Sheet.at(x,z,alps.available(),riviera.available());
    }

    private void sheet(Sheet sheet,float px,float pz) {
        atlas=sheet==Sheet.ALPS ? alps : sheet==Sheet.RIVIERA ? riviera : null;
        credits=false;
        viewport.sheet=sheet;
        viewport.zoom=0;
        if (atlas!=null && location(px,pz)!=sheet) selectSite(atlas.selected);
        else viewport.focus(sheet.u(px),sheet.v(pz));
        cancelTouch();
    }

    private void mapTap(float px,float py) {
        if (atlas==null) {
            choose(nearestIcon(px,py));
            return;
        }
        for (int j=0;j<atlas.sites.length;j++) {
            float[] p=atlas.sites[j].pose;
            if (Vector2.dst2(px,py,x(p[0]),y(p[2]))<32*32) {
                selectSite(j);
                return;
            }
        }
    }

    private void selectSite(int j) {
        atlas.selected=j;
        float[] p=atlas.sites[j].pose;
        viewport.focus(viewport.sheet.u(p[0]),viewport.sheet.v(p[2]));
    }

    public float[] regionArrival() {
        return atlas.sites[atlas.selected].pose.clone();
    }

    private void regionShapes(VehicleState car) {
        for (int j=0;j<atlas.sites.length;j++) {
            float[] p=atlas.sites[j].pose;
            float mx=x(p[0]),my=y(p[2]);
            ui.setColor(panel);
            ui.circle(mx,my,21,24);
            if (waypoint.active && waypoint.x==p[0] && waypoint.z==p[2]) {
                ui.setColor(pink);
                ui.circle(mx,my,24,32);
                ui.setColor(panel);
                ui.circle(mx,my,20,32);
            }
            ui.setColor(atlas.selected==j?gold:cyan);
            ui.circle(mx,my,16,24);
        }
        if (location(car.x,car.z)==viewport.sheet) {
            float mx=x(car.x),my=y(car.z);
            ui.setColor(panel);
            ui.circle(mx,my,10,20);
            ui.setColor(Color.WHITE);
            ui.circle(mx,my,7,20);
        }
        panel(width-320,0,320,720);
        panel(18,636,64,66);
        panel(18,558,64,66);
        if (viewport.zoom>0) panel(18,480,64,66);
        for (int i=0;i<atlas.sites.length;i++) {
            boolean chosen=i==atlas.selected;
            float h=553-i*53;
            ui.setColor(chosen?.075f:.045f,chosen?.19f:.09f,chosen?.24f:.125f,1);
            ui.rect(width-302,h-24,284,48);
            if (chosen) { ui.setColor(gold); ui.rect(width-302,h-24,4,48); }
        }
        ui.setColor(.06f,.16f,.2f,1);
        ui.rect(width-302,140,284,56);
        ui.setColor(cyan);
        ui.rect(width-302,66,284,62);
    }

    private void regionNames(float cx) {
        label("CLOSE    X",cx,696,17,Color.WHITE);
        label(viewport.sheet.title,cx,638,22,cyan);
        label("FREE ROAM",cx,601,13,Color.LIGHT_GRAY);
        label("+",50,684,30,Color.WHITE);
        label("-",50,606,30,Color.WHITE);
        if (viewport.zoom>0) label("ALL",50,521,14,cyan);
        for (int j=0;j<atlas.sites.length;j++) {
            RegionalAtlas.Site site=atlas.sites[j];
            float y=553-j*53;
            label((j+1)+"   "+site.title,cx,y+17,16,atlas.selected==j?gold:Color.WHITE);
            label(site.detail,cx,y-5,12,Color.LIGHT_GRAY);
        }
        label(sprint.active()?"CANCEL SPRINT":atlas==alps?"ALPINE SPRINT":"GET DIRECTIONS",cx,176,16,gold);
        label("FAST TRAVEL",cx,106,18,panel);
        if (atlas==alps) label("MAP CREDITS",cx,38,13,cyan);
    }

    private void regionButton() {
        if (!alps.available() && !riviera.available()) return;
        batch.end();
        ui.begin(ShapeRenderer.ShapeType.Filled);
        if (alps.available()) {
            panel(18,22,186,55);
            ui.setColor(cyan);
            ui.rect(18,22,4,55);
            ui.triangle(34,40,48,60,62,40);
            ui.triangle(48,40,61,55,73,40);
        }
        if (riviera.available()) {
            panel(18,88,186,55);
            ui.setColor(gold);
            ui.rect(18,88,4,55);
            ui.arc(52,114,12,0,180,18);
            ui.rect(34,109,36,3);
            ui.rect(40,103,24,3);
        }
        if (credits) panel((width-320)*.5f-400,122,800,476);
        ui.end();
        batch.begin();
        if (alps.available()) label(atlas==alps?"WORLD MAP":"ALPS",137,57,atlas==alps?13:17,Color.WHITE);
        if (riviera.available()) label(atlas==riviera?"WORLD MAP":"RIVIERA",135,123,atlas==riviera?13:16,Color.WHITE);
        if (atlas==alps) {
            label("(c) OpenStreetMap contributors   /   ODbL   /   openstreetmap.org/copyright",
                    (width-320+194)*.5f,25,Math.min(11,(width-540)/55),Color.LIGHT_GRAY);
        }
        if (!credits) return;
        float cx=(width-320)*.5f;
        label("GEOGRAPHIC SOURCES",cx,552,22,cyan);
        String[] lines={
            "Original-scale road sections linked by authored mountain roads.",
            "Federal Office of Topography swisstopo",
            "swissALTI3D  /  swissSURFACE3D  /  swissTLM3D  /  swissBUILDINGS3D",
            "Regione Lombardia   /   DTM 5 m and DBGT Livigno   /   CC BY 4.0",
            "Provincia Autonoma di Bolzano   /   DTM 2.5 m and SS38   /   CC0",
            "Tarquini S., I. Isola, M. Favalli, A. Battistini, G. Dotta (2023). TINITALY,",
            "a digital elevation model of Italy with a 10 meters cell size (Version 1.1).",
            "Istituto Nazionale di Geofisica e Vulcanologia (INGV). doi.org/10.13127/tinitaly/1.1",
            "creativecommons.org/licenses/by/4.0/   /   Adapted terrain, geometry and scenery",
            "(c) OpenStreetMap contributors   /   openstreetmap.org/copyright",
            "ODbL 1.0 database in APK assets/alpine/italy-osm.json"
        };
        for (int i=0;i<lines.length;i++) label(lines[i],cx,503-28*i,Math.min(14,(width-345)/58),Color.WHITE);
        label("TAP TO RETURN",cx,169,14,cyan);
    }

    public void sprintStep(VehicleState car) { if (sprint.active()) sprint.step(car); }
    public void cancelSprint() { sprint.cancel(); }

    private boolean mapAvailable() { return !active() && !resultReady() && !player.lowFuel(); }

    static boolean mapHit(boolean showMinimap,MinimapProjection dial,float px,float py,float width) {
        return showMinimap ? dial.hit(px,py,width) : px>width-151 && py>644;
    }

    public Action input(VehicleState state, boolean showMinimap, boolean mirror,
                        PerspectiveCamera eye,float mph,int performanceClass) {
        cameraView=eye;
        carClass=performanceClass;
        if (Gdx.input.isKeyJustPressed(com.badlogic.gdx.Input.Keys.BACK)) {
            if (open && credits) { credits=false; return Action.NONE; }
            if (open) { open=false; cancelTouch(); return Action.CLOSE; }
            if (resultReady()) return Action.DISMISS;
        }
        if (!open && mapAvailable()) {
            proximity(state,mph);
            if (!nearby(state)) {
                for (PickupEvent item:player.pickups()) if (item.nearby(state)) { special=item; break; }
                if (!nearby(state)) for (int i=0;i<player.eventCount();i++) {
                    if (player.eventUnlocked(i) && player.event(i).nearby(state)) { select(i); break; }
                }
            }
        }
        if (open) {
            long now=System.nanoTime();
            if (gesture.hold(now)) waypoint.active=false;
            if (gesture.singleTap(now,false)) mapTap(gesture.x,gesture.y);
            if (!controlReleased) return Action.NONE;
            controlReleased=false;
        } else if (!Gdx.input.justTouched()) return Action.NONE;
        layout(showMinimap,mirror);
        float px=tapX,py=tapY;
        if (open) {
            if (credits) { credits=false; return Action.NONE; }
            if (regionControl(px,py)) {
                Sheet next=py<84 ? Sheet.ALPS : Sheet.RIVIERA;
                sheet(viewport.sheet==next ? Sheet.WORLD : next,state.x,state.z);
                return Action.NONE;
            }
            if (zoomControl(px,py)) {
                if (py>=632) viewport.change(1);
                else if (py>=558) viewport.change(-1);
                else viewport.zoom=0;
                return Action.NONE;
            }
            if (px>width-320 && py>=652) { open=false; return Action.CLOSE; }
            if (atlas!=null) {
                if (px<width-320) return Action.NONE;
                if (py<60) credits=atlas==alps;
                else if (py>=66 && py<=128) {
                    open=false;
                    sprint.cancel();
                    return Action.REGION;
                } else if (py>=140 && py<=196) {
                    if (sprint.active()) sprint.cancel();
                    else if (atlas==riviera) {
                        float[] p=atlas.sites[atlas.selected].pose;
                        waypointSheet=viewport.sheet;
                        waypoint.x=p[0];
                        waypoint.z=p[2];
                        waypoint.active=true;
                    } else {
                        open=false;
                        sprint.begin();
                        return Action.SPRINT;
                    }
                } else if (py>=209 && py<580) selectSite(Math.min(atlas.sites.length-1,(int)((580-py)/53)));
                return Action.NONE;
            }
            if (px>width-320 && py>=586) {
                list(px<width-160);
                if (cards.available()) focusSelected();
                return Action.NONE;
            }
            if (px>=width-302 && px<width-18 && py>30 && py<99 && travelAvailable()) {
                open=false;
                teleported=false;
                return races?Action.TRAVEL_RACE:Action.TRAVEL;
            }
            if (px>width-320 && py>=145 && py<190) {
                page=MathUtils.clamp(page+(px<width-160?-1:1),0,Math.max(0,(entries.size-1)/PAGE));
                if (entries.size!=0) select(entries.get(page*PAGE));
                if (cards.available()) focusSelected();
                return Action.NONE;
            }
            if (py>=190 && py<580) choose(page*PAGE+(int)((580-py)/PITCH));
            return Action.NONE;
        }
        if (resultReady()) {
            if (Math.abs(px-width*.5)<150 && py>180 && py<250) return Action.DISMISS;
            return Action.NONE;
        }
        if (mapAvailable() && mapHit(showMinimap,minimap.view,px,py,width)) {
            open=true;
            cancelTouch();
            sheet(sprint.active()?Sheet.ALPS:location(state.x,state.z),state.x,state.z);
            world.mapOpened();
            list(world.size()!=0 && !nearby(state));
            return Action.MAP;
        }
        if (nearRace>=0 && !active() && banner.hit(px,py)) {
            if (!world.eligible(nearRace,carClass)) return Action.NONE;
            selectedRace=nearRace;
            return Action.START_RACE;
        }
        if (banner.hit(px,py) && (special==null?event.startable(state):special.nearby(state)))
            return Action.ENTER;
        return Action.NONE;
    }

    private void label(CharSequence s,float px,float py,float size,Color color) {
        font.getData().setScale(size/font.getCapHeight());
        font.setColor(color);
        font.draw(batch,s,px,py,0,Align.center,false);
        font.getData().setScale(1);
    }

    private void panel(float x,float y,float w,float h) {
        ui.setColor(panel);
        ui.rect(x,y,w,h);
    }

    private Texture marker(String file) {
        Texture icon=new Texture(Gdx.files.internal("local/radar/"+file+".png"),true);
        icon.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
        return icon;
    }

    // The map is informational. Only the roadside trigger can post a speed.
    private void cameras() {
        if (cameras==null) return;
        if (camera==null) {
            camera=marker("camera");
            ring=PackTexture.open("local/circuits/images/f682c325e1e20b356b6b.png");
            ring.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
            star=marker("star");
        }
        for (int i=0;i<cameras.size();i++) {
            SpeedCameras.Camera sensor=cameras.camera(i);
            float mx=x(sensor.mapX), my=y(sensor.mapZ);
            if (sensor.locked) {
                label("?",mx+1,my+6,14,panel);
                label("?",mx,my+7,14,Color.WHITE);
                continue;
            }
            batch.setColor(1,.945f,.212f,1);
            batch.draw(ring,mx-16,my-16,32,32);
            batch.setColor(Color.WHITE);
            batch.draw(camera,mx-7,my-4,14,11.4f);
            for (int j=0;j<3;j++) {
                batch.setColor(1,1,1,j<sensor.stars()?1:.25f);
                batch.draw(star,mx-9+6*j,my-10,6,6);
            }
            batch.setColor(Color.WHITE);
            label(sensor.bestMph()==0?"NEW!":sensor.bestMph()+" MPH",mx,my+28,9,Color.WHITE);
        }
    }

    private void target(float x,float y,float r) {
        ui.setColor(panel);
        ui.circle(x,y,r,32);
        ui.setColor(Color.WHITE);
        ui.circle(x,y,r*.84f,32);
        ui.setColor(pink);
        ui.circle(x,y,r*.74f,32);
        ui.setColor(panel);
        ui.circle(x,y,r*.5f,24);
        ui.setColor(Color.WHITE);
        ui.circle(x,y,r*.23f,16);
    }

    private void pill(float x,float y,float halfWidth,float radius) {
        ui.setColor(panel);
        ui.rect(x-halfWidth,y-radius,halfWidth*2,radius*2);
        ui.arc(x-halfWidth,y,radius,90,180,16);
        ui.arc(x+halfWidth,y,radius,-90,180,16);
    }

    /** Draw only the visible portion of the same route as the dial. Skip subpixel
     * stations on the overview, resetting the pen every time we leave the sheet. */
    private void directions() {
        StreetMap.Point[] path=minimap.guide.preview();
        if (path==null || path.length<2 || !waypoint.active || sprint.active()) return;
        ui.setColor(pink);
        float lastX=0,lastY=0;
        boolean drawing=false;
        for (StreetMap.Point p:path) {
            float px=x(p.x),py=y(p.z);
            if (px< -12 || px>width-308 || py< -12 || py>732 ||
                    (atlas==riviera ? !p.regional() : location(p.x,p.z)!=viewport.sheet)) {
                drawing=false;
                continue;
            }
            if (drawing) {
                if (Vector2.dst2(lastX,lastY,px,py)<4 && p!=path[path.length-1]) continue;
                ui.rectLine(lastX,lastY,px,py,4);
            }
            lastX=px;
            lastY=py;
            drawing=true;
        }
    }

    private boolean pinnedSite() {
        if (atlas!=null) for (RegionalAtlas.Site site:atlas.sites)
            if (waypoint.x==site.pose[0] && waypoint.z==site.pose[2]) return true;
        return false;
    }

    // Draw over the event cards without letting a pin cross into the list.
    private void waypointOverlay(VehicleState state,boolean metric) {
        float cx=(width-320)*.5f,wx=x(waypoint.x),wy=y(waypoint.z);
        float cy=waypoint.active && wy>650 && Math.abs(wx-cx)<250 ? 24 : 696;
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        ui.begin(ShapeRenderer.ShapeType.Filled);
        // The entrance roads span two sheets. Keep a manually placed pin on
        // the sheet that received it, even on the other side of a boundary.
        if (waypoint.active && !pinnedSite()
                && (viewport.sheet==waypointSheet || viewport.sheet==location(waypoint.x,waypoint.z))
                && wx>=0 && wx<=width-320 && wy>=0 && wy<=720)
            target(wx,wy,19);
        pill(cx,cy,waypoint.active?211:147,17);
        target(cx-(waypoint.active?205:140),cy,11);
        ui.end();
        batch.begin();
        if (waypoint.active) {
            label(waypoint.distance(state.x,state.z,metric),cx-153,cy+6,13,pink);
            label("DOUBLE TAP TO MOVE    /    HOLD TO CLEAR",cx+54,cy+5,11,Color.WHITE);
        } else label("DOUBLE TAP TO SET WAYPOINT",cx+15,cy+6,12,Color.WHITE);
    }

    public void draw(VehicleState state, boolean showMinimap, boolean mirror,boolean metric) {
        layout(showMinimap,mirror);
        projection.setToOrtho2D(0,0,width,720);
        batch.setProjectionMatrix(projection);
        ui.setProjectionMatrix(projection);
        boolean dial=showMinimap && !open && !resultReady() && !player.lowFuel();
        // Start directions as soon as a pin is dropped, even with the full map still open.
        MapWaypoint target=sprint.active()?sprint.guidance():waypoint;
        minimap.guide.update(state,target,(open || showMinimap) && !active() && !resultReady());
        if (dial)
            minimap.draw(batch,state,player,width,target);
        MinimapProjection view=minimap.view;
        boolean distance=dial && !sprint.active() && waypoint.active && view.scale>0;
        float dx=view.x+95*view.scale,dy=view.y-80*view.scale;
        if (open) {
            if (atlas==null && map==null) {
                map=PackTexture.open("local/map/world.png");
                map.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
            }
            ScreenUtils.clear(.029f,.066f,.103f,1);
            batch.begin();
            batch.draw(atlas!=null?atlas.image():map,left,bottom,mapWidth,mapHeight);
            if (atlas==null) cameras();
            batch.end();
        }
        float center=width*.5f, sidebar=width-160;
        boolean near=nearRace>=0 || nearby(state);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        ui.begin(ShapeRenderer.ShapeType.Filled);
        if (open) {
            directions();
            if (atlas!=null) regionShapes(state); else routes(state);
        } else if (resultReady()) {
            panel(center-315,145,630,430);
            ui.setColor(cyan);
            ui.rect(center-150,180,300,70);
        } else {
            if (distance) {
                pill(dx,dy,34*view.scale,14*view.scale);
                target(dx-31*view.scale,dy,9*view.scale);
            }
            if (!showMinimap && mapAvailable()) panel(width-151,653,151,67);
            if (near || active()) panel(banner.x,banner.top-banner.h,banner.w,banner.h);
        }
        ui.end();
        batch.begin();
        if (open) {
            batch.flush();
            Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
            Gdx.gl.glScissor(0,0,Math.round(Gdx.graphics.getBackBufferWidth()*(width-320)/width),
                    Gdx.graphics.getBackBufferHeight());
            if (atlas!=null) {
                for (int j=0;j<atlas.sites.length;j++) {
                    float[] p=atlas.sites[j].pose;
                    label(Integer.toString(j+1),x(p[0]),y(p[2])+7,14,panel);
                }
            } else if (cards.available()) {
                int selectedId=entries.size==0?-1:races?source(selectedRace):
                        special!=null?special.sourceId():event.sourceId();
                cards.draw(batch,font,races,left,bottom,mapWidth,selectedId,viewport.zoom>0);
            }
            batch.end();
            waypointOverlay(state,metric);
            batch.flush();
            Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
            if (atlas!=null) regionNames(sidebar); else names(sidebar);
            regionButton();
        } else if (resultReady()) {
            String score=special!=null?
                    (special.bomb()?time(special.elapsed()):"COLLECTED   "+special.collected()):
                    (event.timed()?time(event.elapsed()):"DRIFT SCORE   "+(int)event.score());
            int medal=special!=null?special.medal():event.medal();
            int credits=special!=null?special.creditsWon():event.creditsWon();
            int xp=special!=null?special.xpWon():event.xpWon();
            label(special!=null?special.name():event.name(),center,525,25,cyan);
            label(score,center,456,30,Color.WHITE);
            label(special!=null && special.failed()?"FAILED":MEDALS[medal],center,405,16,cyan);
            label("+"+credits+" CR      +"+xp+" XP",center,366,23,gold);
            label("CONTINUE",center,228,20,panel);
        } else {
            if (distance) label(waypoint.distance(state.x,state.z,metric),dx+10*view.scale,
                    dy+6*view.scale,12*view.scale,Color.WHITE);
            landmarks();
            if (!showMinimap && mapAvailable()) label("MAP",width-75,698,19,cyan);
            if (near || active()) {
                float mid=banner.x+banner.w/2;
                boolean race=nearRace>=0 && !active();
                label(race?world.course(nearRace).getString("name"):special!=null?special.name():event.name(),mid,banner.top-banner.h*.19f,mirror?18:20,Color.WHITE);
                String line;
                if (race) line=gate(nearRace);
                else if (special!=null) {
                    if (!special.active()) line=special.bomb()?"START BOMB ZONE":"START COLLECT";
                    else line=(special.bomb()?"AVOID BOMBS":special.collected()+" / "+special.itemCount())+"    "+time(special.remaining());
                } else if (event.active()) {
                    if (event.recoverySeconds()>0) line="RETURN TO COURSE   "+(int)Math.ceil(event.recoverySeconds());
                    else if (event.timed()) line="LAP "+event.lap()+"/"+event.laps()+"      "+time(event.elapsed());
                    else line="SCORE   "+(int)event.score();
                } else if (!event.eligibleCar()) line="DRIFT CAR REQUIRED";
                else if (player.tickets()<event.ticketCost()) line="NO TICKETS";
                else line=event.timed()?"START TIME TRIAL":"START   /   1 TICKET";
                label(line,mid,banner.top-banner.h*.61f,mirror?19:21,cyan);
            }
        }
        batch.end();
        if (!open && sprint.active()) sprint.draw(batch,font,ui,width,mirror,metric);
    }

    @Override public void dispose() {
        alps.dispose();
        riviera.dispose();
        minimap.dispose();
        cards.dispose();
        if (map!=null) map.dispose();
        if (camera!=null) camera.dispose();
        if (star!=null) star.dispose();
        if (ring!=null) ring.dispose();
        font.dispose();
        batch.dispose();
        ui.dispose();
    }
}
