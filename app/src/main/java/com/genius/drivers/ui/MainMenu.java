package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.progression.DailyRewards;
import com.genius.drivers.progression.PlayerProgress;

/** Hangar, scene selector and the offline portions of the account panels. */
public final class MainMenu implements Disposable {
    public enum Action { NONE, WORLD, GARAGE, COURSE, OPTIONS }
    private enum Page { HOME, TRACKS, EVENTS, STORE, CREDITS, DAILY }
    private final MenuCanvas ui=new MenuCanvas();
    private final HomeCamera orbit=new HomeCamera();
    private final PlayerProgress player;
    private final DailyRewards rewards;
    private final JsonValue tracks, events;
    private final String title;
    private final String[] names, credits;
    private final String[] itemImages=new String[8];
    private final String[] trackImages=new String[3];
    private final String[] productImages=new String[8];
    private static final String[] PHOTOS={"world","tracks","events","shop","garage","credits","daily"};
    private static final String[] PRODUCTS={"50,000CR","100,000CR","250,000CR","500,000CR",
            "50 GOLD","200 GOLD","INFINITE FUEL","30 DAYS FUEL"};
    private Page page=Page.HOME;
    private float time,scroll,storeOffset,noticeTime,downX,downY,offset;
    private boolean held,dragged,allowOrbit;
    private String notice;
    private JsonValue selected;

    public MainMenu(PlayerProgress player,Preferences prefs) {
        this.player=player;
        rewards=new DailyRewards(prefs);
        JsonReader reader=new JsonReader();
        JsonValue data=reader.parse(Gdx.files.internal("local/rewards/menu.json"));
        tracks=data.require("tracks");
        events=data.require("events");
        JsonValue labels=reader.parse(Gdx.files.internal("local/type/labels.json"));
        title=labels.getString("title");
        names=labels.require("cards").asStringArray();
        credits=labels.require("credits").asStringArray();
        for (int i=0;i<events.size;i++) itemImages[i]="event"+i;
        for (int i=0;i<tracks.size;i++) trackImages[i]="track"+i;
        for (int i=0;i<PRODUCTS.length;i++) productImages[i]="shop"+i;
    }

    public void enter() {
        orbit.reset();
        scroll=0;
        rewards.refresh();
        open(Page.HOME);
    }

    public void camera(PerspectiveCamera camera,VehicleState car,float length,float delta) {
        orbit.update(camera,car,length,delta,allowOrbit && page==Page.HOME);
    }

    public boolean showsCar() { return page==Page.HOME || courses()!=null; }
    public JsonValue selected() { return selected; }
    private JsonValue courses() { return page==Page.TRACKS ? tracks : page==Page.EVENTS ? events : null; }

    public void back() { open(Page.HOME); }

    private void open(Page next) {
        page=next;
        time=storeOffset=noticeTime=0;
        held=dragged=allowOrbit=false;
        notice=null;
    }

    public void message(String text) {
        notice=text;
        noticeTime=3;
    }

    public Action input(float dt) {
        time+=dt;
        noticeTime-=dt;
        float unit=2400f/Gdx.graphics.getWidth();
        float x=Gdx.input.getX()*unit,y=Gdx.input.getY()*unit,h=Gdx.graphics.getHeight()*unit;
        JsonValue list=courses();
        int count=list==null?0:list.size;
        if (Gdx.input.justTouched()) {
            held=true;
            dragged=false;
            downX=x;
            downY=y;
            offset=page==Page.STORE?storeOffset:scroll;
            allowOrbit=page==Page.HOME && MenuLayout.hit(x,y,h,scroll,count)==MenuLayout.NONE;
        }
        if (!held) return Action.NONE;
        if (Math.abs(x-downX)>18 || Math.abs(y-downY)>18) dragged=true;
        if (dragged && !allowOrbit) {
            if (page==Page.STORE)
                storeOffset=MathUtils.clamp(offset+(downX-x)*2340/2400,0,1620);
            else if (downX<688 && showsCar())
                scroll=MathUtils.clamp(offset+downY-y,0,MenuLayout.scrollLimit(h));
        }
        if (Gdx.input.isTouched(0)) return Action.NONE;
        held=false;
        if (dragged || allowOrbit) return Action.NONE;
        if (!showsCar()) {
            if (x>2140 && y<(page==Page.DAILY?270:185)) back();
            else if (page==Page.STORE && (Math.abs(y-h/2)<385 || (x<380 && y>h/2+385)))
                message("UNAVAILABLE OFFLINE");
            return Action.NONE;
        }
        if (list!=null) {
            int index=MenuLayout.item(x,y,h,count);
            if (index!=MenuLayout.NONE) {
                selected=list.get(index);
                String denial=MenuLayout.denial(player.level(),selected.getInt("level"),
                        player.tickets(),selected.getInt("tickets"),player.gold(),selected.getInt("goldFallback"));
                if (denial==null) return Action.COURSE;
                message(denial);
                return Action.NONE;
            }
        }
        switch(MenuLayout.hit(x,y,h,scroll,count)) {
            case MenuLayout.CLOSE: back(); break;
            case 0: return Action.WORLD;
            case 1: open(Page.TRACKS); break;
            case 2: open(Page.EVENTS); break;
            case 3: open(Page.STORE); break;
            case 4: return Action.GARAGE;
            case 5: open(Page.CREDITS); break;
            case MenuLayout.OPTIONS: return Action.OPTIONS;
            case MenuLayout.DAILY: rewards.refresh(); open(Page.DAILY); break;
            default: break;
        }
        return Action.NONE;
    }

    public void draw() {
        float h=2400f*Gdx.graphics.getHeight()/Gdx.graphics.getWidth();
        if (page==Page.STORE || page==Page.DAILY) {
            float width=2340;
            ui.begin(width,h*width/2400);
            if (page==Page.DAILY) daily(h*width/2400);
            else store(h*width/2400);
        } else {
            ui.begin(2400,h);
            if (page==Page.CREDITS) credits(h);
            else {
                scroll=Math.min(scroll,MenuLayout.scrollLimit(h));
                Gdx.gl.glEnable(com.badlogic.gdx.graphics.GL20.GL_SCISSOR_TEST);
                Gdx.gl.glScissor(0,0,Gdx.graphics.getWidth(),
                        Math.max(0,Gdx.graphics.getHeight()-Math.round(96*Gdx.graphics.getWidth()/2400f)));
                for (int i=0;i<6;i++) {
                    float y=96+i*204-scroll;
                    if (y+192>96 && y<h) card(i,-32,y);
                }
                ui.end();
                Gdx.gl.glDisable(com.badlogic.gdx.graphics.GL20.GL_SCISSOR_TEST);
                ui.begin(2400,h);
                card(6,1680,132);
                header();
                if (courses()!=null) selector(h);
            }
        }
        ui.end();
    }

    private void card(int i,float x,float y) {
        boolean daily=i==6;
        ui.photo(PHOTOS[i],x,y,720,192,daily?.94f:.88f,62,daily?.34f:.537f,0);
        ui.text("heading",names[i],x+(daily?168:211),y+31,54,false,.86f);
    }

    private void header() {
        ui.shade(0,34,2400,50,.94f);
        ui.fill(531,34,320,50,.87f,.405f,.57f,1);
        ui.image("ticket",878,43,64,32,1,.94f);
        ui.image("gold",1025,41,48,36.4f,1,.94f);
        ui.text("heading",title,279.45f,59,54,true,.86f,1,1,1,1.17647f);
        ui.text("title","CR: "+player.credits(),535,59,36,false,.86f);
        ui.text("title",Integer.toString(player.tickets()),965,59,36,false,.86f);
        ui.text("title",Integer.toString(player.gold()),1105,59,36,false,.86f);
        if (page==Page.HOME) {
            ui.fill(1640,34,292,50,.025f,.37f,.48f,.93f);
            ui.text("title","OPTIONS",1786,59,34,true,.98f);
        }
        level(2011,57);
    }

    private void level(float x,float y) {
        ui.text("title","LV: "+player.level()+" XP: "+player.xp(),x,y,38,false,.85f);
        ui.text("title",player.xp()+" / "+player.nextLevelXp(),x,y+27,20,false,.85f);
    }

    private void selector(float h) {
        float left=MenuLayout.PANEL_X,top=MenuLayout.panelY(h);
        ui.panel(left,top,1600,970,.86f);
        ui.image("close",left+1488,top+16,96,96,1,.88f);
        int i=0;
        for (JsonValue item:courses()) {
            float x=left+36+(i%4)*352,y=top+33+(i/4)*288;
            ui.photo(page==Page.TRACKS?trackImages[i]:itemImages[i],x,y,320,256,1,44,.537f,46);
            if (item.getInt("tickets")!=0) ui.image("ticket",x,y+212,64,32,1,.9f);
            ui.text("label",item.getString("title"),x+160,y+22,40,true,.86f);
            ui.text("label","LV:"+item.getInt("level"),x+160,y+229,32,true,.94f);
            ui.text("label",item.getInt("rewardType")==3?"XP":"CR",x+288,y+229,32,true,.94f);
            i++;
        }
        if (noticeTime>0) ui.text("title",notice,left+800,top+824,42,true,.84f*Math.min(1,noticeTime*2));
    }

    private void credits(float h) {
        ui.shade(0,0,2400,h,1);
        float y=0;
        ui.image("creditsBackground",-556.7f,y-270,3513.4f,1620,.388f,1);
        ui.shade(0,y+1080,2400,h,1);
        ui.shade(0,0,2400,98,.68f);
        ui.text("italic",names[5],1216,49,72,true,.92f);
        ui.text("heavy",credits[0],1200,242,64,true,.92f);
        ui.text("heavy",credits[1],1200,330,64,true,.92f);
        for (int i=2;i<credits.length;i++) ui.text("title",credits[i],1200,525+(i-2)*68,50,true,.92f,1,1,1,.965f);
        level(2011,57);
        ui.image("x",2300,34,48,48,1,.52f);
        card(6,1680,132);
    }

    private void background(float h,boolean shop) {
        float w=shop?4744:4680;
        ui.image("dailyBackground",1170-w/2,h/2+192-w*118/512,w,w*236/512,1,1);
    }

    private void daily(float h) {
        background(h,false);
        float top=h*.1f;
        ui.shade(30,top,2280,h*.8f,.42f);
        ui.shade(30,top,2280,93,.37f);
        ui.shade(1960,38,380,52,.68f);
        level(1960,57);
        ui.text("title",names[6],1170,top+46,42,true,.94f);
        ui.image("x",2214,top+22,48,48,1,.9f);
        money(30,top,false);
        for (int i=0;i<rewards.size();i++) {
            float x=206+389*i,y=h/2-139,dy=rewards.gold(i)>0?50.25f:0;
            // The original group is composited in linear space.
            ui.opacity=(float)Math.pow(rewards.alpha(),1/2.4);
            ui.image("reward",x,y,384,384,132/255f,1);
            ui.image("play",x+36,y+138.28f+dy,144,107.44f,1,1);
            ui.image("coins",x+200.28f,y+131.25f+dy,148.5f,133.5f,1,1);
            ui.text("italic","REWARD"+(i+1),x+171,y+50,64,true,1);
            if (dy>0) {
                ui.image("gold",x+36,y+75,144,109,1,1);
                ui.text("italic","x"+rewards.gold(i),x+256,y+136,42,true,1,1,.84f,.25f);
            }
            ui.text("italic",Integer.toString(rewards.credits(i)),x+192,y+350,42,true,1,1,.84f,.25f);
        }
        ui.opacity=1;
        float a=.55f+.45f*MathUtils.cos(time*MathUtils.PI);
        String msg=rewards.message();
        int split=msg.indexOf(" YOUR");
        ui.text("title",split<0?msg:msg.substring(0,split),1170,h/2+282,42,true,a);
        if (split>0) ui.text("title",msg.substring(split+1),1170,h/2+338,42,true,a);
    }

    private void money(float x,float y,boolean store) {
        ui.fill(x,y,432,46,store?.84f:.07f,store?.33f:.37f,store?.56f:.58f,.84f);
        ui.shade(x,y+46,432,47,.55f);
        ui.text("wide","CR "+player.credits(),x+(store?108:56),y+23,42,false,.85f);
        ui.image("gold",x+(store?96:56),y+52,60,43,1,1);
        ui.text("wide",Integer.toString(player.gold()),x+(store?252:144),y+71,42,false,.88f);
    }

    private void store(float height) {
        background(height,true);
        ui.image("scanlines",-117,height/2-900,2574,1800,1,.5f);
        ui.shade(0,120,2340,60,.64f);
        money(0,76,true);
        ui.text("title","CREDITS. GOLD. FUEL.",1170,150,42,true,.94f);
        ui.image("home",2236,69,78,68,1,.64f);
        float y=height/2-370;
        for(int i=0;i<PRODUCTS.length;i++) {
            float x=8+i*465-storeOffset;
            if (x>2340 || x+600<0) continue;
            ui.image(productImages[i],x,y,600,720,1,1);
            ui.text("heading",PRODUCTS[i],x+210.8f,y+112.6f,54,false,.98f);
            ui.text("label","\u00a3\u00a3\u00a3",x+273,y+646,30,true,.96f,1,.84f,.2f);
        }
        ui.shade(0,height/2+392,2340,72,.5f);
        ui.text("heading","RESTORE",86,height/2+423,54,false,.6f);
        ui.shade(0,height/2+472,2340,42,.54f);
        ui.text("label",noticeTime>0 ? notice : "PURCHASES UNAVAILABLE OFFLINE",1170,height/2+492,32,true,.94f);
    }

    @Override public void dispose() { ui.dispose(); }
}
