#version 300 es
precision highp float;
in float opacity;
flat in float illumination;
out vec4 result;
void main() {
    vec3 tint=mix(vec3(.78,.872,.975),vec3(1.26,1.18,1.03),illumination);
    result=vec4(tint,opacity);
}
