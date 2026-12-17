#version 300 es
precision highp float;
uniform mat4 u_inverse;
uniform vec3 u_eye;
uniform vec3 u_pane;
flat out int pane;
out vec3 direction;
void main() {
    pane=gl_InstanceID;
    vec2 p=vec2(gl_VertexID&1,gl_VertexID>>1)*2.-1.;
    vec4 point=u_inverse*vec4(p+float(pane)*u_pane.yz,.65,1.);
    direction=point.xyz/point.w-u_eye;
    p.x=(p.x+1.+2.*float(pane))*u_pane.x-1.;
    gl_Position=vec4(p,0.,1.);
}
