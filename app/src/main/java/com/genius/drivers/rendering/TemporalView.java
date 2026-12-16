package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

/** Camera and rigid chassis motion for the primary driving view. */
final class TemporalView {
    // Eight stratified locations in sixteenths of a pixel. Both axes average to zero.
    private static final int[] X={1,-1,5,-3,-5,-7,3,7}, Y={-3,3,1,-5,5,-1,7,-7};
    final Matrix4 projection=new Matrix4();
    final Matrix4 previous=new Matrix4(), previousCar=new Matrix4();
    private final Matrix4 saved=new Matrix4(), priorRotationVP=new Matrix4(), priorCarVP=new Matrix4();
    private final Matrix4 rotation=new Matrix4(), relativeCar=new Matrix4(), temp=new Matrix4();
    private final Vector3 eye=new Vector3(), forward=new Vector3(), up=new Vector3();
    private final Vector3 current=new Vector3(), driver=new Vector3();
    private long lastFrame=Long.MIN_VALUE;
    private int sample;
    private float fov,near,far;

    void invalidate() { lastFrame=Long.MIN_VALUE; }

    boolean begin(PerspectiveCamera camera,Matrix4 car,long frame,int width,int height) {
        car.getTranslation(current);
        boolean valid=frame==lastFrame+1 && camera.position.dst2(eye)<100 && current.dst2(driver)<100
                && camera.direction.dot(forward)>.92f && camera.up.dot(up)>.92f
                && Math.abs(fov-camera.fieldOfView)<6 && near==camera.near && far==camera.far;
        if (!valid) sample=0;

        // Work around the eye. Multiplying world-space inverse view-projections
        // loses subpixel motion at the far ends of the map.
        Vector3 p=camera.position;
        rotation.set(camera.view).setTranslation(0,0,0);
        relativeCar.set(car).setTranslation(current.x-p.x,current.y-p.y,current.z-p.z);
        relativeCar.mulLeft(rotation);
        if (valid) {
            // Map stable, current eye-space points to the preceding stable clip frame.
            previous.set(priorRotationVP).mul(temp.set(rotation).tra().setTranslation(p.x-eye.x,p.y-eye.y,p.z-eye.z));
            previousCar.set(priorCarVP).mul(temp.set(relativeCar).inv());
        }
        priorRotationVP.set(camera.projection).mul(rotation);
        priorCarVP.set(camera.projection).mul(relativeCar);
        eye.set(p);
        forward.set(camera.direction);
        up.set(camera.up);
        driver.set(current);
        near=camera.near;
        far=camera.far;
        fov=camera.fieldOfView;
        lastFrame=frame;

        // Only rasterization moves. Keep the sky's inverse, culling frustum,
        // projections used by shadows, and the logical camera unchanged.
        saved.set(camera.combined);
        projection.set(camera.projection);
        projection.val[Matrix4.M02]+=X[sample]/(8f*width);
        projection.val[Matrix4.M12]+=Y[sample]/(8f*height);
        sample=(sample+1)%X.length;
        camera.combined.set(projection).mul(camera.view);
        return valid;
    }

    void restore(PerspectiveCamera camera) { camera.combined.set(saved); }
}
