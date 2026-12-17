#version 300 es
precision highp float;
flat in highp int kind;
in vec2 uv;

// Cabin depth only. Ignore screen printing, LCD text and stitching gaps.
void main() {
    if (kind==5 || (kind==11 && fract(uv.x/6.)>.63)) discard;
}
