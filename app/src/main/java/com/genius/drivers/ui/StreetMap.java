package com.genius.drivers.ui;

import com.badlogic.gdx.utils.BinaryHeap;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;

/** Worker-owned road graph. A destination search supplies every subsequent start, including wrong turns. */
final class StreetMap {
    private static final int BLOCK=4;
    private final float left,top,span;
    private final int columns,rows;
    private final int[] offsets;
    private final Point[] grid;
    private final ArrayList<Point> points=new ArrayList<>();
    private final BinaryHeap<Point> queue=new BinaryHeap<>();
    private float pinX,pinZ;
    private Point goal;
    private Point[] corridor;
    private float corridorLeft=Float.POSITIVE_INFINITY;

    static final class Point extends BinaryHeap.Node {
        final int cell;
        final float x,z,edge;
        float y=Float.NaN;
        private int roads;
        private Point lower,next,previousOnRoad,nextOnRoad;
        private float cost;
        private boolean visited;

        private Point(int cell,float x,float z,float edge) {
            super(0);
            this.cell=cell;
            this.x=x;
            this.z=z;
            this.edge=edge;
        }

        float distance2(float px,float py,float pz) {
            float dx=x-px,dz=z-pz,dy=Float.isNaN(y) || Float.isNaN(py)?0:y-py;
            return dx*dx+dz*dz+4*dy*dy;
        }
    }

    /** Choose a point inside the pavement in each 4 x 4 block of the minimap distance field.
     * A one-cell border keeps all eight neighbour lookups inside the grid. */
    StreetMap(ByteBuffer field,int width,int height,float left,float top,float step) {
        this.left=left;
        this.top=top;
        span=step*BLOCK;
        if (width%BLOCK!=0 || height%BLOCK!=0 || field.remaining()!=width*height)
            throw new IllegalArgumentException("Road field dimensions");
        columns=width/BLOCK+2;
        rows=height/BLOCK+2;
        grid=new Point[columns*rows];
        offsets=new int[]{-columns-1,-columns,-columns+1,-1,1,columns-1,columns,columns+1};
        byte[] strip=new byte[width*BLOCK];
        ByteBuffer pixels=field.duplicate();
        for (int row=0;row<height;row+=BLOCK) {
            pixels.get(strip);
            for (int col=0;col<width;col+=BLOCK) {
                int depth=128,x=0,z=0;
                for (int j=0;j<BLOCK;j++) for (int i=0;i<BLOCK;i++) {
                    int value=strip[j*width+col+i]&255;
                    if (value<depth) { depth=value; x=i; z=j; }
                }
                if (depth==128) continue;
                int cell=(row/BLOCK+1)*columns+col/BLOCK+1;
                // Add a small cost on the outer four metres to avoid hugging verges on bends.
                float edge=Math.max(0,depth-112)/64f;
                Point p=new Point(cell,left+(col+x+.5f)*step,top-(row+z+.5f)*step,edge);
                grid[cell]=p;
                points.add(p);
            }
        }
        // Reject diagonal shortcuts over gaps between streets. Allow small seams between meshes.
        for (int i=0;i<points.size();i++) {
            Point p=points.get(i);
            for (int k=0;k<4;k++) {
                Point q=grid[p.cell+offsets[k]];
                if (q==null) continue;
                boolean road=true;
                for (int j=1;j<=3;j++) {
                    int x=(int)((p.x-left+(q.x-p.x)*(.25f*j))/step);
                    int z=(int)((top-p.z+(p.z-q.z)*(.25f*j))/step);
                    if ((field.get(field.position()+z*width+x)&255)>136) { road=false; break; }
                }
                if (road) {
                    p.roads|=1<<k;
                    q.roads|=1<<(7-k);
                }
            }
        }
    }

    /** The surveyed route has junctions only at the two ends. Raster neighbours would
     * connect stacked switchbacks and let directions cut across the mountainside. */
    void connect(ByteBuffer navigation) {
        if (corridor!=null) throw new IllegalStateException("Corridor already connected");
        ByteBuffer data=navigation.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        if (data.remaining()<8 || data.getInt()!=0x3156414e) // NAV1
            throw new IllegalArgumentException("Navigation version");
        int count=data.getInt();
        if (count<2 || data.remaining()%12!=0 || data.remaining()/12!=count)
            throw new IllegalArgumentException("Navigation length");
        Point[] road=new Point[count];
        float west=Float.POSITIVE_INFINITY;
        for (int i=0;i<count;i++) {
            float x=data.getFloat(),y=data.getFloat(),z=data.getFloat();
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z))
                throw new IllegalArgumentException("Invalid navigation station");
            Point p=road[i]=new Point(-1,x,z,0);
            p.y=y;
            west=Math.min(west,x);
            if (i>0) {
                Point prior=road[i-1];
                if (prior.distance2(x,y,z)>64) throw new IllegalArgumentException("Gap in road");
                prior.nextOnRoad=p;
                p.previousOnRoad=prior;
            }
        }
        Point first=road[0],last=road[count-1];
        Point a=entrance(first),b=entrance(last);
        if (a==b) throw new IllegalArgumentException("Overlapping entrances");
        first.previousOnRoad=a;
        a.nextOnRoad=first;
        last.nextOnRoad=b;
        b.previousOnRoad=last;
        corridor=road;
        corridorLeft=west;
        java.util.Collections.addAll(points,road);
        goal=null;
    }

    private Point entrance(Point end) {
        Point p=nearest(end.x,end.y,end.z,false);
        if (p==null || p.distance2(end.x,end.y,end.z)>4*span*span)
            throw new IllegalArgumentException("Entrance misses the existing road");
        return p;
    }

    /** Keep distinct driving surfaces where the same map texel covers a bridge and the road below. */
    void heights(float[] triangles) {
        for (int i=0;i<triangles.length;i+=9) {
            float x=triangles[i],y=triangles[i+1],z=triangles[i+2];
            float ax=triangles[i+3]-x,ay=triangles[i+4]-y,az=triangles[i+5]-z;
            float bx=triangles[i+6]-x,by=triangles[i+7]-y,bz=triangles[i+8]-z;
            float up=az*bx-ax*bz,nx=ay*bz-az*by,nz=ax*by-ay*bx;
            if (up<=0 || up*up<3*(nx*nx+nz*nz)) continue;
            int minX=Math.max(1,1+(int)((x+Math.min(0,Math.min(ax,bx))-left)/span));
            int maxX=Math.min(columns-2,1+(int)((x+Math.max(0,Math.max(ax,bx))-left)/span));
            int minZ=Math.max(1,1+(int)((top-z-Math.max(0,Math.max(az,bz)))/span));
            int maxZ=Math.min(rows-2,1+(int)((top-z-Math.min(0,Math.min(az,bz)))/span));
            for (int r=minZ;r<=maxZ;r++) for (int c=minX;c<=maxX;c++) {
                Point p=grid[r*columns+c];
                if (p==null) continue;
                float dx=p.x-x,dz=p.z-z;
                float a=dz*bx-dx*bz,b=dx*az-dz*ax;
                if (a<0 || b<0 || a+b>up) continue;
                float level=y+(a*ay+b*by)/up;
                if (Float.isNaN(p.y)) p.y=level;
                else if (Math.abs(level-p.y)>4 && p.lower==null) {
                    Point below=new Point(p.cell,p.x,p.z,p.edge);
                    below.y=Math.min(level,p.y);
                    p.y=Math.max(p.y,level);
                    below.roads=p.roads;
                    p.lower=below;
                    points.add(below);
                }
            }
        }
    }

    private Point nearest(float x,float y,float z,boolean reachable) {
        Point best=null;
        float d=Float.POSITIVE_INFINITY;
        // Normal driving only needs the local cells. If the nearest candidate is
        // within two blocks, no point outside this five-block square can beat it.
        int col=1+(int)Math.floor((x-left)/span),row=1+(int)Math.floor((top-z)/span);
        for (int r=Math.max(1,row-2);r<=Math.min(rows-2,row+2);r++) {
            for (int c=Math.max(1,col-2);c<=Math.min(columns-2,col+2);c++) {
                for (Point p=grid[r*columns+c];p!=null;p=p.lower) {
                    if (reachable && !p.visited) continue;
                    float next=p.distance2(x,y,z);
                    if (next<d) { best=p; d=next; }
                }
            }
        }
        if (x>=corridorLeft-2*span) {
            for (Point p:corridor) {
                if (reachable && !p.visited) continue;
                float next=p.distance2(x,y,z);
                if (next<d) { best=p; d=next; }
            }
        }
        if (d<=4*span*span) return best;
        // The vehicle or the pin may be well away from the road network.
        for (int i=0;i<points.size();i++) {
            Point p=points.get(i);
            if (reachable && !p.visited) continue;
            float next=p.distance2(x,y,z);
            if (next<d) { best=p; d=next; }
        }
        return best;
    }

    private void visit(Point p,Point q) {
        if (q.visited) return;
        float dx=q.x-p.x,dz=q.z-p.z;
        float distance=(float)Math.sqrt(dx*dx+dz*dz);
        if (Math.abs(q.y-p.y)>Math.min(4,1.2f+.27f*distance)) return;
        float cost=p.cost+distance*(1+p.edge+q.edge);
        if (cost>=q.cost) return;
        if (q.next==null) queue.add(q,cost);
        else queue.setValue(q,cost);
        q.next=p;
        q.cost=cost;
    }

    private void search(Point end) {
        for (int i=0;i<points.size();i++) {
            Point p=points.get(i);
            p.visited=false;
            p.cost=Float.POSITIVE_INFINITY;
            p.next=null;
        }
        end.cost=0;
        queue.add(end,0);
        while (queue.notEmpty()) {
            Point p=queue.pop();
            p.visited=true;
            if (p.previousOnRoad!=null) visit(p,p.previousOnRoad);
            if (p.nextOnRoad!=null) visit(p,p.nextOnRoad);
            if (p.roads==0) continue;
            for (int k=0;k<offsets.length;k++) {
                if ((p.roads&(1<<k))==0) continue;
                for (Point q=grid[p.cell+offsets[k]];q!=null;q=q.lower) visit(p,q);
            }
        }
    }

    /** Returned points are in travel order. Only their immutable X and Z cross to the HUD. */
    Point[] route(float x,float y,float z,float destinationX,float destinationZ) {
        Point start=nearest(x,y,z,false);
        if (start==null) return new Point[0];
        if (goal==null || destinationX!=pinX || destinationZ!=pinZ || !start.visited) {
            pinX=destinationX;
            pinZ=destinationZ;
            goal=nearest(pinX,Float.NaN,pinZ,false);
            search(goal);
            if (!start.visited) {
                // A pin may lie on a disconnected strip. Finish on the closest reachable pavement.
                search(start);
                goal=nearest(pinX,Float.NaN,pinZ,true);
                search(goal);
            }
        }
        int count=0;
        for (Point p=start;p!=null;p=p.next) count++;
        Point[] route=new Point[count];
        for (int i=0;i<count;i++) { route[i]=start; start=start.next; }
        return route;
    }
}
