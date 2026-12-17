#version 300 es
precision highp float;
precision highp int;
uniform mat4 u_viewProjection;
uniform vec3 u_eye, u_look, u_velocity;
uniform vec4 u_windDrift; // XZ velocity followed by integrated XZ displacement
uniform vec2 u_viewport;
uniform vec4 u_snow; // 256 second phase, intensity, night, near exclusion
uniform float u_count;
uniform highp sampler2DShadow u_moving;
// HEADLAMPS

out vec2 flake;
flat out vec4 tint;
flat out float aggregate;

vec3 snowSeed(uint index) {
    uint h=index*747796405u+2891336453u;
    h=((h>>((h>>28u)+4u))^h)*277803737u;
    h=(h>>22u)^h;
    return vec3(h&1023u,(h>>10u)&1023u,(h>>20u)&1023u)/1024.;
}

void main() {
    int index=gl_VertexID/3;
    vec3 place=snowSeed(uint(index));
    vec3 shape=snowSeed(uint(index)+18543u);
    // Two overlapping volumes. The larger one has sparser, finer flakes.
    // Translating or turning the camera changes which part of the periodic
    // field we sample, never the underlying path of a visible flake.
    bool distant=(index&3)==0;
    vec3 span=distant ? vec3(60.,28.,60.) : vec3(20.,14.,20.);
    vec3 center=u_eye+u_look*(distant ? 11. : 3.75);
    float turns=floor((.73+1.16*shape.y)*256./span.y+.5);
    float drop=fract(u_snow.x*turns);
    vec2 rate=floor(vec2(41.,77.)+shape.xy*vec2(83.,147.));
    vec2 phase=6.2831853*fract(u_snow.x*rate+place.zy);
    vec2 spin=sin(phase);
    vec2 dspin=cos(phase)*rate*(6.2831853/256.);
    vec3 swirl=vec3(.20*spin.x,.045*spin.y,.17*spin.y);
    vec3 drift=vec3(u_windDrift.z,-drop*span.y,u_windDrift.w);
    vec3 p=mod(place*span+drift+swirl-center,span)-.5*span;
    vec3 point=p+center;
    vec4 clip=u_viewProjection*vec4(point,1.);
    // Fade the cell boundaries and birth/death of new particles as a storm
    // builds. Never draw in a seated driver's immediate cabin volume.
    vec3 bound=abs(p)/span;
    float fade=1.-smoothstep(.34,.5,max(max(bound.x,bound.z),bound.y));
    fade*=smoothstep(u_snow.w,u_snow.w+.92,clip.w);
    if (distant) fade*=smoothstep(7.,12.,clip.w);
    fade*=smoothstep(0.,.09,1.-float(index)/u_count);
    if (fade<.005 || any(greaterThan(abs(clip.xy),vec2(1.13*clip.w)))) {
        gl_Position=vec4(2.,2.,2.,1.);
        return;
    }

    // Project the relative velocity into the tangent plane of this pixel.
    // A short exposure stretches snow along the flow at speed. It leaves
    // flakes close to the vanishing point almost round.
    vec3 wind=vec3(u_windDrift.x+.20*dspin.x,
                   -turns*span.y/256.+.045*dspin.y,u_windDrift.y+.17*dspin.y);
    vec4 motion=u_viewProjection*vec4(wind-u_velocity,0.);
    vec2 pixels=(motion.xy-clip.xy*(motion.w/clip.w))*(.5*u_viewport/clip.w);
    float velocity=length(pixels);
    vec2 axis=velocity>.01 ? pixels/velocity : vec2(0.,1.);
    float scale=u_viewport.y/900.;
    float width=clamp((4.5+10.*shape.x*shape.x)/clip.w,.87,5.8)*scale;
    float stretch=min(7.5*scale,.0029*velocity);
    // One enclosing triangle per ellipse. The halo fades to zero inside it.
    int corner=gl_VertexID%3;
    flake=corner==2 ? vec2(0.,2.) : vec2(corner==0 ? -1.732051 : 1.732051,-1.);
    vec2 offset=vec2(axis.y,-axis.x)*(width*flake.x)+axis*((width+stretch)*flake.y);
    clip.xy+=2.*offset*clip.w/u_viewport;
    gl_Position=clip;

    float beam=u_headlights>0. ? scatter(point) : 0.;
    vec3 snow=mix(vec3(.91,.968,1.),vec3(.38,.50,.69),u_snow.z);
    snow=mix(snow,vec3(1.26,1.17,1.01),min(1.,beam*1.36));
    float opacity=fade*(.48+.44*shape.z)*smoothstep(.002,.18,u_snow.y);
    opacity*=mix(.62,1.,u_snow.y)*(1.+.58*beam);
    opacity*=1.-.38*smoothstep(9.,34.,clip.w);
    opacity*=inversesqrt(1.+.59*stretch/max(width,.05));
    tint=vec4(snow,min(.95,opacity));
    aggregate=smoothstep(2.2,5.6,width)*(1.-smoothstep(.7,2.6,stretch));
}
