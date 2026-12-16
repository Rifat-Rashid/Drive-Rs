#version 300 es
precision highp float;
in vec2 uv;
uniform highp sampler2D u_image, u_depth;
out vec4 result;
void main() {
    result = vec4(texture(u_image,uv).rgb,1.);
    gl_FragDepth = texture(u_depth,uv).r;
}
