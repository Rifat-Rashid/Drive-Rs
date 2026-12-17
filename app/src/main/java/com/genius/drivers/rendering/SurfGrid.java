package com.genius.drivers.rendering;

/** Index ranges for the ocean and the overhead wash. During contact only,
 * replace the central 14 by 14 cells with a stitched quarter-metre patch.
 * The two choices share every boundary vertex and the rest of the sea. */
final class SurfGrid {
    static final int RADIUS=100, SIDE=2*RADIUS+1;
    static final int COARSE=(SIDE-1)*(SIDE-1)*6, WASH=92*(SIDE-1)*6;
    static final int PATCH=14, INNER=PATCH*PATCH*6;
    private static final int SUB=8, N=PATCH*SUB;
    static final int FINE=N*N*6;
    final float[] xy=new float[(SIDE*SIDE+(N-1)*(N-1))*2];
    final short[] triangles=new short[COARSE+FINE];

    SurfGrid() {
        int center=0, middle=INNER, far=WASH;
        for (int j=0;j<SIDE;j++) for (int i=0;i<SIDE;i++) {
            int a=j*SIDE+i;
            int x=i-RADIUS,z=j-RADIUS;
            xy[2*a]=CoastalWater.coordinate(x);
            xy[2*a+1]=CoastalWater.coordinate(z);
            if (i+1==SIDE || j+1==SIDE) continue;
            int p;
            if (x>=-PATCH/2 && x<PATCH/2 && z>=-PATCH/2 && z<PATCH/2) {
                p=center;
                center+=6;
            } else if (z>=-46 && z<46) {
                p=middle;
                middle+=6;
            } else {
                p=far;
                far+=6;
            }
            cell(p,a,a+1,a+SIDE,a+SIDE+1);
        }
        int p=COARSE;
        for (int j=0;j<N;j++) for (int i=0;i<N;i++) {
            int a=index(i,j);
            if (i>0 && j>0) {
                xy[2*a]=2f*i/SUB-PATCH;
                xy[2*a+1]=2f*j/SUB-PATCH;
            }
            cell(p,a,index(i+1,j),index(i,j+1),index(i+1,j+1));
            p+=6;
        }
    }

    private void cell(int p,int a,int b,int c,int d) {
        triangles[p]=(short)a;
        triangles[p+1]=(short)b;
        triangles[p+2]=(short)c;
        triangles[p+3]=(short)b;
        triangles[p+4]=(short)d;
        triangles[p+5]=(short)c;
    }

    // Collapse only the outside edge of a fan. Round toward the end of its
    // parent triangle so no triangle straddles the coarse diagonal.
    private static int index(int i,int j) {
        if (i>0 && i<N && j>0 && j<N) return SIDE*SIDE+(j-1)*(N-1)+i-1;
        int x=(i+(j==N ? SUB-1 : 0))/SUB;
        int z=(j+(i==N ? SUB-1 : 0))/SUB;
        return (RADIUS-PATCH/2+z)*SIDE+RADIUS-PATCH/2+x;
    }
}
