#version 300 es
precision highp float;
uniform mat4 u_inverse;
uniform vec3 u_eye;
out vec3 direction;
void main() {
    vec2 p=vec2(gl_VertexID==1 ? 3. : -1., gl_VertexID==2 ? 3. : -1.);
    vec4 point=u_inverse*vec4(p,.65,1.);
    direction=point.xyz/point.w-u_eye;
    gl_Position=vec4(p,0.,1.);
}
