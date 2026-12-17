package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Vector3;
import org.junit.Test;

import static com.genius.drivers.rendering.LandscapeSettings.*;
import static org.junit.Assert.*;

public final class MeadowGrassTest {
    @Test public void allRingsUseDistinctSlotsAcrossNegativeAndPositiveBoundaries() {
        int r=MeadowGrass.RADIUS;
        assertTrue(r*MeadowGrass.SIDE>=MeadowGrass.radius(HIGH)+30);
        for (int x:new int[]{-250,-1,0,249}) for (int z:new int[]{-150,0,199}) {
            boolean[] seen=new boolean[MeadowGrass.SLOTS];
            for (int i=x-r;i<=x+r;i++) for (int j=z-r;j<=z+r;j++) {
                int slot=MeadowGrass.slot(i,j);
                assertFalse(seen[slot]);
                seen[slot]=true;
                assertEquals(slot,MeadowGrass.slot(i+MeadowGrass.SPAN,j-MeadowGrass.SPAN));
            }
            for (boolean present:seen) assertTrue(present);
        }
    }

    @Test public void levelsAreNestedForTheSameRootAndFadeContinuously() {
        for (int rank=0;rank<256;rank+=2) for (float projected:new float[]{53,180,300,500}) {
            float priorCard=0,priorBlade=0;
            for (int level=LOW;level<=HIGH;level++) {
                float card=MeadowGrass.cardEnd(level,rank,projected);
                float blade=MeadowGrass.bladeEnd(level,projected);
                assertTrue(card>=priorCard && blade>=priorBlade);
                assertTrue(card<=MeadowGrass.radius(level));
                assertEquals(rank<MeadowGrass.limit(level),card>0);
                if (level==LOW) assertEquals(0,blade,0);
                priorCard=card;
                priorBlade=blade;
            }
        }
        assertEquals(0,MeadowGrass.fade(0,0),0);
        for (float end:new float[]{6,13,38,68}) {
            float previous=1;
            for (int i=0;i<=110;i++) {
                float d=i*end/100;
                float current=MeadowGrass.fade(d*d,end);
                assertTrue(current>=0 && current<=previous && previous-current<.1f);
                previous=current;
            }
            assertEquals(0,previous,0);
        }
    }

    @Test public void projectionRespectsFovAndLimitsTheWorkingSetOnLargeDisplays() {
        float reference=CloseFoliage.projected(1080,58);
        assertEquals(974.2f,reference,.2f);
        assertEquals(reference,CloseFoliage.projected(2160,58),0);
        assertEquals(reference*.5f,CloseFoliage.projected(540,58),0);
        assertTrue(CloseFoliage.projected(1080,78)<reference);
    }

    @Test public void rootsKeepAbsolutePositionsSlopeAndIndependentStableRank() {
        MeadowGrass.Patch a=new MeadowGrass.Patch(),b=new MeadowGrass.Patch();
        a.prepare(-3,4,null);
        b.prepare(-3,4,null);
        for (int i=0;i<MeadowGrass.ROOTS;i++) {
            int seed=MeadowLattice.seed(i,-110);
            a.root(-51,23,84,.12f,.16f,.19f,.38f,.7f,.32f,seed);
            b.root(-51,23,84,.12f,.16f,.19f,.38f,.7f,.32f,seed);
            float[] v=a.roots;
            int k=i*GrassMesh.WORDS;
            assertEquals(-51,v[k],0);
            assertEquals(22.98f,v[k+1],.0001f);
            assertEquals(-84,v[k+2],0);
            assertTrue(v[k+3]>.2f && v[k+3]<.41f);
            assertEquals(-.12/Math.sqrt(.96),v[k+4],.0001);
            assertEquals(.16/Math.sqrt(.96),v[k+5],.0001);
            double width=Math.hypot(v[k+6],v[k+7]);
            assertTrue(width>.5 && width<.86);
            assertTrue(Float.isFinite(v[k+8]));
            int rank=(MeadowLattice.mix(seed^0x6f8073ad)>>>24)&254;
            assertEquals(rank,Float.floatToRawIntBits(v[k+8])>>>24);
        }
        assertArrayEquals(a.roots,b.roots,0);
        assertEquals(a.words,a.roots.length);
        assertEquals(23,a.low,0);
        assertEquals(23,a.high,0);
    }

    private static Vector3 point(GrassShapes mesh,int i) {
        int k=mesh.indices[i]*GrassShapes.STRIDE;
        float[] v=mesh.vertices;
        return new Vector3(v[k],v[k+1],v[k+2]);
    }

    @Test public void bothClumpsUseNondegenerateFacesAndPinnedRoots() {
        for (GrassShapes mesh:new GrassShapes[]{GrassShapes.cards(),GrassShapes.blades()}) {
            int roots=0,tips=0;
            for (int i=0;i<mesh.indices.length;i+=3) {
                Vector3 a=point(mesh,i),b=point(mesh,i+1),c=point(mesh,i+2);
                assertTrue(b.sub(a).crs(c.sub(a)).len2()>1e-12f);
            }
            for (int k=0;k<mesh.vertices.length;k+=GrassShapes.STRIDE) {
                float[] v=mesh.vertices;
                assertTrue(v[k+6]>=0 && v[k+6]<=1 && v[k+7]>=0 && v[k+7]<=1);
                if (v[k+7]==1) {
                    assertEquals(0,v[k+1],0);
                    assertTrue(Math.hypot(v[k],v[k+2])<.47);
                    roots++;
                } else assertTrue(v[k+1]>0);
                if (v[k+7]==0) tips++;
            }
            assertTrue(roots>=6 && tips>=6);
        }
        assertArrayEquals(GrassShapes.blades().vertices,GrassShapes.blades().vertices,0);
        assertArrayEquals(GrassShapes.cards().indices,GrassShapes.cards().indices);
    }

    @Test public void fadedAndFullyBentGrassStayInsideTheirRejectionSphere() {
        for (boolean blades:new boolean[]{false,true}) {
            float[] v=(blades?GrassShapes.blades():GrassShapes.cards()).vertices;
            for (int i=0;i<=48;i++) {
                float h=i*.01f;
                double w=Math.min(1,h/.16),t=Math.min(1,h/.28);
                w=w*w*(3-2*w);
                t=t*t*(3-2*t);
                for (int k=0;k<v.length;k+=GrassShapes.STRIDE) {
                    double spread=Math.hypot(v[k],v[k+2])*1.13*w;
                    double tip=t*(1-v[k+7])*(1-v[k+7]);
                    double push=.23*tip*(1-.82*tip)+.44*tip;
                    double y=.56*spread+Math.max(.31*tip,h*v[k+1]+.01*tip);
                    assertTrue(Math.hypot(spread+push,y)<=GrassVisibility.radius(h,blades)+1e-6);
                }
            }
        }
    }

    @Test public void patchEdgesRespectOriginalSphereAndTemporalJitter() {
        PerspectiveCamera camera=new PerspectiveCamera();
        camera.viewportWidth=camera.viewportHeight=320;
        camera.fieldOfView=90;
        camera.update(false);
        float s=(float)Math.sqrt(.5);
        camera.frustum.planes[3].set(-s,0,-s,0);
        GrassVisibility v=new GrassVisibility();
        v.begin(camera);
        v.patch(camera,60,0,-60,0);
        assertTrue(v.visible(60.16f,0,-60,.001f,false));
        assertFalse(v.visible(61.45f,0,-60,.001f,false));
        assertTrue(v.visible(61.45f,0,-60,.4f,true));
        assertFalse(v.visible(61.9f,0,-60,.4f,true));
    }

    @Test public void coverageMipsRetainTintAndDoNotBleedAcrossAtlasEdges() {
        int[] mixed={0x00ff00ff,0xff000000,0xff000000,0xff000000};
        assertEquals(0x00ff0040,LeafMips.half(mixed,2,2)[0]);
        int[] rgba=GrassShapes.atlas();
        assertArrayEquals(rgba,GrassShapes.atlas());
        int w=GrassShapes.WIDTH,h=GrassShapes.TILE;
        float target=LeafMips.coverage(rgba);
        assertTrue(target>.12f && target<.65f);
        for (int x=0;x<w;x++) {
            assertEquals(0,rgba[x]&255);
            if (x%h==0 || x%h==h-1)
                for (int y=0;y<h;y++) assertEquals(0,rgba[y*w+x]&255);
        }
        while (w>1 || h>1) {
            rgba=LeafMips.half(rgba,w,h);
            float gain=LeafMips.multiplier(rgba,target);
            assertTrue(gain>=.79f && gain<1.48f);
            int count=0;
            for (int pixel:rgba) if (Math.round((pixel&255)*gain)>=115) count++;
            float newError=Math.abs((float)count/rgba.length-target);
            assertTrue(newError<=Math.abs(LeafMips.coverage(rgba)-target)+.001f);
            w=Math.max(1,w/2);
            h=Math.max(1,h/2);
        }
    }
}
