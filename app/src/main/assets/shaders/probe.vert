#version 300 es
precision highp float;
in vec3 a_position;
in vec3 a_normal;
in vec2 a_texCoord0;
in vec4 a_color;
uniform mat4 u_light, u_model;
uniform vec3 u_center;
out vec2 uv;
out vec4 base;
out vec3 ray;
void main() {
    vec4 pos=u_model*vec4(a_position,1.);
    gl_Position=u_light*pos;
    uv=a_texCoord0;
    ray=pos.xyz-u_center;
    vec3 normal=mat3(u_model)*a_normal;
    float direct=max(0.,dot(normal,normalize(vec3(.50,.22,-.85))));
    vec3 light=vec3(.56,.60,.72)+vec3(.56,.38,.22)*direct+.24*max(normal.y,0.);
    base=vec4(a_color.rgb*light,a_color.a);
}
