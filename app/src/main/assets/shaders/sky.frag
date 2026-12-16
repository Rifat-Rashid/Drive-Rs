#version 300 es
precision highp float;
in vec3 direction;
uniform sampler2D u_cloud;
uniform bool u_garage, u_city;
uniform vec3 u_horizon, u_cloudTint, u_fog;
uniform vec3 u_sun, u_direction;
uniform float u_power;
out vec4 result;
void main() {
    vec3 d = normalize(direction);
    float altitude = max(0.,d.y);
    vec3 sky = mix(vec3(.49,.839,1.), vec3(.0004,.334,.901), sqrt(altitude));
    vec2 uv = vec2(atan(d.x,d.z)/6.2831853,asin(d.y)/3.1415926) * vec2(4.,-2.);
    float field = texture(u_cloud,uv).r;
    float amount = smoothstep(1.-.412909-.1145,1.-.412909+.1145,field)*.819967;
    sky = mix(sky, vec3(.843137,.866667,.905882),amount);
    sky = mix(vec3(.77,.84,.89),sky,smoothstep(-.055,.13,d.y));
    if (u_city) {
        sky = mix(u_fog,mix(u_horizon,u_cloudTint,amount),smoothstep(-.055,.13,d.y));
    } else if (u_garage) {
        // Horizon and upper sky sampled at the hangar entrance.
        sky = mix(vec3(.82,.78,.76),vec3(.81,.86,.88),smoothstep(0.,.14,d.y));
        sky = mix(sky,vec3(.52,.66,.72),smoothstep(.14,.47,d.y));
        sky = mix(sky,vec3(.86,.87,.89),amount);
        sky *= min(1.,u_power);
        sky += u_sun*u_power*pow(max(0.,dot(d,u_direction)),96.);
    }
    result = vec4(sky,1.);
}
