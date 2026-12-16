package com.genius.drivers.rendering;

import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.JsonValue;

/** City events use a manual clock, independently of the hangar's time of day. */
final class CityLight {
    final MenuLight light;
    final float near, far, start, end;
    final float[] fog=new float[3], cloud=new float[3], horizon=new float[3];

    CityLight(JsonValue source) {
        light=new MenuLight(source);
        near=source.getFloat("near");
        far=source.getFloat("far");
        start=source.getFloat("fogStart");
        end=source.getFloat("fogEnd");
        if (!(near>0 && far>near && start>=0 && end>start)) throw new IllegalArgumentException("City depth");
        light.color(source.require("fog").asFloatArray(),fog,1);
        light.color(source.require("cloud").asFloatArray(),cloud,1);
        light.color(source.require("horizon").asFloatArray(),horizon,1);
    }

    void bind(ShaderProgram program) {
        program.setUniform3fv("u_citySun",light.sun,0,3);
        program.setUniform3fv("u_cityDir",light.direction,0,3);
        program.setUniformf("u_cityPower",light.power);
        program.setUniform3fv("u_cityFog",fog,0,3);
        program.setUniformf("u_cityRange",start,end);
    }
}
