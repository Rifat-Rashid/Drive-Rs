package com.genius.drivers.rendering;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.utils.Disposable;

final class Sky implements Disposable {
    private final ShaderProgram shader = new ShaderProgram(Gdx.files.internal("shaders/sky.vert"),
            Gdx.files.internal("shaders/sky.frag"));
    private final Mesh screen = new Mesh(true,3,0,new VertexAttribute(VertexAttributes.Usage.Position,2,"a_position"));
    private final Texture clouds = new Texture(Gdx.files.internal("local/clouds.png"),true);
    private final WeatherCycle weather;
    // Consumed once by the primary view, never by mirrors or reflection probes.
    SunShafts nextShafts;

    Sky(WeatherCycle weather) {
        this.weather=weather;
        if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
        screen.setVertices(new float[]{-1,-1,3,-1,-1,3});
        clouds.setWrap(Texture.TextureWrap.Repeat,Texture.TextureWrap.Repeat);
        clouds.setFilter(Texture.TextureFilter.MipMapLinearLinear,Texture.TextureFilter.Linear);
    }

    private void atmosphere(ShaderProgram target) {
        target.setUniformf("u_sunDirection",weather.sun);
        target.setUniformf("u_zenith",weather.zenith);
        target.setUniformf("u_haze",weather.haze);
        target.setUniformf("u_scatter",weather.scatter);
        target.setUniformf("u_weather",weather.clouds,weather.storm,weather.rain,weather.wet);
    }

    void bindClouds(int unit) { clouds.bind(unit); }

    void bindSurface(ShaderProgram target) {
        atmosphere(target);
        if (weather.wet>0) clouds.bind(14);
    }

    void draw(Camera camera,MenuLight light,CityLight city,boolean enhanced) {
        // Draw only the pixels that the opaque scene left at the clear depth.
        Gdx.gl.glDepthFunc(GL20.GL_LEQUAL);
        Gdx.gl.glDepthMask(false);
        Gdx.gl.glDisable(GL20.GL_CULL_FACE);
        Gdx.gl.glDisable(GL20.GL_BLEND);
        shader.bind();
        shader.setUniformMatrix("u_inverse",camera.invProjectionView);
        shader.setUniformf("u_eye",camera.position);
        shader.setUniformi("u_cloud",0);
        shader.setUniformi("u_grid",8);
        if (nextShafts!=null) {
            nextShafts.bind(shader,false);
            nextShafts=null;
        } else shader.setUniformf("u_shaftScale",0,0);
        shader.setUniformi("u_enhanced",enhanced?1:0);
        shader.setUniformi("u_garage",light!=null?1:0);
        shader.setUniformi("u_city",city==null?0:1);
        if (enhanced) {
            shader.setUniformf("u_whiteout",weather.whiteout);
            if (light==null) {
                atmosphere(shader);
                shader.setUniformf("u_phase",weather.phase);
                shader.setUniformf("u_night",city!=null && (city.light.hour<6 || city.light.hour>=20)?1:weather.night);
            } else {
                // The hangar keeps its own real-time clock and stays sheltered.
                shader.setUniform3fv("u_sunDirection",light.direction,0,3);
                shader.setUniformf("u_zenith",.06f,.30f,.65f);
                shader.setUniformf("u_haze",.63f,.78f,.93f);
                shader.setUniformf("u_scatter",1f,.74f,.47f);
                shader.setUniformf("u_weather",.34f,0,0,0);
                shader.setUniformf("u_phase",0f);
                shader.setUniformf("u_night",0f);
            }
        }
        if (city!=null) {
            shader.setUniform3fv("u_horizon",city.horizon,0,3);
            shader.setUniform3fv("u_cloudTint",city.cloud,0,3);
            shader.setUniform3fv("u_fog",city.fog,0,3);
        }
        if (light!=null) {
            shader.setUniform3fv("u_sun",light.sun,0,3);
            shader.setUniform3fv("u_direction",light.direction,0,3);
            shader.setUniformf("u_power",light.power);
        }
        clouds.bind(0);
        screen.render(shader,GL20.GL_TRIANGLES);
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glDepthFunc(GL20.GL_LESS);
        Gdx.gl.glEnable(GL20.GL_CULL_FACE);
    }
    @Override public void dispose() {
        shader.dispose();
        screen.dispose();
        clouds.dispose();
    }
}
