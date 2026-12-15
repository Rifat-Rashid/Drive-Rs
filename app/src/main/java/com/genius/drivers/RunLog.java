package com.genius.drivers;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Disposable;
import com.genius.drivers.simulation.SuperDriftController;
import com.genius.drivers.physics.*;
import java.io.PrintWriter;

final class RunLog implements Disposable {
    private final PrintWriter samples = new PrintWriter(Gdx.files.local("trace.csv").writer(false));
    private final PrintWriter frames = new PrintWriter(Gdx.files.local("frames.csv").writer(false));
    private long previous;
    private int n;

    RunLog(int count) {
        samples.print("step,steer,gas,brake,handbrake,x,y,z,vx,vy,vz,qx,qy,qz,qw,wx,wy,wz,rpm,gear,mph,visualMph,drift,throttle,steerDegrees,power");
        for (int i=0; i<count; i++) {
            samples.print(",wheelRpm"+i+",load"+i+",jounce"+i+",slipX"+i+",slipY"+i+",motor"+i+",brakeTorque"+i+",layer"+i);
        }
        samples.println();
        frames.println("frame,step,intervalNs");
    }

    void record(int step, float steer, float gas, float brake, float hb, VehicleState s, DriveCommand d, SuperDriftController c) {
        samples.print(step+","+steer+","+gas+","+brake+","+hb+","+s.x+","+s.y+","+s.z+","+s.vx+","+s.vy+","+s.vz
                +","+s.qx+","+s.qy+","+s.qz+","+s.qw+","+s.wx+","+s.wy+","+s.wz+","+c.rpm()+","+c.gear()
                +","+c.mph()+","+c.visualMph()+","+c.driftGauge()+","+c.throttle()+","+c.steerAngle()+","+c.power());
        for (int i=0; i<s.rpm.length; i++) {
            samples.print(","+s.rpm[i]+","+s.load[i]+","+s.jounce[i]+","+s.forwardSlip[i]+","+s.sidewaysSlip[i]+","+d.motorTorque[i]+","+d.brakeTorque[i]+","+s.hitLayer[i]);
        }
        samples.println();
        if (step%100 == 0) {
            Gdx.app.log("DriveTest","step="+step+" z="+s.z+" y="+s.y+" gear="+c.gear()+" mph="+c.mph()+" load="+s.load[0]);
            flush();
        }
    }

    void frame(int step) {
        long now = System.nanoTime();
        if (previous!=0) frames.println(++n+","+step+","+(now-previous));
        previous = now;
    }

    void flush() { samples.flush(); frames.flush(); }
    @Override public void dispose() { samples.close(); frames.close(); }
}
