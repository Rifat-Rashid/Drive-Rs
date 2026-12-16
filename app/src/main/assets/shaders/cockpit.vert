#version 300 es
precision highp float;
in vec3 a_position,a_normal;
in vec4 a_color;
in vec2 a_texCoord0;
uniform mat4 u_model;
uniform float u_aspect;
uniform vec4 u_digits;
out vec3 tint,position,normal;
out vec2 uv;
flat out highp int kind;
void main() {
    tint=a_color.rgb;
    uv=a_texCoord0;
    normal=mat3(u_model)*a_normal;
    position=(u_model*vec4(a_position,1.)).xyz;
    kind=int(a_color.a+.5);
    if (kind==2) uv=a_position.xy;
    // Spread only the windshield surround on extra-wide phone displays.
    if (kind==10) position.x*=u_aspect*(9./16.);
    if (kind>=16) {
        int slot=(kind-16)/16;
        float glyph=float((kind-16)%16);
        float current=slot==0?u_digits.x:slot==1?u_digits.y:slot==2?u_digits.z:u_digits.w;
        if (abs(current-glyph)>.5) {
            gl_Position=vec4(-2.,0.,0.,1.);
            return;
        }
        if (slot!=3) position.x-=u_digits.y<0.?18.:u_digits.x<0.?9.:0.;
        kind=5;
    }
    float focal=1.80405;
    gl_Position=vec4(position.xy*focal/vec2(u_aspect,1.),
        -1.25*position.z-450.,-position.z);
}
