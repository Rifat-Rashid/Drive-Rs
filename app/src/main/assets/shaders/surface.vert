#version 300 es
precision highp float;
layout(location=0) in vec3 a_position;
layout(location=1) in vec3 a_normal;
layout(location=2) in vec2 a_texCoord0;
layout(location=3) in vec4 a_color;
uniform mat4 u_viewProjection;
uniform mat4 u_model;
uniform mat4 u_cones[32];
uniform bool u_enhanced, u_garage;
uniform mat4 u_fixedVP, u_farVP, u_movingVP;
out vec3 fixedShadow, farShadow, movingShadow;
uniform vec3 u_eye;
uniform vec4 u_foliageRange; // grass start/end, tree start/end
out vec2 tex;
out vec3 normal;
out vec3 ray;
out vec3 panel;
out vec4 tint;
uniform highp int u_mode;
uniform vec2 u_origin;
uniform highp sampler2D u_ground0;
uniform vec2 u_wind; // one turn per weather cycle, strength
uniform int u_bendCount;
uniform vec4 u_bendBounds;
uniform vec4 u_bendPath[7], u_bendShape[7], u_bendForce[7];

// The close-view grass and low, flexible leaf tips can brush the car. Its
// footprint is followed by up to six grounded sweeps, aged at each endpoint.
vec3 brushed(vec3 p,vec3 wind,int type,float tip) {
    if (u_bendCount==0 || tip<=0. || any(lessThan(p.xz,u_bendBounds.xy))
            || any(greaterThan(p.xz,u_bendBounds.zw))) return wind;
    float best=0.;
    vec2 push=vec2(0.);
    for (int i=0;i<u_bendCount;i++) {
        vec4 path=u_bendPath[i], shape=u_bendShape[i];
        vec2 offset=p.xz-path.xy;
        float t=clamp(dot(offset,path.zw)*shape.w,0.,1.);
        vec2 side=(offset-t*path.zw)*shape.z;
        float d2=dot(side,side);
        if (d2>=1.) continue;
        float h=p.y-(shape.x+t*shape.y);
        float reach=type==6 ? 1.-smoothstep(.34,.79,abs(h-.23))
                            : smoothstep(.04,.25,h)*(1.-smoothstep(.85,1.36,h));
        vec4 drive=u_bendForce[i];
        float weight=reach*(1.-smoothstep(.26,1.,d2))*mix(drive.z,drive.w,t);
        if (weight>best) {
            best=weight;
            push=.21*drive.xy+.23*side;
        }
    }
    // Fold the blade down and part it in the travel direction. Keep leaf-tip
    // displacement small compared with the wind across the rest of the crown.
    float bend=tip*best*(type==6 ? 1. : .18);
    return mix(wind,p,.82*bend)+bend*vec3(push.x,-.23*bend,push.y);
}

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
    vec3 wind=p+weight*u_wind.y*bend*(vec3(1.,0.,.30)*broad+(treeCard ? .15 : 1.)*ripple);
    if (type==6 || type==1 || type==2) return brushed(p,wind,type,weight);
    return wind;
}
void main() {
    if ((u_mode & 536870912)!=0) {
        // Shared 500 m tile. Consecutive texels are 7.8125 m apart in the
        // original height field. Reverse simulation Z into the camera frame.
        vec2 xz=u_origin+a_position.xy;
        vec2 grid=(xz*vec2(1.,-1.)+vec2(5000.,3000.))*.128;
        vec4 field=texelFetch(u_ground0,ivec2(round(grid)),0);
        float y=dot(field.rg,vec2(510.,255./128.))-16.;
        vec2 slope=(field.ba*255.-128.)*vec2(1.,-1.)/127.;
        normal=vec3(slope.x,sqrt(max(0.,1.-dot(slope,slope))),slope.y);
        tex=grid/vec2(1280.,896.);
        vec3 p=vec3(xz.x,y,xz.y);
        // Keep the overlapping coarse surface under the detailed ground.
        p.y-=12.*(1.-smoothstep(490.,652.,distance(p,u_eye)));
        ray=u_eye-p;
        gl_Position=u_viewProjection*vec4(p,1.);
        return;
    }
    mat4 model = (u_mode & 1073741824)!=0 ? u_cones[gl_InstanceID] : u_model;
    vec4 world = model * vec4(a_position, 1.);
    tex = a_texCoord0;
    if (u_enhanced && !u_garage) {
        if (((u_mode>>21)&7)==6) {
            // Three crossed quads share one anchor. Vary the axis per anchor,
            // keeping both roots inside the baked clearance around the road.
            // Three indexed quads per root, four distinct corners each.
            highp int seed=gl_VertexID/12;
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
    // Preserve millimetre-scale detail even kilometres from the world origin.
    panel = a_position;
    normal = mat3(model) * a_normal;
    tint = a_color;
    if (u_enhanced && !u_garage) {
        fixedShadow=(u_fixedVP*world).xyz*.5+.5;
        farShadow=(u_farVP*world).xyz*.5+.5;
        movingShadow=(u_movingVP*world).xyz*.5+.5;
    }
    gl_Position = u_viewProjection * world;
}
