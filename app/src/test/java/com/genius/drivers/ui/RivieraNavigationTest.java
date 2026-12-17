package com.genius.drivers.ui;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.ui.RegionalAtlas.Sheet;

import org.junit.Test;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.Assert.*;

public final class RivieraNavigationTest {
    private static FileHandle asset(String path) {
        File file=new File("src/main/assets",path);
        return new FileHandle(file.isFile() ? file : new File("app",file.getPath()));
    }

    private static ByteBuffer navigation(String region) {
        return ByteBuffer.wrap(asset(region+"/navigation.bin").readBytes()).order(ByteOrder.LITTLE_ENDIAN);
    }

    @Test public void mapOpensOnTheCorrectSideOfEachBoundaryAndZoomKeepsThePin() {
        assertEquals(Sheet.WORLD,Sheet.at(4999,-3000,true,true));
        assertEquals(Sheet.ALPS,Sheet.at(5000,-3000,true,true));
        assertEquals(Sheet.RIVIERA,Sheet.at(8420,-3001,true,true));
        assertEquals(Sheet.RIVIERA,Sheet.at(-3456,-3001,true,true));
        assertEquals(Sheet.WORLD,Sheet.at(8420,-3001,false,false));
        assertEquals(Sheet.ALPS,Sheet.at(8420,-3001,true,false));
        MapWaypoint pin=new MapWaypoint();
        EventMap.MapViewport viewport=new EventMap.MapViewport();
        viewport.sheet=Sheet.RIVIERA;
        for (float x:new float[]{-7999,-4000,0,4512,11999}) for (float z:new float[]{-3010,-6240,-11999}) {
            viewport.sheet.pin(pin,viewport.sheet.u(x),viewport.sheet.v(z));
            assertTrue(pin.active);
            assertEquals(x,pin.x,.002f);
            assertEquals(z,pin.z,.002f);
        }
        for (int i=1;i<=3;i++) {
            viewport.change(1);
            viewport.focus(.5f,.5f);
            viewport.move(100,-50);
            assertEquals(.5f-100/viewport.width(0),viewport.u,.0001f);
            assertEquals(.5f+50/(viewport.width(0)*10500f/20800f),viewport.v,.0001f);
        }
    }

    private static float[] vertex(ByteBuffer b,int offset) {
        return new float[]{b.getFloat(offset),b.getFloat(offset+4),b.getFloat(offset+8)};
    }

    private static void entrance(byte[] raster,float[] xyz) {
        int x=(int)((xyz[0]-MinimapProjection.LEFT)/MinimapProjection.TEXEL);
        int z=(int)((MinimapProjection.TOP-xyz[2])/MinimapProjection.TEXEL);
        raster[z*4096+x]=100;
    }

    @Test public void everyStopAndEveryEntranceCanRouteToEveryOtherInBothDirections() {
        ByteBuffer alps=navigation("alpine"),riviera=navigation("riviera");
        assertEquals(4,riviera.getInt(12));
        // Give each of the original joins its own isolated pavement patch. A
        // missed join cannot silently succeed by routing to a neighbouring gate.
        byte[] raster=new byte[4096*3072];
        Arrays.fill(raster,(byte)255);
        entrance(raster,vertex(alps,8));
        entrance(raster,vertex(alps,alps.limit()-12));
        ArrayList<float[]> places=new ArrayList<>();
        for (float[] road:new float[][]{{-3456,97.705f,-2717.82f},{843,109.952f,-2885.34f},
                {3653,163.709f,-2804.84f}}) {
            entrance(raster,road);
            places.add(road);
        }
        places.add(new float[]{8420,102.67f,-2094.748f});
        places.add(new float[]{7123.2085f,71.158f,1461.7018f});
        int west=16;
        for (int i=1;i<riviera.getInt(4);i++)
            if (riviera.getFloat(16+i*12)<riviera.getFloat(west)) west=16+i*12;
        assertTrue(riviera.getFloat(west)< -7400);
        places.add(vertex(riviera,west));
        StreetMap map=new StreetMap(ByteBuffer.wrap(raster),4096,3072,
                MinimapProjection.LEFT,MinimapProjection.TOP,MinimapProjection.TEXEL);
        map.connect(alps);
        map.connectRegion(riviera);
        JsonValue rows=new JsonReader().parse(asset("riviera/sites.json"));
        assertEquals(7,rows.size);
        for (JsonValue row:rows) {
            RegionalAtlas.Site site=new RegionalAtlas.Site(row);
            float[] p=site.pose;
            assertEquals(Sheet.RIVIERA,Sheet.at(p[0],p[2],true,true));
            assertTrue(p[1]>9);
            assertTrue(Math.abs(p[3])<=180);
            places.add(p);
        }
        for (float[] b:places) for (float[] a:places) if (a!=b) {
            StreetMap.Point[] route=map.route(a[0],a[1],a[2],b[0],b[2]);
            assertTrue(route.length>1);
            StreetMap.Point first=route[0],last=route[route.length-1];
            assertTrue(Math.hypot(first.x-a[0],first.z-a[2])<4);
            assertTrue(Math.hypot(last.x-b[0],last.z-b[2])<4);
            for (int i=1;i<route.length;i++) {
                StreetMap.Point p=route[i-1],q=route[i];
                assertTrue(Math.hypot(p.x-q.x,p.z-q.z)<9);
            }
        }
    }

    @Test public void singleChannelMinimapBoundsCoverAllGpsStationsIncludingCarriageways() {
        ByteBuffer roads=ByteBuffer.wrap(asset("riviera/roads.png").readBytes());
        assertEquals(0x89504e470d0a1a0aL,roads.getLong(0));
        assertEquals(0x49484452,roads.getInt(12)); // IHDR
        assertEquals(8,roads.get(24));
        assertEquals(0,roads.get(25)); // grayscale, uploaded as alpha
        int width=roads.getInt(16),height=roads.getInt(20);
        assertTrue(width<=4096 && height<=4096);
        ByteBuffer graph=navigation("riviera");
        int n=graph.getInt(4);
        for (int i=0;i<n;i++) {
            float x=graph.getFloat(16+i*12),z=graph.getFloat(24+i*12);
            int u=(int)((x-MinimapProjection.RIVIERA_LEFT)/MinimapProjection.RIVIERA_DX);
            int v=(int)((MinimapProjection.RIVIERA_TOP-z)/MinimapProjection.RIVIERA_DZ);
            assertTrue(u>0 && u<width-1 && v>0 && v<height-1);
        }
    }

    private static ByteBuffer dividedStreet() {
        // The first four stations form a directed loop. Station 4 is an undivided side road.
        ByteBuffer b=ByteBuffer.allocate(16+5*12+5*8+4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x3256414e).putInt(5).putInt(5).putInt(1);
        for (float[] p:new float[][]{{4,0},{8,0},{8,4},{4,4},{12,0}})
            b.putFloat(p[0]).putFloat(0).putFloat(p[1]);
        for (int i=0;i<4;i++) b.putInt(i).putInt(~((i+1)%4));
        b.putInt(1).putInt(4).putInt(0);
        b.flip();
        return b;
    }

    @Test public void dividerPreventsWrongWayTurnAndBadFileDoesNotModifyOriginalMap() {
        StreetMap map=new StreetMap(ByteBuffer.wrap(new byte[16]),4,4,-.5f,.5f,1);
        ByteBuffer bad=dividedStreet();
        bad.putInt(bad.limit()-4,5);
        assertThrows(IllegalArgumentException.class,()->map.connectRegion(bad));
        assertEquals(1,map.route(0,0,0,8,4).length);
        map.connectRegion(dividedStreet());
        assertEquals(2,map.route(4,0,0,8,0).length);
        StreetMap.Point[] reverse=map.route(8,0,0,4,0);
        assertEquals(4,reverse.length);
        assertEquals(4,reverse[1].z,.001f);
        assertEquals(4,map.route(0,0,0,12,0).length);
        assertEquals(6,map.route(12,0,0,0,0).length);
    }
}
