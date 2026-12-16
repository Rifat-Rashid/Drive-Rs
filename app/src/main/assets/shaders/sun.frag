#version 300 es
precision highp float;
in vec3 uvAlpha;
uniform sampler2D u_tex;
uniform bool u_cutout;
void main() {
    if (u_cutout && texture(u_tex,uvAlpha.xy).a*uvAlpha.z<.45) discard;
}
