package com.genius.drivers.ui;

import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import static org.junit.Assert.*;

public final class StreetMapTest {
    /** Each # is a four-metre square of pavement. The first is centred at world (0,0). */
    private static StreetMap streets(String... rows) {
        int w=rows[0].length()*4,h=rows.length*4;
        byte[] data=new byte[w*h];
        Arrays.fill(data,(byte)255);
        for (int j=0;j<h;j++) for (int i=0;i<w;i++) {
            if (rows[j/4].charAt(i/4)=='#')
                data[j*w+i]=(byte)(i%4==1 && j%4==1?100:116);
        }
        return new StreetMap(ByteBuffer.wrap(data),w,h,-1.5f,1.5f,1);
    }

    private static void at(StreetMap.Point point,float x,float z) {
        assertEquals(x,point.x,.001);
        assertEquals(z,point.z,.001);
    }

    @Test public void followsTheBendWhenTheDestinationIsAcrossAGap() {
        StreetMap map=streets("#...#","#...#","#...#","#####");
        StreetMap.Point[] path=map.route(-1,0,1,18,1);
        at(path[0],0,0);
        at(path[path.length-1],16,0);
        boolean bottom=false;
        for (StreetMap.Point p:path) {
            if (p.x==8 && p.z==-12) bottom=true;
            assertTrue(p.z==-12 || p.x==0 || p.x==16);
        }
        assertTrue(bottom);
    }

    @Test public void shortPathWorksInBothDirectionsAndStopsAtTheDestination() {
        StreetMap map=streets("##");
        StreetMap.Point[] out=map.route(0,0,0,4,0);
        StreetMap.Point[] back=map.route(4,0,0,0,0);
        assertEquals(2,out.length);
        assertEquals(2,back.length);
        assertSame(out[1],back[0]);
        assertSame(out[0],back[1]);
        assertEquals(1,map.route(0,0,0,0,0).length);
        assertEquals(0,streets("..").route(0,0,0,20,0).length);
    }

    @Test public void usesShorterStreetThenReroutesAfterAWrongTurnOrMovedPin() {
        StreetMap map=streets("#####","#...#","#...#","#####");
        StreetMap.Point[] first=map.route(0,0,0,16,0);
        assertEquals(5,first.length);
        for (StreetMap.Point p:first) assertEquals(0,p.z,.001);
        StreetMap.Point[] progressed=map.route(8,0,0,16,0);
        assertEquals(3,progressed.length);
        assertSame(first[2],progressed[0]);
        StreetMap.Point[] wrongTurn=map.route(12,0,-12,16,0);
        at(wrongTurn[0],12,-12);
        assertEquals(16,wrongTurn[1].x,.001);
        assertSame(first[4],wrongTurn[wrongTurn.length-1]);
        StreetMap.Point[] changed=map.route(12,0,-12,-1,-13);
        at(changed[1],8,-12);
        at(changed[changed.length-1],0,-12);
    }

    @Test public void disconnectedDestinationEndsOnTheClosestReachableStreet() {
        StreetMap map=streets("###...##");
        StreetMap.Point[] path=map.route(0,0,0,28,0);
        at(path[path.length-1],8,0);
        StreetMap.Point[] afterTravel=map.route(24,0,0,28,0);
        at(afterTravel[afterTravel.length-1],28,0);
    }

    private static float[] surface(float x,float z,float right,float north,float y) {
        return new float[]{x,y,z, x,y,north, right,y,north,
                           x,y,z, right,y,north, right,y,z};
    }

    @Test public void anOverpassIsNotATurnAndHeightChoosesTheStartingRoad() {
        StreetMap map=streets("..#..","..#..","#####","..#..","..#..");
        map.heights(surface(7,-17,9,1,0));
        map.heights(surface(-1,-9,17,-7,10));
        StreetMap.Point[] below=map.route(8,0,0,16,-8);
        at(below[below.length-1],8,-8);
        assertEquals(0,below[below.length-1].y,.001);
        StreetMap.Point[] above=map.route(8,10,-8,16,-8);
        assertEquals(3,above.length);
        assertEquals(10,above[0].y,.001);
        at(above[above.length-1],16,-8);
    }

    private static ByteBuffer corridor(float... xyz) {
        ByteBuffer data=ByteBuffer.allocate(8+4*xyz.length).order(ByteOrder.LITTLE_ENDIAN);
        data.putInt(0x3156414e).putInt(xyz.length/3);
        for (float value:xyz) data.putFloat(value);
        data.flip();
        return data;
    }

    @Test public void connectsBothGatesAndFollowsCloseSwitchbacksInTravelOrder() {
        StreetMap map=streets("##","..","..","..","##");
        map.connect(corridor(7,0,0, 11,0,0, 15,0,0, 19,0,0,
                19,0,-3, 15,0,-3, 11,0,-3, 11,0,-7, 11,0,-11, 11,0,-16, 7,0,-16));
        StreetMap.Point[] forward=map.route(0,0,0,0,-16);
        StreetMap.Point[] back=map.route(0,0,-16,0,0);
        assertEquals(15,forward.length);
        assertEquals(forward.length,back.length);
        for (int i=0;i<forward.length;i++) assertSame(forward[i],back[back.length-1-i]);
        StreetMap.Point[] bend=map.route(11,0,0,11,-3);
        assertEquals(6,bend.length);
        at(bend[2],19,0);
        at(bend[3],19,-3);
    }

    @Test public void brokenOptionalNavigationLeavesOriginalRouteIntact() {
        StreetMap map=streets("###");
        assertThrows(IllegalArgumentException.class,()->map.connect(corridor(0,0,0, 30,0,0)));
        assertThrows(IllegalArgumentException.class,()->map.connect(corridor(0,0,0, 3,Float.NaN,0)));
        ByteBuffer truncated=corridor(0,0,0, 3,0,0);
        truncated.limit(11);
        assertThrows(IllegalArgumentException.class,()->map.connect(truncated));
        StreetMap.Point[] route=map.route(0,0,0,8,0);
        assertEquals(3,route.length);
        at(route[2],8,0);
    }
}
