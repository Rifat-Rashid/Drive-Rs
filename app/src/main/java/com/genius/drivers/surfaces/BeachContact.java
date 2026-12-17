package com.genius.drivers.surfaces;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.genius.drivers.physics.DriveCommand;

/** Enhanced tuning, sampled at a single terrain contact in simulation metres. */
final class BeachContact {
    float sand, damp, depth, flooded;

    void clear() { sand=damp=depth=flooded=0; }

    static float sandWeight(float raw) {
        // Fade out small amounts of sand painted over other terrain layers.
        return smooth(.28f,.84f,raw);
    }

    void sample(SurfaceSystem.Coast coast,Vector3 point,float radius) {
        sand=coast.sandWeight(point.x,point.z);
        if (!coast.nearWater(point.y)) {
            damp=depth=flooded=0;
            return;
        }
        depth=Math.max(0,coast.height(point.x,point.z)-point.y);
        flooded=smooth(0,radius,depth);
        damp=sand>0 ? MathUtils.clamp(coast.wetness(point.x,point.y,point.z),0,1) : 0;
    }

    private static float smooth(float a,float b,float x) {
        float t=SurfaceSystem.fraction(a,b,x);
        return t*t*(3-2*t);
    }

    float grip(float dirt,float loose,float water) {
        // Packed sand is firmer until a layer of standing water covers the tread.
        float packed=MathUtils.lerp(loose,1,.48f*damp);
        return MathUtils.lerp(MathUtils.lerp(dirt,packed,sand),water,flooded);
    }

    float dust() {
        return depth>0 ? 0 : sand*(1-damp)*(1-damp);
    }

    float imprint(float skid) {
        // Rolling tires leave a track even without wheelspin. Submerged tires leave none.
        return depth>0 ? 0 : Math.max(skid,sand*(.46f+.22f*damp));
    }

    void resist(DriveCommand out,Vector3 point,Vector3 center,Vector3 velocity,
                float pressure,float nominalLoad,float slip) {
        if (pressure<=0 || (sand==0 && flooded==0)) return;
        float speed2=velocity.len2();
        if (speed2<.0001f) return;
        // Sinkage costs more on dry, disturbed sand. Water drag rises with speed
        // and immersion. Bound both transient suspension loads and high-speed entry.
        float rolling=sand*MathUtils.lerp(.072f,.022f,damp)*(1+.4f*Math.min(1,slip));
        float water=flooded*Math.min(1.45f,.0028f*speed2);
        float strength=nominalLoad*Math.min(1.5f,pressure)*(rolling+water);
        float scale=-strength/(float)Math.sqrt(speed2+.64f);
        float fx=velocity.x*scale, fz=velocity.z*scale;
        out.forceX+=fx;
        out.forceY+=velocity.y*scale;
        out.forceZ+=fz;
        // A wheel entering the surf before the others should tug that side of the car.
        out.torqueY+=(point.z-center.z)*fx-(point.x-center.x)*fz;
    }
}
