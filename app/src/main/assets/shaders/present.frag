#version 300 es
// COLOR_ONLY
precision highp float;
in vec2 uv;
uniform highp sampler2D u_image;
#ifndef COLOR_ONLY
uniform highp sampler2D u_depth;
#endif
out vec4 result;
void main() {
    result = vec4(texture(u_image,uv).rgb,1.);
#ifndef COLOR_ONLY
    gl_FragDepth = texture(u_depth,uv).r;
#endif
}
