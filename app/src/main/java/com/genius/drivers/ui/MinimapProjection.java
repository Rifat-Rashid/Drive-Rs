package com.genius.drivers.ui;

import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.world.DriveView;

/** Heading-up HUD in a 720-high viewport. Physics positions are in metres, +Z north. */
final class MinimapProjection {
    static final float RADIUS=88, EXTENT=104;
    static final float TEXEL=2.375f, LEFT=-4736, TOP=4160;
    static final float WIDTH=4096*TEXEL, HEIGHT=3072*TEXEL;
    static final float ALPINE_LEFT=4700, ALPINE_TOP=2200, ALPINE_TEXEL=2;
    static final float RIVIERA_LEFT=-8240, RIVIERA_TOP=-1792;
    static final float RIVIERA_DX=5, RIVIERA_DZ=3;
    float x, y, scale, range, east, north=1;
    float waypointX, waypointY;

    static float u(float worldX) { return (worldX-LEFT)/WIDTH; }
    static float v(float worldZ) { return (TOP-worldZ)/HEIGHT; }

    private void layout(float width) {
        // Make room below the steering cluster even on extra-wide phones.
        DriveView.Control key=DriveView.Control.RIGHT;
        float pedals=key.canvas().scale(width,720);
        float gap=720-pedals*(key.centerY(720/pedals)+key.height*360);
        scale=Math.max(0,Math.min(Math.min(1,width/1120),gap/(2*EXTENT+10)));
        x=(EXTENT+10)*scale;
        y=(EXTENT+5)*scale;
    }

    /** Hit the circular dial including its rim and north tab, never its square corners. */
    boolean hit(float px,float py,float width) {
        layout(width);
        float dx=px-x,dy=py-y,r=(RADIUS+11)*scale;
        return r>0 && dx*dx+dy*dy<=r*r;
    }

    void update(float width,VehicleState state) {
        layout(width);
        // The original overhead camera looks down at a horizontal plane at Y=5.
        range=Math.max(300,(state.y+720-5)*.57735027f);
        float dx=2*(state.qx*state.qz+state.qw*state.qy);
        float dz=1-2*(state.qx*state.qx+state.qy*state.qy);
        float length=(float)Math.sqrt(dx*dx+dz*dz);
        // At vertical pitch there is no horizontal heading. Retain the last valid one.
        if (length>.001f) {
            east=dx/length;
            north=dz/length;
        }
    }

    float right(float dx,float dz) { return (north*dx-east*dz)*RADIUS/range; }
    float ahead(float dx,float dz) { return (east*dx+north*dz)*RADIUS/range; }

    /** Every marker moved inward to clear the rim gets a bearing cue. */
    boolean projectWaypoint(float dx,float dz) {
        waypointX=right(dx,dz);
        waypointY=ahead(dx,dz);
        float distance=(float)Math.sqrt(waypointX*waypointX+waypointY*waypointY);
        float limit=RADIUS-24;
        if (distance>limit) {
            waypointX*=limit/distance;
            waypointY*=limit/distance;
        }
        return distance>limit;
    }
}
