#version 300 es
precision highp float;
in vec3 a_position;
in vec2 a_texCoord0;
in vec4 a_color;
uniform mat4 u_light, u_model;
out vec3 uvAlpha;
void main() {
    gl_Position=u_light*(u_model*vec4(a_position,1.));
    uvAlpha=vec3(a_texCoord0,a_color.a);
}
