#version 300 es
precision highp float;
in vec2 uv;
in vec4 base;
in vec3 ray;
uniform sampler2D u_tex;
uniform bool u_cutout, u_ground;
uniform sampler2D u_weights, u_ground0, u_ground1, u_ground2, u_ground3;
uniform vec2 u_origin;
uniform vec3 u_center;
uniform vec3 u_haze;
uniform float u_storm;
uniform vec4 u_scale;
out vec4 result;
vec3 terrain(vec2 p) {
    vec2 st=(p-u_origin)*.001+vec2(0.,1.);
    vec4 w=texture(u_weights,(st*511.+.5)/512.);
    return texture(u_ground0,p*u_scale.x).rgb*w.x+texture(u_ground1,p*u_scale.y).rgb*w.y
         + texture(u_ground2,p*u_scale.z).rgb*w.z+texture(u_ground3,p*u_scale.w).rgb*w.w;
}
void main() {
    vec4 sampleColor=texture(u_tex,uv)*base;
    if (u_cutout && sampleColor.a<.45) discard;
    vec3 c=u_ground ? terrain(u_center.xz+ray.xz) : sampleColor.rgb;
    float fade=smoothstep(72.,128.,length(ray));
    c*=mix(vec3(1.),vec3(.60,.69,.79),u_storm);
    result=vec4(mix(c,u_haze,(.54+.36*u_storm)*fade),1.);
}
