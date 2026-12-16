package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.*;
import com.genius.drivers.progression.CircuitRace;
import com.genius.drivers.world.DriveView;
import java.util.Locale;

public final class CircuitHud implements Disposable {
    private static final String[] MODE={"easy","normal","hard"};
    private static final float[][] TINT={{0,.71f,.1f},{.85f,.63f,0},{.69f,0,.06f}};
    private final JsonValue captions=new JsonReader().parse(Gdx.files.internal("local/circuits/strings.json"));
    private final MenuCanvas ui=new MenuCanvas();
    private final String[][] lines=new String[3][];

    public CircuitHud() {
        for (int i=0;i<3;i++) lines[i]=captions.getString(MODE[i]+"Body").split("\n");
    }

    private float height() { return Gdx.graphics.getHeight()*1920f/Gdx.graphics.getWidth(); }

    public boolean loading() { return ui.courseLogo(); }

    static int choice(float x,float y,float height) {
        float relative=x-102;
        if (y<height/2-160 || y>=height/2+178 || relative<0 || relative>=1716) return -1;
        return relative%580<556 ? (int)(relative/580) : -1;
    }

    public int mode() {
        float h=height(),y=h/2;
        ui.begin(1920,h);
        ui.shade(0,y-226,1920,452,.78f);
        ui.text("title",captions.getString("title"),960,y-209,26,true,1);
        ui.text("title",captions.getString("recommended"),380,y-176,25,true,1,1,1,.68f);
        for (int i=0;i<3;i++) {
            int x=102+i*580;
            float[] c=TINT[i];
            ui.fill(x,y-160,556,34,c[0],c[1],c[2],1);
            ui.text("title",captions.getString(MODE[i]),x+278,y-143,23,true,.96f);
            ui.race("mode",x,y-126,556,304,1);
            ui.race(i==0?"left":"right",x+(i==0?24:422),y-95,108,108,.9f);
            for(int j=0;j<18;j++) ui.shade(x,y-2+j*10,556,10,j*.038f);
            for (int j=0;j<lines[i].length;j++)
                ui.text("label",lines[i][j],x+278,y+163-(lines[i].length-1-j)*27,20,true,.96f);
            if (i>0) ui.text("title",captions.getString(MODE[i]+"Bonus"),x+278,y+202,20,true,.88f);
        }
        ui.text("title",captions.getString("footer"),960,y+245,22,true,.85f);
        ui.end();
        float scale=1920f/Gdx.graphics.getWidth();
        return Gdx.input.justTouched()?choice(Gdx.input.getX()*scale,Gdx.input.getY()*scale,h):-1;
    }

    /** Fit the lap block above the handbrake when the pedal canvas has a different scale. */
    static float standingsScale(float height) {
        float scale=DriveView.Canvas.PEDALS.scale(1920,height);
        float top=height/2+(DriveView.Control.HANDBRAKE.y-.5f)*DriveView.Canvas.HEIGHT*scale;
        return Math.min(1,top/368);
    }

    public enum Result { NONE, CONTINUE, RETRY }
    public boolean canRetry;

    public Result resultAction() {
        if (!Gdx.input.justTouched()) return Result.NONE;
        float k=1920f/Gdx.graphics.getWidth();
        float x=Gdx.input.getX()*k,y=Gdx.input.getY()*k-height()/2;
        if (y<152 || y>252) return Result.NONE;
        if (x>=484 && x<938 && canRetry) return Result.RETRY;
        if (x>=982 && x<1436) return Result.CONTINUE;
        return Result.NONE;
    }

    static String worldTime(float elapsed) {
        int ms=(int)(elapsed*1000);
        return String.format(Locale.ROOT,"%02d:%02d:%03d",ms/60000,ms/1000%60,ms%1000);
    }

    public void draw(CircuitRace race,int mode) {
        float h=height();
        ui.begin(1920,h);
        ui.text("title","PROGRESS",0,204,34,false,.84f);
        ui.text("heading",race.progressPercent()+"%",0,269,91,false,.94f);
        float k=standingsScale(h);
        ui.right("title","POSITION",1904,118*k,34*k,.84f);
        ui.right("heading",race.position()+"/"+race.fieldSize(),1904,189*k,102*k,.94f);
        if (!race.world) {
            ui.right("title","LAP",1904,268*k,34*k,.84f);
            ui.right("heading",race.lap()+"/"+race.laps(),1904,333*k,91*k,.94f);
        }
        if (!race.finished()) countdown(ui,h,race.countdown());
        if (race.world && race.finished()) {
            float y=h/2;
            ui.panel(412,y-282,1096,564,.91f);
            ui.text("title",race.name(),960,y-220,46,true,1);
            ui.text("heading","FINISH! "+race.position()+"/"+race.fieldSize(),960,y-125,85,true,1);
            ui.text("title","TIME: "+worldTime(race.elapsed()),960,y-30,46,true,1);
            ui.text("title","CREDITS EARNED: "+race.credits(mode),960,y+38,42,true,.93f);
            ui.text("title","XP GAINED: "+race.xp(),960,y+98,42,true,.93f);
            if (canRetry) {
                ui.fill(484,y+152,454,100,.04f,.48f,.7f,1);
                ui.text("title","RESTART",711,y+202,41,true,1);
            }
            ui.fill(982,y+152,454,100,.02f,.62f,.27f,1);
            ui.text("title","CONTINUE",1209,y+202,41,true,1);
        } else if (race.finished()) {
            ui.panel(412,h/2-282,1096,564,.9f);
            ui.text("title",race.name(),960,h/2-190,56,true,1);
            ui.text("heading",race.position()+" / "+race.fieldSize(),960,h/2-68,108,true,1);
            ui.text("title",String.format(Locale.ROOT,"%.2f s",race.elapsed()),960,h/2+28,45,true,.94f);
            ui.text("title","+"+race.credits(mode)+" CR     +"+race.xp()+" XP",960,h/2+110,53,true,1);
            ui.text("title","RETURN TO MENU",960,h/2+206,42,true,1,0,.85f,1);
        }
        ui.end();
    }

    static void countdown(MenuCanvas ui,float h,int count) {
        if (count<0) return;
        ui.shade(578,h/2-182,640,364,.67f);
        if (count>0) ui.text("heading",Integer.toString(count),960,h/2,378,true,1);
        else {
            ui.text("heading","GO",851,h/2,378,true,1);
            ui.text("heading","!",1118,h/2,378,true,1,0,.84f,1);
        }
    }

    @Override public void dispose() { ui.dispose(); }
}
