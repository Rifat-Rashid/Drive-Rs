package com.genius.drivers.rendering;

import org.junit.Test;
import static org.junit.Assert.*;

public final class SurfGridTest {
    private final SurfGrid mesh=new SurfGrid();

    @Test public void eachFineTriangleStaysOnOneParentAndFillsItExactly() {
        int n=SurfGrid.PATCH;
        float[] area=new float[n*n*2];
        assertTrue(mesh.xy.length/2<65536);
        for (int k=SurfGrid.COARSE;k<mesh.triangles.length;k+=3) {
            int a=(mesh.triangles[k]&65535)*2,b=(mesh.triangles[k+1]&65535)*2,c=(mesh.triangles[k+2]&65535)*2;
            if (a==b || b==c || c==a) continue; // Collapsed outside edges of stitching fans.
            float[] p=mesh.xy;
            float twice=(p[b]-p[a])*(p[c+1]-p[a+1])-(p[b+1]-p[a+1])*(p[c]-p[a]);
            assertTrue(twice>0);
            int x=(int)Math.floor((p[a]+p[b]+p[c])/6f);
            int z=(int)Math.floor((p[a+1]+p[b+1]+p[c+1])/6f);
            boolean low=p[a]+p[b]+p[c]+p[a+1]+p[b+1]+p[c+1]<=6*(x+z+1);
            for (int i=0;i<3;i++) {
                int v=2*(mesh.triangles[k+i]&65535);
                float u=p[v]-2*x,w=p[v+1]-2*z;
                assertTrue(u>=0 && w>=0 && u<=2 && w<=2);
                assertTrue(low ? u+w<=2 : u+w>=2);
                if (Math.abs(p[v])==n || Math.abs(p[v+1])==n)
                    assertTrue(v/2<SurfGrid.SIDE*SurfGrid.SIDE);
            }
            area[2*((z+n/2)*n+x+n/2)+(low?0:1)]+=.5f*twice;
        }
        for (float a:area) assertEquals(2,a,0);
    }

    @Test public void coarseAndWashDrawRangesOmitExactlyTheReplacedCells() {
        int n=SurfGrid.SIDE-1;
        boolean[] used=new boolean[n*n];
        for (int k=0;k<SurfGrid.COARSE;k+=6) {
            int v=mesh.triangles[k]&65535;
            int i=v%SurfGrid.SIDE,j=v/SurfGrid.SIDE;
            assertFalse(used[j*n+i]);
            used[j*n+i]=true;
            int x=i-SurfGrid.RADIUS,z=j-SurfGrid.RADIUS;
            int r=SurfGrid.PATCH/2;
            assertEquals(x>=-r && x<r && z>=-r && z<r,k<SurfGrid.INNER);
            assertEquals(z>=-46 && z<46,k<SurfGrid.WASH);
        }
        for (boolean covered:used) assertTrue(covered);
    }
}
