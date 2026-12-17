#version 300 es
precision highp float;
in vec2 a_position;
uniform mat4 u_viewProjection;
uniform mat4 u_movingVP;
out vec3 movingShadow;
uniform vec3 u_center, u_eye, u_intensity;
uniform vec2 u_extent;
uniform float u_clock;
uniform vec4 u_washMap;
uniform vec4 u_directionAB, u_directionCD, u_amplitude, u_frequency, u_speed, u_steepness;
out vec3 surface;
out vec3 normal;

void main() {
    // Snap the fine part of the grid to the world. All four waves propagate
    // in simulation XZ, then Z is reflected once for the camera.
    vec2 eye = vec2(u_eye.x,-u_eye.z);
    vec2 p = 2.*floor(eye*.5)+a_position;
    p = u_center.xz+clamp(p-u_center.xz,-u_extent,u_extent);
    vec4 x = vec4(u_directionAB.xz,u_directionCD.xz);
    vec4 z = vec4(u_directionAB.yw,u_directionCD.yw);
    vec4 phase = (p.x*x+p.y*z)*u_frequency+u_clock*u_speed;
    vec4 s = sin(phase)*u_amplitude, c = cos(phase)*u_amplitude;
    vec4 drift = u_steepness*c;
    vec3 move = u_intensity*vec3(dot(drift,x),dot(s,vec4(1.)),dot(drift,z));
    surface = vec3(p.x,u_center.y,p.y)+move;
    if (u_washMap.w>0.) {
        normal=vec3(0.,1.,0.);
        gl_Position=vec4((surface.xz-eye)*u_washMap.w,(u_center.y-surface.y)/1.5,1.);
        return;
    }
    vec4 slope = u_frequency*c;
    vec4 lateral = -u_frequency*u_steepness*s;
    vec3 dx = vec3(1.,0.,0.)+u_intensity*vec3(dot(lateral,x*x),dot(slope,x),dot(lateral,x*z));
    vec3 dz = vec3(0.,0.,1.)+u_intensity*vec3(dot(lateral,x*z),dot(slope,z),dot(lateral,z*z));
    normal = cross(dz,dx)*vec3(1.,1.,-1.);
    vec4 world=vec4(surface.xy,-surface.z,1.);
    movingShadow=(u_movingVP*world).xyz*.5+.5;
    gl_Position = u_viewProjection*world;
}
