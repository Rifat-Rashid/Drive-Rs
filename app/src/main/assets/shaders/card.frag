#version 300 es
precision highp float;
in vec4 color;
in vec2 uv;
uniform sampler2D u_texture;
uniform vec4 u_strips;
out vec4 result;
void main() {
    vec4 photo = texture(u_texture,uv);
    float shade = uv.y < u_strips.x ? u_strips.y : uv.y >= u_strips.z ? u_strips.w : 1.;
    result = vec4(photo.rgb*color.rgb*shade,photo.a*color.a);
}
