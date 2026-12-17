package com.genius.drivers.rendering;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.DriveCommand;
import com.genius.drivers.physics.VehicleConfig;
import com.genius.drivers.physics.VehicleState;
import com.genius.drivers.simulation.ActiveAero;
import com.genius.drivers.simulation.ActiveWing;
import com.genius.drivers.simulation.HuayraAero;
import com.genius.drivers.simulation.LaFerrariAero;

/** One actor's render-frame transforms. Passes may read them in any order after visibility testing. */
final class VehiclePose {
    static final int FIXED_HUB=8192;
    private static final int WING=16384, LIP=32768, STRUT=65536;
    private static final int FLAP_MASK=15<<17;

    final Matrix4 body=new Matrix4();
    final Vector3 position=new Vector3();
    final Quaternion rotation=new Quaternion();
    private final VehicleConfig config;
    private final Matrix4[] hubs,wheels,panels=matrices(4);
    private VehicleState state;
    private DriveCommand input;
    private ActiveAero aero;
    private long frame=Long.MIN_VALUE;
    // VehicleConfig allows up to 20 wheels. Each bit names a visual mount.
    private int hubsReady,wheelsReady,panelsReady;

    VehiclePose(VehicleConfig config) {
        this.config=config;
        hubs=matrices(config.count);
        wheels=matrices(config.count);
    }

    private static Matrix4[] matrices(int count) {
        Matrix4[] result=new Matrix4[count];
        for (int i=0;i<count;i++) result[i]=new Matrix4();
        return result;
    }

    void begin(long renderFrame,VehicleState s,DriveCommand command,ActiveAero active) {
        if (frame==renderFrame) return;
        frame=renderFrame;
        state=s;
        input=command;
        aero=active;
        hubsReady=wheelsReady=panelsReady=0;
        Coordinates.vector(position,s.x,s.y,s.z);
        Coordinates.rotation(rotation,s.qx,s.qy,s.qz,s.qw);
        body.set(position,rotation);
    }

    Matrix4 model(Geometry.Part part,int[] mounts) {
        if (part.mount==0) return aero==null ? body : panel(part.flags);
        // Parts at a given mount share a mesh pivot. Several visual mounts
        // may map to the same physics input, so key on the visual mount.
        int slot=part.mount-1;
        int bit=1<<slot;
        if ((hubsReady&bit)==0) {
            steer(hubs[slot],mounts[part.mount],part.pivot.x,part.pivot.z);
            hubsReady|=bit;
        }
        if ((part.flags&FIXED_HUB)!=0) return hubs[slot];
        if ((wheelsReady&bit)==0) {
            wheels[slot].set(hubs[slot]).rotateRad(Vector3.X,-state.spinRadians[mounts[part.mount]]);
            wheelsReady|=bit;
        }
        return wheels[slot];
    }

    private void steer(Matrix4 dst,int i,float x,float z) {
        float h=config.wheelY[i]-config.suspensionDistance[i]*(1-config.target[i])+state.jounce[i];
        dst.set(body).translate(x,h,z).rotate(Vector3.Y,-input.steerDegrees[i]);
    }

    // Replacements suppress all stock wheel and hub parts for this frame. Their
    // anchors are in physics-wheel order and are static in the showroom.
    Matrix4 replacement(int i,float[] anchor,boolean showroom,boolean mirror) {
        int bit=1<<i;
        Matrix4 wheel=wheels[i];
        if ((wheelsReady&bit)==0) {
            if (showroom) wheel.set(body).translate(anchor[0],anchor[1],-anchor[2]);
            else {
                steer(wheel,i,config.wheelX[i],-config.wheelZ[i]);
                wheel.rotateRad(Vector3.X,-state.spinRadians[i]);
            }
            if (mirror) wheel.rotate(Vector3.Y,180);
            wheelsReady|=bit;
        }
        return wheel;
    }

    // Pivots in the reflected frame relative to the vehicle origin. Positive Z points aft.
    private Matrix4 panel(int flags) {
        int slot;
        if (aero instanceof HuayraAero) {
            int mask=flags&FLAP_MASK;
            if (mask==0) return body;
            slot=Integer.numberOfTrailingZeros(mask)-17;
        } else if ((flags&WING)!=0) slot=0;
        else if (aero instanceof ActiveWing && (flags&STRUT)!=0) slot=1;
        else if (aero instanceof ActiveWing && (flags&LIP)!=0) slot=2;
        else return body;
        int bit=1<<slot;
        if ((panelsReady&bit)!=0) return panels[slot];
        panelsReady|=bit;
        Matrix4 transform=panels[slot].set(body);
        if (aero instanceof LaFerrariAero) {
            float lift=((LaFerrariAero)aero).extension();
            return transform.translate(0,.080f*lift,.025f*lift);
        }
        if (aero instanceof HuayraAero) {
            float y=slot<2 ? -.130f : .215f;
            float z=slot<2 ? -2.245f : 1.845f;
            return transform.translate(0,y,z).rotate(Vector3.X,-((HuayraAero)aero).degrees(slot))
                    .translate(0,-y,-z);
        }
        ActiveWing wing=(ActiveWing)aero;
        if ((flags&(WING|STRUT))!=0) {
            float height=wing.rise();
            transform.translate(0,height,height*(.07f/.27f));
            if ((flags&WING)!=0)
                transform.translate(0,.30f,1.94f).rotate(Vector3.X,-wing.wingDegrees()).translate(0,-.30f,-1.94f);
        } else {
            transform.translate(0,.2f+.035f*wing.rise()/.27f,2.136f)
                    .rotate(Vector3.X,-wing.spoilerDegrees()).translate(0,-.2f,-2.136f);
        }
        return transform;
    }
}
