package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.vehicles.PaintShop;
import com.genius.drivers.vehicles.UpgradeShop;
import com.genius.drivers.audio.MenuMusic;
import com.genius.drivers.simulation.ActiveWing;
import com.genius.drivers.simulation.HuayraAero;
import com.genius.drivers.simulation.LaFerrariAero;
import com.genius.drivers.progression.PlayerProgress;

import java.util.Locale;

import static com.genius.drivers.ui.GarageLayout.*;

public final class Garage implements Disposable {
    public enum Action { NONE, PREVIOUS, NEXT, SELECT, BUY, HOME }
    private static final String[] LABELS={"COST:","BHP:","0-60:","WEIGHT:","DRIVETRAIN:","CLASS:","CLASS UPGRADED:"};
    private static final String[] PARTS={"ENGINE","BRAKES","SUSPENSION","WEIGHT REDUCTION","WHEELS","UNDERGLOW","PAINT","METALLIC PAINT"};
    private static final String[] ENGINE={"TURBO","FLYWHEEL","INTAKE","FUEL SYSTEM","IGNITION","EXHAUST","VALVES","CAMSHAFT","INTERCOOLER","DISPLACEMENT"};
    private final UpgradeShop parts;
    private int category;
    private boolean engine,changed;
    private static final String[] WING_LABEL={"WING  AUTO","WING  UP","AIRBRAKE"};
    private static final String[] FLAP_LABEL={"AERO  AUTO","FLAPS  UP","AIRBRAKE"};
    private static final String[] SPOILER_LABEL={"AERO  AUTO","HALF  LIFT","FULL  LIFT"};
    private int wingStage;
    public int wingStage() { return wingStage; }

    private boolean wingControl(String id) {
        return (ActiveWing.supports(id) || HuayraAero.ID.equals(id) || LaFerrariAero.ID.equals(id)) && !upgrades && !paint.open && category==0 && !confirm
                && visit.panel()==FirstVisit.Panel.NONE;
    }
    private final MenuCanvas ui=new MenuCanvas();
    private final FirstVisit visit=new FirstVisit();
    private final GarageTip tip=new GarageTip();
    private final PaintShop paint;
    private final MenuMusic music;
    private final PlayerProgress player;
    private final JsonValue stats=new JsonReader().parse(Gdx.files.internal("local/showroom/stats.json"));
    private final String[] values=new String[LABELS.length];
    private String shown,notice;
    private float noticeTime;
    private boolean confirm,upgrades,drag,down,orbit;
    private float startX,startY,scroll,initialScroll,yaw,pitch,panX,panY;
    private int prevX,prevY;

    public Garage(PaintShop paint,PlayerProgress player,MenuMusic music,UpgradeShop parts) {
        this.parts=parts;
        this.music=music;
        this.paint=paint;
        this.player=player;
    }

    private void closePreview() {
        if (paint.open) paint.close();
        if (category!=0) parts.close();
        category=0;
    }

    public void setFirstVisitListener(FirstVisit.Listener listener) {
        visit.setListener(listener);
    }

    public void enter(boolean starterCashAwarded,boolean hasSelectedPhysics,boolean hasSelectedControls) {
        visit.enter(starterCashAwarded,hasSelectedPhysics,hasSelectedControls);
        tip.reset(starterCashAwarded);
        resetPreview();
    }

    private void resetPreview() {
        closePreview();
        engine=false;
        wingStage=0;
        yaw=pitch=panX=panY=noticeTime=0;
        down=orbit=drag=upgrades=confirm=false;
    }

    public boolean takeChanges() {
        boolean reload=changed;
        changed=false;
        return reload;
    }

    private int index(String id) {
        int i=0;
        for (JsonValue row:stats) {
            if (id.equals(row.getString("id"))) return i;
            i++;
        }
        throw new IllegalArgumentException("Missing showroom entry "+id);
    }

    public int performanceClass(String id) {
        return classIndex(stats.get(index(id)).getString("performanceClass"));
    }

    public static int classIndex(String name) {
        switch (name) {
            case "S2": return 0;
            case "S1": return 1;
            case "A": return 2;
            case "B": return 3;
            case "C": return 4;
            case "D": return 5;
            default: throw new IllegalStateException("Unknown vehicle class "+name);
        }
    }

    public int neighbour(String id,int direction,JsonValue cars) {
        int next=GarageLayout.neighbour(index(id),direction,stats.size);
        String key=stats.get(next).getString("id");
        int i=0;
        for (JsonValue car:cars) {
            if (key.equals(car.getString("id"))) return i;
            i++;
        }
        throw new IllegalArgumentException("Missing car "+key);
    }

    public float yaw() { return yaw; }
    public float pitch() { return pitch; }

    public Action back() {
        down=false;
        if (visit.back()) return Action.NONE;
        if (confirm) confirm=false;
        else if (category!=0) {
            engine=category<=10;
            parts.close();
            category=0;
            upgrades=true;
        } else if (paint.open) {
            paint.close();
            upgrades=true;
        } else if (engine) engine=false;
        else if (upgrades) upgrades=false;
        else return Action.HOME;
        return Action.NONE;
    }

    private void message(String s) {
        notice=s;
        noticeTime=2;
    }

    // The button canvas scales with width. Its controls are anchored to the bottom edge.
    enum Button { NONE, MUSIC, UPGRADES, PLAY, BUY }

    static Button button(float x,float y,float width,boolean owned,boolean upgradesAvailable) {
        float scale=WIDTH/width;
        float left=x*scale,bottom=(HEIGHT-y)*scale;
        if (bottom>=16 && bottom<=112) {
            if (left>=56 && left<184) return Button.MUSIC;
            if (owned && left>=WIDTH-208 && left<WIDTH-16) return Button.PLAY;
            if (owned && upgradesAvailable && left>=200 && left<=620) return Button.UPGRADES;
        }
        if (!owned && bottom>=32 && bottom<=160 && left>=WIDTH-392 && left<WIDTH-32)
            return Button.BUY;
        return Button.NONE;
    }

    public Action input(String id,float dt) {
        visit.advance(dt);
        tip.advance(dt);
        noticeTime-=dt;
        float unit=HEIGHT/Gdx.graphics.getHeight(), w=Gdx.graphics.getWidth()*unit;
        float x=Gdx.input.getX()*unit,y=Gdx.input.getY()*unit;
        float ratio=WIDTH/w,dx=x*ratio,dy=y*ratio,h=HEIGHT*ratio;
        if (Gdx.input.justTouched()) {
            down=true;
            drag=false;
            initialScroll=scroll;
            prevX=Gdx.input.getX();
            prevY=Gdx.input.getY();
            startX=x;
            startY=y;
            orbit=visit.panel()==FirstVisit.Panel.NONE && !confirm && !upgrades &&
                    dy>145 && dy<h-128 && ((!paint.open && category==0) || dx>495);
        }
        if (down) {
            if (Math.abs(x-startX)>14 || Math.abs(y-startY)>14) drag=true;
            if (drag && orbit) {
                float gain=.002f*60*dt*20;
                panX-=(Gdx.input.getX()-prevX)*gain;
                panY-=(Gdx.input.getY()-prevY)*gain;
            } else if (drag && (paint.open || UpgradeShop.isStyle(category)) && startX*ratio<=495) {
                int max=paint.open?limit(paint.options().size()):styleLimit(parts.options(category).size());
                scroll=MathUtils.clamp(initialScroll+(startY-y)*ratio,0,max);
            }
            prevX=Gdx.input.getX();
            prevY=Gdx.input.getY();
        }
        yaw+=panX;
        pitch=MathUtils.clamp(pitch+panY,-87,2.88f);
        float damping=Math.max(0,1-dt*10);
        panX*=damping;
        panY*=damping;
        if (!down || Gdx.input.isTouched(0)) return Action.NONE;
        down=false;
        if (drag) return Action.NONE;
        if (confirm) {
            confirm=false;
            if (x>w/2+20 && x<w/2+314 && y>=570 && y<666) return Action.BUY;
            return Action.NONE;
        }
        if (x<170 && y<104) {
            closePreview();
            return Action.HOME;
        }
        boolean owned=player.owns(id);
        Button target=button(x,y,w,owned,visit.upgradesAvailable());
        if (target==Button.MUSIC) {
            music.toggle();
            return Action.NONE;
        }
        if (visit.panel()!=FirstVisit.Panel.NONE)
            return owned && visit.choose(w,x,y) ? Action.SELECT : Action.NONE;
        if (Math.abs(dy-78)<64 && Math.abs(Math.abs(dx-WIDTH/2)-364)<64) {
            resetPreview();
            return x<w/2 ? Action.PREVIOUS : Action.NEXT;
        }
        if (wingControl(id) && dx>=636 && dx<992 && dy>=h-112 && dy<h-16) {
            if (wingStage==0) { yaw=92; pitch=-8; panX=panY=0; }
            wingStage=(wingStage+1)%WING_LABEL.length;
            return Action.NONE;
        }
        if (target==Button.UPGRADES) {
            closePreview();
            engine=false;
            upgrades=!upgrades;
            return Action.NONE;
        }
        if (target==Button.PLAY) {
            closePreview();
            engine=upgrades=false;
            return visit.play() ? Action.SELECT : Action.NONE;
        }
        if (target==Button.BUY) {
            if (player.canBuy(id)) confirm=true;
            else message("INSUFFICIENT "+(player.currency(id)==PlayerProgress.Currency.GOLD?"GOLD":"CREDITS"));
            return Action.NONE;
        }
        if (upgrades) {
            int item=upgrade(dx,dy,h,engine?ENGINE.length:PARTS.length);
            if (engine && item>=0) openParts(item+1);
            else if (item==0) {
                if (parts.options(1).isEmpty()) message("ENGINE UNAVAILABLE");
                else engine=true;
            } else if (item>0 && item<4) openParts(item==1?11:item==2?16:17);
            else if (item==4 || item==5) openParts(item==4?UpgradeShop.WHEELS:UpgradeShop.UNDERGLOW);
            else if (item==6 || item==7) {
                if (paint.editable()) {
                    upgrades=false;
                    paint.open=true;
                    paint.metal=item==7;
                    scroll=limit(paint.options().size())*.5f;
                } else message("PAINT UNAVAILABLE");
            } else if (item>=0) message(PARTS[item]+" UNAVAILABLE");
            else if (dy<paintTop(h) || dy>paintTop(h)+720 || dx<90 || dx>1830) upgrades=engine=false;
            return Action.NONE;
        }
        if (category!=0) {
            int count=parts.options(category).size();
            int key=UpgradeShop.isStyle(category)?styleCell(dx,dy,h,scroll,count):swatch(dx,dy-96,h,0,count);
            if (key>=0 && dy<paintTop(h)+720) {
                UpgradeShop.Part part=parts.options(category).get(key);
                boolean fit=parts.owns(part) && !parts.equipped(part);
                if (parts.preview(part) && fit) changed=true;
            } else if (wantsPart() && buyHit(dx,dy-h+HEIGHT,WIDTH)) {
                if (parts.buy()) changed=true;
                else message("INSUFFICIENT CREDITS");
            }
        }
        if (paint.open) {
            int key=swatch(dx,dy,h,scroll,paint.options().size());
            if (key>=0) paint.preview(key);
            else if (!paint.owned() && buyHit(dx,dy-h+HEIGHT,WIDTH)) {
                if (!paint.buy()) message("INSUFFICIENT CREDITS");
            }
        }
        return Action.NONE;
    }

    private void openParts(int type) {
        if (!parts.editable() || parts.options(type).isEmpty()) { message("PARTS UNAVAILABLE"); return; }
        engine=upgrades=false;
        category=type;
        scroll=0;
    }

    private boolean wantsPart() {
        return category!=0 && parts.current()!=null && !parts.owns(parts.current());
    }

    private void refresh(String id) {
        if (id.equals(shown)) return;
        JsonValue row=stats.get(index(id));
        shown=id;
        values[0]=Integer.toString(row.getInt("cost"))+("GOLD".equals(row.getString("currency"))?" GOLD":"");
        values[1]=String.valueOf(Math.round(row.getFloat("bhp")));
        values[2]=row.getFloat("stockToSixty")+" secs";
        values[3]=String.valueOf(Math.round(row.getFloat("weight")));
        values[4]=row.getString("driveTrain");
        values[5]=row.getString("performanceClass");
        values[6]="--";
    }

    public void draw(String id) {
        refresh(id);
        boolean owned=player.owns(id);
        boolean setup=visit.panel()!=FirstVisit.Panel.NONE;
        float w=HEIGHT*Gdx.graphics.getWidth()/Gdx.graphics.getHeight(),center=w/2;
        float h=HEIGHT*WIDTH/w;
        String name=stats.get(index(id)).getString("name");
        ui.begin(w,HEIGHT);
        tip.draw(ui,w);
        float iconScale=(float)Math.sqrt(w/WIDTH);
        ui.image("home",42*iconScale,22*iconScale,77*iconScale,67*iconScale,1,.8f);
        ui.text("title","LV: "+player.level()+" XP: "+player.xp(),1,124,48,false,.86f);
        ui.text("title",player.xp()+" / "+player.nextLevelXp(),1,159,24,false,.5f,0,0,0);
        drawHeader(name,w,owned);
        ui.end();

        ui.begin(WIDTH,h);
        ui.symbol("right",WIDTH/2-364+64,14,-128,128,.76f);
        ui.symbol("right",WIDTH/2+364-64,14,128,128,.76f);
        if (!upgrades && !setup && wingStage==0) drawStats(WIDTH-532,paintTop(h),name);
        if ((paint.open && !paint.owned()) || wantsPart()) {
            ui.panel(WIDTH/2-180,h-203,360,94,.8f);
            ui.frame(WIDTH/2-180,h-203,360,94);
            ui.text("title","Buy for "+(wantsPart()?parts.current().cost:paint.cost()),WIDTH/2,h-156,42,true,1);
        }
        ui.panel(56,h-112,128,96,.72f);
        ui.symbol("music",88,h-96,64,64,music.playing()?1:.5f);
        if (owned) {
            if (visit.upgradesAvailable()) {
                ui.panel(200,h-112,420,96,.72f);
                ui.symbol("wrench",220,h-96,64,64,.88f);
                ui.text("label","UPGRADES",410,h-64,42,true,.94f);
                ui.symbol("paint",544,h-96,64,64,.88f);
            }
            if (wingControl(id)) {
                ui.panel(636,h-112,356,96,.75f);
                if (wingStage>0) ui.fill(636,h-21,356,5,1,.37f,.06f,1);
                String[] labels=LaFerrariAero.ID.equals(id) ? SPOILER_LABEL
                        : HuayraAero.ID.equals(id) ? FLAP_LABEL : WING_LABEL;
                ui.text("label",labels[wingStage],814,h-64,38,true,.96f);
            }
            if (visit.playVisible()) {
                ui.panel(WIDTH-208,h-112,192,96,.72f);
                ui.symbol("play",WIDTH-148,h-100,71,71,1);
            }
        } else {
            ui.panel(WIDTH-392,h-160,360,128,.77f);
            ui.frame(WIDTH-392,h-160,360,128);
            ui.text("title","BUY CAR",WIDTH-212,h-96,42,true,.96f);
        }
        ui.end();
        if (upgrades || paint.open || category!=0) panel(h);
        if (noticeTime>0 || confirm) {
            ui.begin(w,HEIGHT);
            if (confirm) {
                ui.panel(center-400,368,800,344,.94f);
                ui.text("title","BUY "+name+"?",center,447,48,true,1);
                ui.text("title",values[0],center,514,40,true,.87f);
                ui.fill(center+20,570,294,96,.05f,.6f,.85f,1);
                ui.text("title","CANCEL",center-160,618,36,true,1);
                ui.text("title","BUY",center+167,618,36,true,1);
            } else {
                ui.shade(center-400,722,800,72,.75f);
                ui.text("title",notice,center,758,38,true,.96f);
            }
            ui.end();
        }
        visit.draw(ui,w);
    }

    private void drawHeader(String name,float width,boolean owned) {
        // This canvas blends width and height scales at 0.2 on a 2340 by 1080 design.
        float s=(float)Math.pow(width/2340,.8);
        ui.strip(0,240*s,470*s,50*s,0,.69f,1,.95f,false);
        ui.strip(0,300*s,460*s,50*s,.63f,.84f,.93f,.88f,false);
        ui.strip(0,360*s,384*s,50*s,.17f,.17f,.17f,.84f,false);
        ui.text("wide","CR "+player.credits(),4*s,266*s,42*s,false,.84f);
        ui.text("wide","TOKENS: "+parts.tokens(),4*s,326*s,32*s,false,.84f);
        ui.image("gold",8*s,371*s,56*s,28*s,1,1);
        ui.text("wide",Integer.toString(player.gold()),77*s,383*s,32*s,false,.86f);
        String title=name.toUpperCase(Locale.ROOT);
        float titleSize=48*Math.min(s,.30f*width/ui.width("wide",title,48));
        ui.text("wide",title,width/2,32*s,titleSize,true,.84f);
        if (owned && !upgrades) {
            ui.strip(width/2-230*s,176.67f*s,460*s,50*s,0,.75f,1,.78f,true);
            ui.text("wide","OWNED",width/2,201.67f*s,36*s,true,.85f);
        }
    }

    private void drawStats(float left,float top,String name) {
        int rows=LABELS.length;
        if (visit.upgradesAvailable()) values[6]=parts.upgradedClass();
        else rows--;
        ui.panel(left,top,460,720,.20f);
        ui.text("title",name,left+230,top+25,30,true,1,1,1,1,1,1.5f);
        for (int i=0;i<rows;i++) {
            float y=top+96+84*i;
            ui.fill(left,y,460,72,.16f,.16f,.16f,.94f);
            ui.text("label",LABELS[i],left+16,y+36,36,false,.98f);
            if (i==1 || i==3) {
                int before=(int)Math.rint(i==1?parts.fittedHorsepower():parts.fittedWeight());
                int after=(int)Math.rint(i==1?parts.horsepower():parts.weight());
                if (before!=after) {
                    String change=(after>before?"+":"")+(after-before);
                    ui.text("title",before+" >",left+178,y+36,35,false,.93f);
                    ui.text("title",String.valueOf(after),left+(before>999?306:287),y+36,35,false,1,1,.51f,.13f);
                    ui.right("title","("+change+")",left+444,y+36,34,.9f);
                } else ui.right("label",Integer.toString(after),left+444,y+36,36,.98f);
            } else if (i<5) ui.right("label",values[i],left+444,y+36,36,.98f);
            else ui.right("label",values[i],left+444,y+36,36,.98f,1,i==5?.53f:.855f,.235f);
        }
    }

    private void panel(float h) {
        float top=paintTop(h);
        ui.begin(WIDTH,h);
        if (upgrades) {
            ui.panel(90,top,1740,720,.8f);
            ui.strip(762,top,396,44,.02f,.4f,.64f,.68f,true);
            ui.text("title",engine?"ENGINE PARTS":"UPGRADES",960,top+26,32,true,.94f);
            String[] names=engine?ENGINE:PARTS;
            for (int i=0;i<names.length;i++) {
                float x=94+(i%6)*288,y=top+96+(i/6)*288;
                if (engine) ui.upgrade("engine"+(i+1),x,y,256,-1);
                else ui.symbol("upgrade"+i,x,y,256,256,1);
                ui.text("title",names[i],x+128,y+18,22.5f,true,.95f);
            }
        } else if (UpgradeShop.isStyle(category)) {
            stylePanel(h,top);
        } else if (category!=0) {
            ui.panel(72,top,420,720,.78f);
            String name=category<=10 ? ENGINE[category-1] : PARTS[category==11?1:category==16?2:3];
            ui.text("title",name,282,top+26,32,true,1);
            int i=0;
            for (UpgradeShop.Part part:parts.options(category)) {
                float x=PAINT_X+i%2*PITCH,y=top+96+i/2*PITCH;
                i++;
                if (parts.current()==part) {
                    ui.panel(x-6,y-6,204,204,1,1,1,1);
                    int color=part.rgba;
                    ui.panel(x,y,192,192,(color>>>24)/255f,((color>>>16)&255)/255f,((color>>>8)&255)/255f,.92f);
                }
                ui.upgrade("part"+category,x,y,192,-1);
                ui.shade(x+8,y+10,176,32,.38f);
                ui.shade(x+8,y+154,176,32,.38f);
                ui.upgrade("partFrame",x,y,192,parts.current()==part?-1:part.rgba);
                int space=part.name.length()>12?part.name.lastIndexOf(' '):-1;
                ui.text("title",space>0?part.name.substring(0,space):part.name,x+96,y+26,24,true,.95f);
                if (space>0) ui.text("title",part.name.substring(space+1),x+96,y+54,24,true,.95f);
                ui.text("title",parts.owns(part)?"Owned":"cr"+part.cost,x+96,y+170,30,true,.96f,1,.84f,.16f);
            }
        } else {
            ui.panel(72,top,420,720,.78f);
            float u=Gdx.graphics.getWidth()/WIDTH;
            Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
            Gdx.gl.glScissor(0,Math.round((h-top-720)*u),Gdx.graphics.getWidth(),Math.round(720*u));
            int i=0;
            for (PaintShop.Finish finish:paint.options()) {
                float x=PAINT_X+(i%2)*PITCH,y=top+i/2*PITCH-scroll;
                i++;
                if (y+192<top || y>top+720) continue;
                float[] c=finish.color;
                boolean selected=finish==paint.current();
                ui.panel(x,y,192,192,selected?1:c[0],selected?1:c[1],selected?1:c[2],1);
                ui.panel(x+4,y+4,184,184,.97f);
                ui.disc(x+14,y+14,164,c);
                ui.shade(x+8,y+10,176,32,.4f);
                ui.shade(x+8,y+154,176,32,.4f);
                ui.text("title",finish.stock?"STOCK":finish.name.toUpperCase(Locale.ROOT),x+96,y+26,24,true,.95f);
                ui.text("title",paint.owns(finish)?"Owned":"cr"+paint.cost(finish),x+96,y+170,30,true,.96f,1,.84f,.16f);
            }
            ui.end();
            Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
            ui.begin(WIDTH,h);
            ui.text("title",paint.metal?"METALLIC PAINT":"PAINT",282,top+26,32,true,1);
        }
        ui.end();
    }

    private void stylePanel(float h,float top) {
        boolean wheel=category==UpgradeShop.WHEELS;
        ui.panel(72,top,420,PANEL,.78f);
        ui.end();
        float scale=Gdx.graphics.getWidth()/WIDTH;
        Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
        Gdx.gl.glScissor(0,Math.round((h-top-PANEL)*scale),Gdx.graphics.getWidth(),Math.round(PANEL*scale));
        ui.begin(WIDTH,h);
        int index=0;
        for (UpgradeShop.Part part:parts.options(category)) {
            float x=PAINT_X+index%2*208, y=styleY(index/2,h,scroll);
            index++;
            if (y+192<top || y>top+PANEL) continue;
            boolean selected=parts.current()==part;
            int color=part.rgba;
            if (selected) {
                ui.panel(x-5,y-5,202,202,1,1,1,1);
                ui.panel(x,y,192,192,(color>>>24)/255f,((color>>>16)&255)/255f,((color>>>8)&255)/255f,1);
            }
            String path=(wheel?"local/wheels/":"local/underglow/")+part.style.getString("icon");
            ui.accessory(path,x+16,y+16,color);
            ui.shade(x+8,y+6,176,32,.44f);
            ui.shade(x+8,y+153,176,33,.44f);
            ui.upgrade("partFrame",x,y,192,selected?-1:color);
            ui.text("title",part.name,x+96,y+22,26,true,.96f);
            ui.text("title",parts.owns(part)?"Owned":"cr"+part.cost,x+96,y+170,30,true,1,1,.84f,.16f);
        }
        ui.end();
        Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
        ui.begin(WIDTH,h);
        ui.text("title",PARTS[wheel?4:5],282,top+26,32,true,1);
    }

    @Override public void dispose() { ui.dispose(); }
}
