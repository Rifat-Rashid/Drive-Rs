#version 300 es
precision highp float;
in vec2 uv;
flat in float front;
uniform sampler2D u_image;
uniform vec3 u_emission;
out vec4 result;
void main() {
    vec3 lens = texture(u_image,uv).rgb;
    // Keep white reversing lenses dark. Only the red part of a rear lens
    // contributes a dim running light. The brake pass remains independent.
    float red = max(0.,lens.r-max(lens.g,lens.b));
    vec3 light = mix(vec3(.31,.018,.008)*red,lens,front);
    result = vec4(light*sqrt(u_emission),0.);
}
