#version 300 es
precision highp float;
in vec3 uvAlpha;
in vec2 canopyOffset;
uniform vec3 u_treeZone;
uniform highp int u_mode;
uniform sampler2D u_tex;
uniform bool u_cutout;
void main() {
    if (u_cutout && texture(u_tex,uvAlpha.xy).a*uvAlpha.z<.45) discard;
    // Replace billboard coverage with real branches near the car, never cast both.
    int level=(u_mode>>24)&3;
    if (level!=0 && ((level==1)!=(dot(canopyOffset,canopyOffset)<u_treeZone.z*u_treeZone.z))) discard;
}
