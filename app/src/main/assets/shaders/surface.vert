#version 300 es
precision highp float;
in vec3 a_position;
in vec3 a_normal;
in vec2 a_texCoord0;
in vec4 a_color;
uniform mat4 u_viewProjection;
uniform mat4 u_model;
uniform bool u_enhanced, u_garage;
uniform mat4 u_fixedVP, u_farVP, u_movingVP;
out vec3 fixedShadow, farShadow, movingShadow;
uniform vec3 u_eye;
uniform vec4 u_foliageRange; // grass start/end, tree start/end
out vec2 tex;
out vec3 normal;
out vec3 ray;
out vec4 tint;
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
        else if (type==5) weight=step(.306,uv.x)*step(uv.y,.95);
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
    vec4 world = u_model * vec4(a_position, 1.);
    tex = a_texCoord0;
    if (u_enhanced && !u_garage) {
        if (((u_mode>>21)&7)==6) {
            // Three crossed quads share one anchor. Vary the axis per anchor,
            // keeping both roots inside the baked clearance around the road.
            highp int seed=gl_VertexID/18;
            float angle=float(seed)*2.39996323;
            vec2 axis=vec2(cos(angle),sin(angle));
            float offset=.16+.04*fract(float(seed)*.618034);
            world.xz+=axis*(gl_InstanceID==0 ? -offset : offset);
            world.y-=.09*a_texCoord0.y;
            if (gl_InstanceID==1) {
                tex.x=1.-tex.x;
                world.y+=.026*(1.-a_texCoord0.y);
            }
            float fade=smoothstep(u_foliageRange.x,u_foliageRange.y,distance(world.xz,u_eye.xz));
            world.y-=.57*(1.-a_texCoord0.y)*fade;
        }
        world.xyz=inWind(world.xyz);
    }
    ray = u_eye - world.xyz;
    normal = mat3(u_model) * a_normal;
    tint = a_color;
    if (u_enhanced && !u_garage) {
        fixedShadow=(u_fixedVP*world).xyz*.5+.5;
        farShadow=(u_farVP*world).xyz*.5+.5;
        movingShadow=(u_movingVP*world).xyz*.5+.5;
    }
    gl_Position = u_viewProjection * world;
}
