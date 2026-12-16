#version 300 es
precision highp float;
in vec2 a_position, a_texCoord0;
in vec4 a_color;
uniform vec4 u_glass;
out vec2 uv;
flat out vec4 detail;
void main() {
    // The same eye, focal length and ultrawide pillar spacing as the cockpit.
    float h=a_position.y;
    float x=(a_position.x*(1.+.000095*h)+43.)*u_glass.x;
    x*=1.+u_glass.y*(.17-.00013*h);
    float depth=1020.-.56*h;
    gl_Position=vec4(1.80405*vec2(x*(9./16.),-230.+.83*h),0.,depth);
    uv=a_texCoord0;
    detail=a_color;
}
