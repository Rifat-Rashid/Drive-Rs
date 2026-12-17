#version 300 es
precision highp float;
in vec3 a_position, a_velocity;
in vec4 a_spray; // radius, opacity, signed noise offset, normalized age
uniform mat4 u_viewProjection;
uniform vec3 u_right, u_up;
out vec2 local;
out vec3 spray;
flat out float illumination;

uniform highp sampler2DShadow u_moving;
// HEADLAMPS

void main() {
    int corner=gl_VertexID&3;
    local=2.*vec2(float(corner&1),float(corner>>1))-1.;
    vec2 v=vec2(dot(a_velocity,u_right),dot(a_velocity,u_up));
    float speed=length(v);
    v=speed>.01 ? v/speed : vec2(0.,1.);
    float radius=a_spray.x;
    float tail=a_spray.z>0. ? 1.3*radius+.009*min(22.,speed)
                            : radius+.006*min(17.,speed);
    vec2 p=vec2(v.y,-v.x)*(local.x*radius)+v*(local.y*tail);
    gl_Position=u_viewProjection*vec4(a_position+u_right*p.x+u_up*p.y,1.);
    spray=a_spray.yzw;
    illumination=scatter(a_position);
}
