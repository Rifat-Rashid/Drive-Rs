#version 300 es
precision highp float;
in float opacity;
out vec4 result;
void main() {
    result=vec4(.78,.872,.975,opacity);
}
