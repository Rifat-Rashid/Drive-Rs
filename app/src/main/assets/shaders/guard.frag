#version 300 es
precision highp float;
uniform sampler2D u_tex;
uniform vec3 u_color;
in vec2 uv;
in vec3 point,normal;
in float shade;
out vec4 result;

uniform highp sampler2DShadow u_moving;
// HEADLAMPS

void main() {
    vec3 n=normalize(normal)*u_carAxes;
    vec3 l=(point-u_leftLamp)*u_carAxes,r=(point-u_rightLamp)*u_carAxes;
    float energy=dippedBeam(l,faceforward(n,l,n),-1.,false)
                +dippedBeam(r,faceforward(n,r,n),1.,false);
    vec3 base=texture(u_tex,uv).rgb;
    vec3 ambient=base*shade*u_color;
    vec3 direct=(base*base+.008)*vec3(4.85,4.48,3.89)*(u_headlights*energy);
    result=vec4(sqrt(ambient*ambient+direct/(1.+direct)),1.);
}
