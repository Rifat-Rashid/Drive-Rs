#version 300 es
precision highp float;
in vec4 color;
in vec2 uv;
uniform sampler2D u_texture;
uniform float u_weight;
out vec4 result;
void main() {
    float d = texture(u_texture,uv).a;
    float coverage = clamp((d - .5 + u_weight) / max(length(vec2(dFdx(d),dFdy(d))), .001) + .5,0.,1.);
    result = vec4(color.rgb, color.a*coverage);
}
