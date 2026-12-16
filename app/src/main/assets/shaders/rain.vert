#version 300 es
precision highp float;
precision highp int;
uniform mat4 u_viewProjection;
uniform vec3 u_eye, u_velocity;
uniform vec2 u_viewport;
uniform float u_time, u_rain;
out float opacity;

// One tapered triangle per drop. Hash the triangle number to avoid a dynamic
// vertex buffer or a stream of random numbers on the CPU.
vec3 seed(uint index) {
    uint bits = index*747796405u + 2891336453u;
    bits = ((bits >> ((bits >> 28u)+4u)) ^ bits)*277803737u;
    bits = (bits >> 22u) ^ bits;
    return vec3(bits & 1023u,(bits >> 10u) & 1023u,(bits >> 20u) & 1023u)/1024.;
}

void main() {
    vec3 drop = seed(uint(gl_VertexID/3));
    vec3 wind = vec3(3.,-13.-6.*drop.z,.9);
    // Recenter a periodic world-space shower around each eye without attaching
    // the rain to the camera. Opacity fades at all six faces of the cell.
    vec3 cell = vec3(24.,16.,24.);
    vec3 p = mod(drop*cell+wind*u_time-u_eye,cell)-.5*cell;
    vec4 head = u_viewProjection*vec4(u_eye+p,1.);
    float fade = (1.-smoothstep(75.,144.,dot(p.xz,p.xz))) *
                 (1.-smoothstep(5.,8.,abs(p.y))) * smoothstep(.45,2.,head.w);
    opacity = u_rain*fade*(.17+.27*drop.x);
    if (opacity<.003) {
        gl_Position=vec4(2.,2.,2.,1.);
        return;
    }
    // Relative motion stretches the streaks at speed. Screen-space width
    // keeps even the small rear-view target readable.
    vec3 motion = u_velocity-wind;
    vec4 tail = u_viewProjection*vec4(motion*min(.017,.72/max(1.,length(motion))),0.);
    vec2 axis = (tail.xy*head.w-head.xy*tail.w)*u_viewport;
    vec2 side = vec2(-axis.y,axis.x)*inversesqrt(max(.001,dot(axis,axis)));
    int corner = gl_VertexID%3;
    gl_Position = head;
    if (corner==2) {
        gl_Position+=tail;
        opacity=0.;
    } else {
        float width = max(1.2,u_viewport.y*.0023);
        gl_Position.xy+=side*(corner==0 ? -width : width)*head.w/u_viewport;
    }
}
