package com.genius.drivers.ui;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.Align;
import com.genius.drivers.physics.VehicleState;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Optional point-to-point trial. Its clock and progress exist only for the current drive. */
public final class AlpineSprint {
    private static final float START=4882, FINISH=4860;
    private static final Color ICE=Color.valueOf("7de8ff"), GOLD=Color.valueOf("ffc54e");
    private final MapWaypoint pin=new MapWaypoint();
    private final StringBuilder text=new StringBuilder(24);
    private float[] xyz,metres;
    private int first,last,next,ticks,resultTicks,guide;
    private boolean active,started,offCourse;

    public AlpineSprint() {}

    AlpineSprint(ByteBuffer source) { load(source); }

    private void load(ByteBuffer source) {
        ByteBuffer data=source.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        if (data.remaining()<8 || data.getInt()!=0x3156414e)
            throw new IllegalArgumentException("Navigation version");
        int n=data.getInt();
        if (n<3 || data.remaining()!=n*12L) throw new IllegalArgumentException("Navigation length");
        float[] p=new float[n*3];
        data.asFloatBuffer().get(p);
        // Leave both T-junctions open for traffic and the return to free driving.
        int a=0,b=n-1;
        while (a<n-1 && p[3*(a+1)]<=START) a++;
        while (b>0 && p[3*(b-1)]<=FINISH) b--;
        if (b-a<2 || Math.abs(p[3*a]-START)>5 || Math.abs(p[3*b]-FINISH)>5
                || Math.abs(p[3*a+2]-335)>1 || Math.abs(p[3*b+2]+2630)>1)
            throw new IllegalArgumentException("Missing Alpine entrances");
        p[3*a]=START;
        p[3*b]=FINISH;
        float[] s=new float[n];
        for (int i=a+1;i<=b;i++) {
            int k=3*i;
            float d=(float)Math.hypot(p[k]-p[k-3],p[k+2]-p[k-1]);
            if (!(d>0 && d<6) || !Float.isFinite(p[k+1]-p[k-2]))
                throw new IllegalArgumentException("Invalid Alpine interval");
            s[i]=s[i-1]+d;
        }
        first=a;
        last=b;
        metres=s;
        xyz=p;
    }

    public void begin() {
        if (xyz==null) load(ByteBuffer.wrap(Gdx.files.internal("alpine/navigation.bin").readBytes()));
        cancel();
        active=true;
        next=first+1;
        guide=first;
    }

    public void cancel() {
        active=started=offCourse=pin.active=false;
        ticks=resultTicks=0;
    }

    public boolean active() { return active; }
    public boolean finished() { return active && next>last; }
    int elapsedTicks() { return ticks; }
    float remaining() { return active ? metres[last]-metres[next-1] : 0; }

    /** Call once after each 100 Hz solve. Menus, pauses and loading incur no time. */
    public void step(VehicleState car) {
        if (!active) return;
        if (finished()) {
            if (++resultTicks>=800) cancel();
            return;
        }
        if (!started) {
            offCourse=Math.abs(car.x-START)>8 || Math.abs(car.z-335)>5
                    || Math.abs(car.y-xyz[3*first+1])>3;
            if (offCourse || car.vx<.25f) return;
            started=true;
        }
        ticks++;
        // Every four-metre cross section is compulsory. A nearest-point lookup
        // could advance by an entire switchback or award a finish after fast travel.
        int k=3*next;
        float dx=car.x-xyz[k],dz=car.z-xyz[k+2],dy=car.y-xyz[k+1];
        float d2=dx*dx+dz*dz;
        offCourse=d2>100 || Math.abs(dy)>3;
        if (offCourse || d2>25) return;
        float forward=dx*(xyz[k]-xyz[k-3])+dz*(xyz[k+2]-xyz[k-1]);
        if (forward>=0) next++;
    }

    /** A private guidance target keeps the player's free-roam waypoint intact. */
    MapWaypoint guidance() {
        pin.active=active && !finished();
        if (pin.active) {
            // Keep a stable target over several seconds to reuse the GPS search.
            if (offCourse) guide=started?next:first;
            else if (metres[guide]-metres[next-1]<100) {
                guide=next;
                while (guide<last && metres[guide]-metres[next-1]<320) guide++;
            }
            pin.x=xyz[guide*3];
            pin.z=xyz[guide*3+2];
        }
        return pin;
    }

    private void two(int n) {
        if (n<10) text.append('0');
        text.append(n);
    }

    private CharSequence time() {
        text.setLength(0);
        text.append(ticks/6000).append(':');
        two(ticks/100%60);
        text.append('.');
        two(ticks%100);
        return text;
    }

    private CharSequence distance(boolean metric) {
        float m=remaining();
        text.setLength(0);
        if (metric && m<1000) return text.append(Math.round(m)).append(" m");
        if (!metric && m<161) return text.append(Math.round(m/.3048f)).append(" ft");
        int tenths=Math.round(m/(metric?100f:160.9344f));
        return text.append(tenths/10).append('.').append(tenths%10).append(metric?" km":" mi");
    }

    /** Uses the map's idle renderers and 720-high projection. No textures or FBOs to retain. */
    public void draw(SpriteBatch batch,BitmapFont font,ShapeRenderer ui,float width,boolean mirror,boolean metric) {
        if (!active) return;
        float mid=width*.5f,top=mirror?622:710;
        float left=mid-172,base=top-66;
        Color accent=finished() || offCourse ? GOLD:ICE;
        float fraction=1-remaining()/metres[last];
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA);
        ui.begin(ShapeRenderer.ShapeType.Filled);
        ui.setColor(.022f,.043f,.062f,.91f);
        ui.rect(left,base,344,66);
        ui.setColor(.17f,.28f,.34f,1);
        ui.rect(left,base,344,4);
        ui.rect(mid+14,base+13,1,43);
        ui.setColor(accent);
        ui.rect(left,base,344*fraction,4);
        ui.triangle(left+14,top-21,left+22,top-9,left+30,top-21);
        ui.triangle(left+26,top-21,left+32,top-14,left+39,top-21);
        ui.end();
        float sx=font.getScaleX(),sy=font.getScaleY();
        float red=font.getColor().r,green=font.getColor().g,blue=font.getColor().b,alpha=font.getColor().a;
        batch.begin();
        font.getData().setScale(1);
        float cap=font.getCapHeight();
        font.getData().setScale(11/cap);
        font.setColor(accent);
        font.draw(batch,"ALPINE SPRINT",left+46,top-10);
        String label=finished()?"FINISH":offCourse?"RETURN TO ROUTE":started?"REMAINING":"DRIVE TO START";
        font.draw(batch,label,mid+94,top-10,0,Align.center,false);
        font.getData().setScale(22/cap);
        font.setColor(Color.WHITE);
        font.draw(batch,time(),left+92,top-30,0,Align.center,false);
        font.draw(batch,finished()?"100%":distance(metric),mid+94,top-30,0,Align.center,false);
        batch.end();
        font.setColor(red,green,blue,alpha);
        font.getData().setScale(sx,sy);
    }
}
