#version 300 es
precision highp float;
in vec2 a_position;
uniform mat4 u_viewProjection;
uniform mat4 u_movingVP;
out vec3 movingShadow;
uniform vec3 u_center, u_eye, u_intensity;
uniform vec2 u_extent;
uniform float u_clock;
uniform vec4 u_washMap;
uniform highp sampler2D u_surf;
uniform vec4 u_surfMap;
uniform vec4 u_directionAB, u_directionCD, u_amplitude, u_frequency, u_speed, u_steepness;
out vec3 surface;
out vec3 normal;

vec3 ocean(vec2 p,out vec3 n) {
    p = u_center.xz+clamp(p-u_center.xz,-u_extent,u_extent);
    vec4 x = vec4(u_directionAB.xz,u_directionCD.xz);
    vec4 z = vec4(u_directionAB.yw,u_directionCD.yw);
    vec4 phase = (p.x*x+p.y*z)*u_frequency+u_clock*u_speed;
    vec4 s = sin(phase)*u_amplitude, c = cos(phase)*u_amplitude;
    vec4 drift = u_steepness*c;
    vec3 move = u_intensity*vec3(dot(drift,x),dot(s,vec4(1.)),dot(drift,z));
    vec3 position = vec3(p.x,u_center.y,p.y)+move;
    if (u_washMap.w>0.) {
        n=vec3(0.,1.,0.);
        return position;
    }
    vec4 slope = u_frequency*c;
    vec4 lateral = -u_frequency*u_steepness*s;
    vec3 dx = vec3(1.,0.,0.)+u_intensity*vec3(dot(lateral,x*x),dot(slope,x),dot(lateral,x*z));
    vec3 dz = vec3(0.,0.,1.)+u_intensity*vec3(dot(lateral,x*z),dot(slope,z),dot(lateral,z*z));
    n = cross(dz,dx)*vec3(1.,1.,-1.);
    return position;
}

void main() {
    // Every pass uses the same physical grid during a collision. Subdivide
    // the displaced parent triangle, preserving Shoreline's exact base wave
    // even where the horizontal displacement folds a crest back on itself.
    vec2 eye=vec2(u_eye.x,-u_eye.z);
    vec2 anchor=u_surfMap.z>0. ? u_surfMap.xy+1. : eye;
    vec2 p=2.*floor(anchor*.5)+a_position;
    if (u_surfMap.z>0. && all(lessThan(abs(a_position),vec2(14.)))) {
        vec2 f=fract(.5*a_position);
        float side=2.;
        if (f.x+f.y>1.) {
            f=vec2(1.)-f;
            side=-2.;
        }
        vec2 a=p-side*f;
        vec3 na,nb,nc;
        vec3 pa=ocean(a,na);
        vec3 pb=ocean(a+vec2(side,0.),nb);
        vec3 pc=ocean(a+vec2(0.,side),nc);
        surface=pa+f.x*(pb-pa)+f.y*(pc-pa);
        normal=na+f.x*(nb-na)+f.y*(nc-na);
        vec2 uv=(surface.xz-u_surfMap.xy)*u_surfMap.z+.5;
        if (all(lessThan(abs(uv-.5),vec2(.5)))) {
            float scale=u_surfMap.w*(255./127.);
            surface.y+=scale*(textureLod(u_surf,uv,0.).r-128./255.);
            if (u_washMap.w==0.) {
                vec2 pixel=1./vec2(textureSize(u_surf,0));
                vec2 dx=vec2(pixel.x,0.),dz=vec2(0.,pixel.y);
                vec2 difference=vec2(textureLod(u_surf,uv-dx,0.).r-textureLod(u_surf,uv+dx,0.).r,
                                     textureLod(u_surf,uv-dz,0.).r-textureLod(u_surf,uv+dz,0.).r);
                normal.xz+=difference*vec2(1.,-1.)*(normal.y*.5*scale*u_surfMap.z/pixel.x);
            }
        }
    } else surface=ocean(p,normal);
    if (u_washMap.w>0.) {
        gl_Position=vec4((surface.xz-eye)*u_washMap.w,clamp((u_center.y-surface.y)/1.5,-1.,.9999),1.);
        return;
    }
    vec4 world=vec4(surface.xy,-surface.z,1.);
    movingShadow=(u_movingVP*world).xyz*.5+.5;
    gl_Position = u_viewProjection*world;
}
