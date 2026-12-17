#version 300 es
precision highp float;
layout(location=0) in vec3 a_position;
layout(location=1) in vec3 a_normal;
layout(location=2) in vec2 a_texCoord0;
layout(location=3) in vec4 a_color;
uniform mat4 u_light, u_model;
uniform vec3 u_center;
out vec2 uv;
out vec4 base;
out vec3 ray;
uniform highp int u_mode;
uniform vec2 u_wind; // one turn per weather cycle, strength
// Shared by surface, directional shadow and reflection passes.
vec3 inWind(vec3 p) {
    int type=(u_mode>>21)&7;
    if (type==0) return p;
    vec2 uv=a_texCoord0;
    float weight=1.;
    if (type==6) {
        // Grass tufts have V=1 at the root, reducing bend toward the soil.
        weight=clamp(1.-uv.y,0.,1.);
        weight*=weight;
    } else if (type==2) {
        // Cypress trunk tiles below V=0. Pin each frond at V=1.
        weight=step(0.,uv.y)*(1.-uv.y);
    } else if (type>=3) {
        // Each tree spans two crossed cards. Account for rotated atlas tiles.
        if (type==4) weight=step(uv.y,uv.x<.659 ? .5 : .15);
        // The first card is rotated in the atlas. Its crown lies at U=0.
        else if (type==5) weight=uv.x<.306 ? step(uv.x,.1) : step(uv.y,.95);
        else weight=step(uv.y,.95);
    }
    float t=u_wind.x;
    float gust=sin(dot(p.xz,vec2(.126,.035))-39.*t);
    float sway=sin(dot(p,vec3(.19,.24,.081))-91.*t);
    float flutter=sin(dot(p,vec3(.87,1.43,.53))-367.*t);
    bool treeCard=type>=3 && type<=5;
    float bend=treeCard ? .26 : type==6 ? .105 : .086;
    float broad=.28+.55*gust+.36*sway;
    vec3 ripple=vec3(.26,.16,-.21)*flutter;
    p+=weight*u_wind.y*bend*(vec3(1.,0.,.30)*broad+(treeCard ? .15 : 1.)*ripple);
    return p;
}
void main() {
    vec4 pos=u_model*vec4(a_position,1.);
    pos.xyz=inWind(pos.xyz);
    gl_Position=u_light*pos;
    uv=a_texCoord0;
    ray=pos.xyz-u_center;
    vec3 normal=mat3(u_model)*a_normal;
    float direct=max(0.,dot(normal,normalize(vec3(.50,.22,-.85))));
    vec3 light=vec3(.56,.60,.72)+vec3(.56,.38,.22)*direct+.24*max(normal.y,0.);
    base=vec4(a_color.rgb*light,a_color.a);
}
