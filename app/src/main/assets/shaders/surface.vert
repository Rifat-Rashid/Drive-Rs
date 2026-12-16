#version 300 es
precision highp float;
in vec3 a_position;
in vec3 a_normal;
in vec2 a_texCoord0;
in vec4 a_color;
uniform mat4 u_viewProjection;
uniform mat4 u_model;
uniform bool u_enhanced, u_garage;
uniform mat4 u_fixedVP, u_movingVP;
out vec3 fixedShadow, movingShadow;
uniform vec3 u_eye;
out vec2 tex;
out vec3 normal;
out vec3 ray;
out vec4 tint;
void main() {
    vec4 world = u_model * vec4(a_position, 1.);
    ray = u_eye - world.xyz;
    normal = mat3(u_model) * a_normal;
    tex = a_texCoord0;
    tint = a_color;
    if (u_enhanced && !u_garage) {
        fixedShadow=(u_fixedVP*world).xyz*.5+.5;
        movingShadow=(u_movingVP*world).xyz*.5+.5;
    }
    gl_Position = u_viewProjection * world;
}
