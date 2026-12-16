#version 300 es
precision highp float;
in vec4 a_position;
in vec4 a_color;
in vec2 a_texCoord0;
uniform mat4 u_projTrans;
out vec4 color;
out vec2 uv;
void main() {
    gl_Position = u_projTrans * a_position;
    color = a_color;
    color.a *= 255./254.;
    uv = a_texCoord0;
}
