package com.genius.drivers.ui;

/** A free-roam destination in simulation metres, independent of the map's zoom and heading. */
final class MapWaypoint {
    static final float WIDTH=14280, HEIGHT=WIDTH/2, CENTER_X=-737.6f, CENTER_Z=488;
    boolean active;
    float x,z;
    private final StringBuilder distance=new StringBuilder(12);

    void place(float px,float py,float left,float bottom,float mapWidth) {
        float metres=WIDTH/mapWidth;
        x=CENTER_X+(px-left-mapWidth*.5f)*metres;
        z=CENTER_Z+(py-bottom-mapWidth*.25f)*metres;
        active=true;
    }

    CharSequence distance(float carX,float carZ,boolean metric) {
        float dx=carX-x,dz=carZ-z;
        float metres=(float)Math.sqrt(dx*dx+dz*dz);
        distance.setLength(0);
        if (metric && metres<999.5f) return distance.append(Math.round(metres)).append(" m");
        if (!metric && metres<161) return distance.append(Math.round(metres/.3048f)).append(" ft");
        int tenths=Math.round(metres/(metric?100f:160.9344f));
        return distance.append(tenths/10).append('.').append(tenths%10).append(metric?" km":" mi");
    }
}
