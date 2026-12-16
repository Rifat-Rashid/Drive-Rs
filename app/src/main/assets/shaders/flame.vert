#version 300 es
precision highp float;
uniform mat4 u_transform;
uniform vec3 u_localEye;
out vec3 entry;
flat out vec3 eye;

// Right-handed car space after reflecting the positive-forward simulation frame.
// The centres of the exhausts are 252 mm apart, 260 mm above the road at rest.
const vec3 origin=vec3(0.,-.34,2.191);
const int faces[36]=int[36](
    0,2,3, 0,3,1,  4,5,7, 4,7,6,
    0,4,6, 0,6,2,  1,3,7, 1,7,5,
    0,1,5, 0,5,4,  2,6,7, 2,7,3);
void main() {
    int k=faces[gl_VertexID];
    vec3 corner=vec3(float(k&1),float((k>>1)&1),float(k>>2));
    entry=mix(vec3(-.43,-.215,0.),vec3(.43,.295,1.17),corner);
    eye=u_localEye-origin;
    gl_Position=u_transform*vec4(origin+entry,1.);
}
