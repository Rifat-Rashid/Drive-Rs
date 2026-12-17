#version 300 es
layout(location=0) in vec3 a_position;
layout(location=1) in vec3 a_normal;
layout(location=2) in vec2 a_texCoord0;
layout(location=3) in vec3 i_origin;
layout(location=4) in vec3 i_forward;
layout(location=5) in vec3 i_up;
uniform mat4 u_vp;
out vec2 uv;
out vec3 point, normal;
out float shade;
void main() {
    mat3 r=mat3(cross(i_up,i_forward),i_up,i_forward);
    vec3 n=r*a_normal;
    shade=.64+.48*max(0.,dot(n,normalize(vec3(.45,.85,-.35))));
    uv=vec2(a_texCoord0.x,1.-a_texCoord0.y);
    point=(i_origin+r*a_position)*vec3(1,1,-1);
    normal=n*vec3(1,1,-1);
    gl_Position=u_vp*vec4(point,1.);
}
