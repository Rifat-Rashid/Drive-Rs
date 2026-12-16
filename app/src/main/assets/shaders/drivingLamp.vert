#version 300 es
precision highp float;
in vec3 a_position;
in vec2 a_texCoord0;
uniform mat4 u_viewProjection, u_pose;
out vec2 uv;
flat out float front;
void main() {
    // Several lens atlases combine forward and rear assemblies in one mesh.
    front = step(a_position.z,0.);
    uv = a_texCoord0;
    gl_Position = u_viewProjection*(u_pose*vec4(a_position,1.));
}
