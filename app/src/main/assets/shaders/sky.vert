#version 300 es
in vec2 a_position;
uniform mat4 u_inverse;
uniform vec3 u_eye;
out vec3 direction;
void main() {
    vec4 farPoint = u_inverse * vec4(a_position, .65, 1.);
    direction = farPoint.xyz / farPoint.w - u_eye;
    gl_Position = vec4(a_position, .999, 1.);
}
