package com.genius.drivers.rendering;

import com.badlogic.gdx.utils.JsonValue;
import static com.badlogic.gdx.math.MathUtils.*;
import static com.genius.drivers.rendering.CabinMesh.*;

/** Hand-authored Enhanced cabin styles. Shapes and trim complement each exterior
 * without reusing the simplified static wheels inside the exterior meshes. */
final class CockpitDesign {
    static final int X=104, Y=-247, Z=-740;
    private static final int DARK=MATTE|0x0b0f14, SILVER=METAL|0xb9c7d5,
            TITANIUM=METAL|0x718195, WHITE=0xe4f5ff, RED=0xff4520;
    private final int stitch,hide,trim,side;
    private final boolean utility,metric,classic;
    final int limit;

    CockpitDesign(String id,float seatX,float height,boolean metric) {
        this.metric=metric;
        side=seatX>.12f?-1:1;
        utility=height>1.77f;
        classic=id.equals("MazdaMX5") || id.equals("HachiRoku") || id.equals("Mercedes190E")
                || id.equals("80's Pickup") || id.equals("ToyotaMK2") || id.equals("M3_E30_racing");
        boolean fast=id.equals("LaFerrari") || id.equals("PaganiHuayra") || id.equals("VeyronSS")
                || id.equals("KonicalReggie") || id.equals("McLaren720s")
                || id.equals("FerrariFF") || id.equals("LamborghiniHuracanSTO");
        limit=fast?(metric?480:320):(metric?320:200);
        int color=utility?0xc59865:0xdc462a;
        int leather=0x292b30;
        switch (id) {
            case "LaFerrari": leather=0x211e20; color=0xf52b20; break;
            case "PaganiHuayra": leather=0x874521; color=0xf0b56f; break;
            case "VeyronSS": leather=0xa83e19; color=0xff984a; break;
            case "PorscheGT3RS": case "Porsche911GT2": color=0xffc33a; break;
            case "S15": case "SkylineR34": case "NissanGTR": case "Impreza":
                color=0x3aaee4; break;
            case "LamborghiniHuracanSTO": color=0xbadf53; break;
            case "RangeRoverV8Super": case "RangeRoverSport": leather=0x654d41; break;
        }
        stitch=color;
        hide=leather;
        trim=classic?METAL|0x63707f:CARBON|0x283441;
    }

    CabinMesh dashboard(JsonValue face) {
        CabinMesh m=new CabinMesh();
        // Wraparound crash pad, double stitching, an undercut shelf, and a
        // continuous inlay that spans the instrument binnacle and the vents.
        m.dash(LEATHER|0x31353c,56, -270,-1150, -228,-1070, -214,-1010,
                -216,-976, -222,-924, -238,-871, -251,-848, -275,-844, -390,-848);
        m.dash(hide,48,-309,-860,-341,-848,-356,-824,-385,-813,-413,-810,
                -429,-809,-436,-815,-443,-820,-455,-818,-490,-811,-566,-825);
        m.dash(MATTE|0x111316,48,-433,-814,-438,-816,-443,-818);
        m.dash(SEAM|stitch,48,-369,-814,-370,-813,-372,-813);
        m.dash(trim,48,-269,-845,-275,-840,-279,-836,-345,-831,-349,-837);
        m.dash(TITANIUM,48,-270,-843,-270,-836,-273,-834,-276,-841);
        m.dash(SILVER,48,-342,-834,-345,-828,-349,-829,-354,-839);
        m.dash(SEAM|stitch,48,-248,-847,-246,-846,-249,-846);
        m.dash(SEAM|stitch,48,-253,-846,-251,-844,-254,-844);
        // Pillar faces are spread slightly on ultrawide displays so the driver
        // keeps a clear sight line through the side windows.
        for (int sign:new int[]{-1,1}) {
            float w=sign==side?1.16f:.98f;
            float top=utility?614:558;
            float foot=utility?592:494;
            m.rail(PILLAR|0x16191f,28,sign*foot*w,-312,-1040,88,
                    sign*(foot+6)*w,-159,-950,50,sign*(foot+16)*w,-48,-852,46,
                    sign*(foot+22)*w,32,-783,42,sign*top*w,275,-628,44,sign*(top+38)*w,425,-616,53);
            m.rail(PILLAR|0x464952,16,sign*foot*w,-312,-1016,71,
                    sign*(foot+6)*w,-159,-927,40,sign*(foot+16)*w,-48,-828,32,
                    sign*(foot+22)*w,31,-759,30,sign*top*w,275,-608,37,sign*(top+38)*w,422,-594,47);
            m.rail(PILLAR|0x13161e,7,sign*(foot-23)*w,-280,-974,7,sign*(foot-25)*w,-159,-907,3,
                    sign*(foot-10)*w,-48,-817,3,sign*(foot-5)*w,34,-747,3,
                    sign*(top-26)*w,270,-589,4,sign*top*w,419,-578,4);
            // Header with a thin gasket at the glass boundary.
            m.rail(PILLAR|0x161920,36,0,397,-681,22,sign*333,386,-679,22,
                    sign*500,367,-675,34,sign*611,318,-663,49,sign*866,225,-653,75);
            m.rail(PILLAR|0x32363e,26,0,407,-675,24,sign*330,398,-671,26,
                    sign*505,380,-662,35,sign*625,334,-654,43,sign*882,253,-638,61);
        }
        // An upholstered arch over the gauge pod. Recessed black backing follows
        // the arch closely so the chrome rings sit below its shadow lip.
        m.panel(DARK,0,-301,-770,422,197);
        m.panel(DARK,0,-204,-770,314,64);
        for (int sign:new int[]{-1,1}) {
            m.rail(0x1d222a,64,0,-171,-793,19,sign*89,-169,-793,21,
                    sign*150,-178,-791,21,sign*188,-196,-788,18,
                    sign*214,-231,-788,14,sign*226,-283,-790,9,sign*258,-326,-817,4);
            m.rail(0x343a43,10,0,-164,-735,12,sign*90,-163,-735,12,
                    sign*144,-170,-735,11,sign*180,-188,-735,10,
                    sign*211,-226,-745,8,sign*226,-280,-766,6,sign*259,-327,-803,1);
            m.rail(SEAM|stitch,1.5f,0,-163,-724,1.25f,sign*90,-162,-724,1.25f,
                    sign*144,-169,-724,1.25f,sign*179,-187,-725,1.25f,
                    sign*210,-225,-736,1.25f,sign*225,-280,-760,1.25f,sign*258,-326,-801,.5f);
        }
        for (int sign:new int[]{-1,1}) {
            // Recessed slots duct air along the base of the glass.
            for (int i=0;i<4;i++) {
                float z=-974+12*i;
                float y=-215-1.25f*i;
                m.rail(DARK,4,sign*294,y+1,z,1,sign*318,y+2,z,2,
                        sign*488,y+6,z,2,sign*510,y+6,z,1);
            }
            float center=sign==side?412:373;
            vent(m,sign*center,-299,-800);
            if (sign==side) vent(m,sign*(center+144),-294,-790);
        }
        int x=side*478;
        m.disc(DARK,x,-292,-772,15);
        m.ring(TITANIUM,x,-292,-771,15,2);
        m.rail(LIT|0xcc3529,1,x-7,-296,-770,1,x,-284,-770,1,x+7,-296,-770,1,x-7,-296,-770,1);
        m.panel(MATTE|0x151b23,side*480,-414,-774,240,93);
        m.rail(METAL|0x6d727c,3,side*359,-458,-770,3,side*359,-373,-770,3,
                side*369,-365,-771,3,side*591,-365,-771,3,side*601,-373,-770,3,side*601,-458,-770,3);
        for (int i=-1;i<=1;i++) {
            float cx=side*480+i*69;
            m.disc(MATTE|0x242a33,cx,-404,-750,24);
            m.ring(SILVER,cx,-404,-747,24,3);
            m.ring(METAL|0x8590a0,cx,-404,-745,20,1);
            m.ring(LIT|0x469acc,cx,-404,-744,29,1,100,167);
            m.ring(LIT|0xd05235,cx,-404,-744,29,1,13,80);
            m.panel(LIT|WHITE,cx,-389,-743,2.5f,7);
        }
        Font font=new Font(face);
        instrument(m,font,-1);
        instrument(m,font,1);
        display(m,font);
        return m;
    }

    private void vent(CabinMesh m,float x,float y,float z) {
        if (utility) {
            m.panel(DARK,x,y,z,113,85);
            for (int s:new int[]{-1,1}) {
                m.rail(TITANIUM,6,x-61,y,z,6,x-61,y+s*38,z,6,x-53,y+s*46,z,6,
                        x+53,y+s*46,z,6,x+61,y+s*38,z,6,x+61,y,z,6);
            }
        } else {
            m.disc(DARK,x,y,z,57);
            m.ring(MATTE|0x17191c,x,y,z,58,8);
            m.ring(SILVER,x,y,z+7,53,5);
            m.ring(METAL|stitch,x,y,z+8,48,1.5f);
            m.ring(TITANIUM,x,y,z+6,59,1);
        }
        for (int i=-3;i<=3;i++) {
            float h=i*11;
            float w=utility?55:(float)Math.sqrt(46*46-h*h);
            m.rail(METAL|0x414852,5,x-w,y+h,z+3,2,x+w,y+h,z+3,2);
            m.rail(MATTE|0x767b83,1,x-w,y+h+1,z+8,1,x+w,y+h+1,z+8,1);
        }
        m.rail(SILVER,4,x-13,y,z+12,5,x+13,y,z+12,5);
        m.rail(DARK,2,x-8,y,z+15,2,x+8,y,z+15,2);
    }

    private void instrument(CabinMesh m,Font f,int sign) {
        int x=sign*X;
        boolean tach=sign<0;
        m.disc(DARK,x,Y,Z-7,71);
        m.ring(METAL|0x52606d,x,Y,Z-1,66,5);
        m.ring(SILVER,x,Y,Z+3,66.5f,2);
        m.ring(METAL|0x222831,x,Y,Z+2,62,2.7f);
        m.disc((tach?TACH:SPEED)|stitch,x,Y,Z,61);
        int groups=tach?10:8;
        for (int i=0;i<=groups;i++) {
            float a=Cockpit.angle(i,groups);
            f.text(m,String.valueOf(tach?i:i*limit/groups),x+41*cosDeg(a),Y+41*sinDeg(a),
                    Z+1,tach?10:8.8f,WHITE);
        }
        if (tach) f.text(m,"RPM",x,Y+21,Z+1,7,0xadbdcf);
        f.text(m,tach?"x1000":metric?"KM/H":"MPH",x,Y-26,Z+1,tach?6.5f:8.5f,WHITE);
        // Three cap screws seat each dial in the machined face.
        for (int k=0;k<3;k++) {
            float a=90+k*120, cx=x+66*cosDeg(a), cy=Y+66*sinDeg(a);
            m.disc(DARK,cx,cy,Z+5.2f,1.85f);
            m.panel(TITANIUM,cx,cy,Z+5.4f,2,.7f);
        }
    }

    private void display(CabinMesh m,Font f) {
        m.panel(METAL|0x38414a,0,Y,Z-2,65,124);
        m.panel(MATTE|0x070d12,0,Y,Z,62,121);
        m.panel(LIT|0x39495b,0,Y+5,Z+1,54,.8f);
        // Each numeric position has all its glyphs in one buffer. The vertex
        // shader selects four quads from the current speed and transmission.
        String glyphs="0123456789RN-";
        for (int column=0;column<4;column++) {
            for (int i=0;i<(column==3?glyphs.length():10);i++) {
                boolean gear=column==3;
                int tint=((LCD+column*16+i)<<24)|(gear?0xffcb71:WHITE);
                f.glyph(m,glyphs.charAt(i),gear?0:(column-1)*18,Y+(gear?25:-15),
                        Z+3,gear?23:22,tint);
            }
        }
        f.text(m,metric?"KM/H":"MPH",0,Y-39,Z+2,9,0xb2c9dd);
        for (int i=0;i<9;i++) {
            int color=i<5?0x50efbf:i<7?0xffbc3b:0xff3929;
            m.disc(LED|color,(i-4)*7,Y+51,Z+2,2.7f);
        }
    }

    CabinMesh wheel() {
        CabinMesh m=new CabinMesh();
        // The top of the rim angles away from the eye. The thumb pads flare
        // into the spokes, with a continuous stitched track on the inside.
        int steps=192, sides=24;
        for (int i=0;i<=steps;i++) {
            float a=PI2*i/steps, x=cos(a), y=sin(a);
            float thumb=Math.max(0,1-Math.abs(y-.398f)*6);
            thumb=thumb*thumb*(3-2*thumb);
            float r=176-6*thumb;
            float grip=1-Math.min(1,Math.abs(y));
            for (int j=0;j<=sides;j++) {
                float b=PI2*j/sides, c=cos(b), s=sin(b);
                float q=r+c*(16+grip*4+5*thumb);
                float dy=y*q;
                if (!classic && !utility) dy=Math.max(-156-14*c,dy);
                m.vertex(GRIP|stitch,x*q,dy,s*(17+3*grip),x*c,y*c,s,a,b);
            }
        }
        m.grid(0,steps+1,sides+1);
        for (int sign:new int[]{-1,1}) {
            m.rail(trim,12,sign*33,-7,-2,32,sign*76,-1,-2,28,
                    sign*120,14,-4,25,sign*164,25,-5,27);
            m.rail(SILVER,2,sign*36,18,5,3,sign*79,20,8,4,
                    sign*114,34,5,3,sign*129,39,4,3,sign*147,51,1,2,sign*158,70,0,2);
            m.rail(TITANIUM,5,sign*36,-35,3,6,sign*80,-20,3,5,
                    sign*132,-5,4,5,sign*161,-5,3,6);
            m.rail(TITANIUM,4,sign*23,-29,-1,7,sign*45,-55,-1,5,
                    sign*46,-82,0,5,sign*29,-155,0,6);
            float bx=sign*111;
            m.disc(MATTE|0x141921,bx,14,13,15);
            m.ring(TITANIUM,bx,14,14,15,2);
            m.panel(LIT|0xb3bfd1,bx,14,15,11,1.5f);
            if (sign>0) m.panel(LIT|0xb3bfd1,bx,14,15,1.5f,11);
            m.disc(DARK,sign*76,4,15,7);
            m.ring(METAL|stitch,sign*76,4,15,7,1.5f);
            m.disc(METAL|stitch,sign*76,4,15.5f,4);
            // Satin shifter paddles peek out above the rim spokes.
            m.rail(TITANIUM,4,sign*137,-7,-39,12,sign*136,27,-36,13,
                    sign*136,48,-35,12,sign*137,73,-32,10,sign*138,78,-32,5);
            m.panel(DARK,sign*137,58,-29,10,2);
            if (sign>0) m.panel(DARK,sign*137,58,-29,2,10);
        }
        m.rail(CARBON|0x28303d,8,0,-36,-8,40,0,-84,-9,42,0,-152,-8,27);
        m.disc(LEATHER|0x292c32,0,0,20,54);
        m.ring(LEATHER|0x20252c,0,0,17,49,9);
        m.ring(SILVER,0,0,21,40,2);
        m.ring(METAL|0x414952,0,0,21,28,1);
        m.disc(CARBON|0x232934,0,0,22,27);
        for (int i=0;i<6;i++) {
            float x=34*cosDeg(i*60), y=34*sinDeg(i*60);
            m.disc(SILVER,x,y,23,3.4f);
            m.disc(DARK,x,y,24,1.8f);
        }
        for (int i=-1;i<=1;i++) {
            float x=i*10;
            m.rail(i<0?METAL|stitch:SILVER,2,x-6,-7,24,3,x+6,9,24,3);
        }
        return m;
    }

    CabinMesh needle() {
        CabinMesh m=new CabinMesh();
        m.rail(DARK,1,-17,-1,-1,3,0,-1,-1,3,57,-1,-1,1);
        m.rail(LIT|RED,1,-13,0,0,2,0,0,0,2.4f,53,0,0,1.4f,57,0,0,.3f);
        m.rail(LIT|0xffc475,.5f,7,.75f,1,.7f,54,.45f,1,.3f);
        m.disc(DARK,0,0,2,8);
        m.ring(SILVER,0,0,3,6.5f,1);
        m.disc(METAL|0x526072,0,0,3,5.5f);
        return m;
    }

    /** Reuse the game's signed-distance type atlas, keeping lettering in the
     * same plane as its dial even on displays with a very different aspect. */
    private static final class Font {
        final float[][] data=new float[128][];
        final float cap;
        Font(JsonValue face) {
            cap=face.getFloat("cap");
            for (JsonValue row:face.require("glyphs")) {
                int c=row.getInt(0);
                if (c<data.length) data[c]=row.asFloatArray();
            }
        }

        void text(CabinMesh m,String s,float x,float y,float z,float h,int tint) {
            float width=0;
            for (int i=0;i<s.length();i++) width+=data[s.charAt(i)][7]*h/cap;
            x-=width/2;
            for (int i=0;i<s.length();i++) {
                char c=s.charAt(i);
                float w=data[c][7]*h/cap;
                glyph(m,c,x+w*.5f,y,z,h,tint|TYPE);
                x+=w;
            }
        }

        void glyph(CabinMesh m,char c,float x,float y,float z,float h,int tint) {
            float[] g=data[c];
            float scale=h/cap;
            float left=x+(g[5]-g[7]*.5f-3)*scale;
            float bottom=y-h*.5f+(g[6]-g[4]-3)*scale;
            m.panel(tint,left,bottom,z,(g[3]+6)*scale,(g[4]+6)*scale,
                    (g[1]-3)/512,1-(g[2]-3)/512,(g[1]+g[3]+3)/512,1-(g[2]+g[4]+3)/512);
        }
    }
}
