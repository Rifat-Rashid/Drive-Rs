#version 300 es
precision highp float;
in vec2 uv;
in vec4 base;
in vec3 ray;
uniform sampler2D u_tex;
uniform bool u_cutout, u_ground;
uniform highp sampler2D u_weights, u_ground0, u_ground1, u_ground2, u_ground3;
uniform vec2 u_origin;
uniform vec3 u_center;
uniform vec3 u_haze;
uniform float u_storm;
uniform vec4 u_scale;
uniform vec4 u_clipPlane, u_bodyTint;
uniform highp int u_mode;
out vec4 result;
vec3 displayRGB(vec3 c) {
    return mix(12.92*c,1.055*pow(max(c,vec3(0.)),vec3(1./2.4))-.055,step(.0031308,c));
}

// Both terrain passes use the same two strongest filtered mask channels.
vec3 terrain(vec2 p) {
    vec2 st=p*.001+vec2(0.,1.);
    vec4 w=texture(u_weights,(st*511.+.5)/512.);
    // Count the layers ahead of each channel. Later channels win ties.
    vec3 beatR=step(w.rrr,w.gba);
    vec2 beatG=step(w.gg,w.ba);
    float beatB=step(w.b,w.a);
    vec4 rank=vec4(dot(beatR,vec3(1.)), 1.-beatR.x+beatG.x+beatG.y,
                   2.-beatR.y-beatG.x+beatB, 3.-beatR.z-beatG.y-beatB);
    vec4 pair=w*step(rank,vec4(1.));
    pair/=max(dot(pair,vec4(1.)),.001);
    // Use the weighted footprint for both layers. Differentiating the
    // selected UVs would pick a coarser mip wherever the ranking changes.
    float density=dot(pair,u_scale);
    vec2 dx=dFdx(p)*density, dy=dFdy(p)*density;
    vec3 c=vec3(0.);
    if (pair.x>0.) c+=textureGrad(u_ground0,p*u_scale.x,dx,dy).rgb*pair.x;
    if (pair.y>0.) c+=textureGrad(u_ground1,p*u_scale.y,dx,dy).rgb*pair.y;
    if (pair.z>0.) c+=textureGrad(u_ground2,p*u_scale.z,dx,dy).rgb*pair.z;
    if (pair.w>0.) c+=textureGrad(u_ground3,p*u_scale.w,dx,dy).rgb*pair.w;
    return c;
}
void main() {
    // Lake texels encode the local skyline guide, not albedo. The probe
    // only needs the tint for its small reflected image on vehicles.
    vec4 sampleColor=(u_mode&1048576)!=0 ? base : texture(u_tex,uv)*base;
    // The reflected eye is below the road. Clip the road and everything
    // beneath it before writing depth, leaving the sky visible through gaps.
    if (dot(ray,u_clipPlane.xyz)<u_clipPlane.w) discard;
    if (u_cutout && sampleColor.a<.45) discard;
    vec3 c=u_ground ? displayRGB(terrain((u_center.xz-u_origin)+ray.xz)) : sampleColor.rgb;
    if ((u_mode & 4)!=0) c*=u_bodyTint.rgb;
    if ((u_mode & 2)!=0) c=mix(c,vec3(.095,.155,.24),.72);
    if ((u_mode & 8)!=0) c+=vec3(.87,.07,.03)*u_bodyTint.a;
    float fade=smoothstep(72.,128.,length(ray));
    c*=mix(vec3(1.),vec3(.60,.69,.79),u_storm);
    result=vec4(mix(c,u_haze,(.54+.36*u_storm)*fade),1.);
}
