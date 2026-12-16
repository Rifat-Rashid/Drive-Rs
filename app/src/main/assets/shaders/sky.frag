#version 300 es
precision highp float;
in vec3 direction;
uniform sampler2D u_cloud;
uniform bool u_garage, u_city;
uniform bool u_enhanced;
uniform vec3 u_horizon, u_cloudTint, u_fog;
uniform vec3 u_sun, u_direction;
uniform float u_power;
out vec4 result;

// Match the outdoor key and distant haze in surface.frag.
const vec3 sunset = normalize(vec3(.50,.22,-.85));
vec3 eveningSky(vec3 d, vec2 uv, float field) {
    vec3 sun = u_garage ? u_direction : sunset;
    float facing = clamp(dot(d,sun),0.,1.);
    float phase = facing*facing;
    float height = max(0.,d.y);
    vec3 horizon = mix(vec3(.675,.795,.905),vec3(1.,.754,.535),phase*phase);
    vec3 blue = mix(vec3(.235,.583,.882),vec3(.038,.169,.443),sqrt(height));
    vec3 sky = mix(horizon,blue,smoothstep(-.05,.32,height));

    // Compare cloud densities toward the light to pick out the sunward rims.
    vec2 toward = vec2(d.z*sun.x-d.x*sun.z,d.y*facing-sun.y);
    float nearby = texture(u_cloud,uv + toward*.026).r;
    float rim = clamp((field-nearby)*9.,0.,1.);
    float density = smoothstep(.70,.89,field);
    float cover = smoothstep(.696,.811,field);
    float opening = 1.-.85*smoothstep(.806,.903,field);
    float glow = 1./(1.+38.*(1.-facing));
    float core = 1./(1.+1150.*(1.-facing));
    vec3 shade = mix(vec3(.81,.80,.838),vec3(.414,.498,.682),density);
    vec3 peach = mix(vec3(1.,.86,.738),vec3(1.,.635,.373),phase);
    vec3 cloud = mix(shade,peach,clamp(.70*rim + phase*(.58-.33*density) + .42*glow,0.,1.));
    cloud += vec3(.40,.255,.123)*rim*(.25+phase);
    sky = mix(sky,cloud,.93*cover);
    sky = mix(horizon,sky,smoothstep(0.,.145,height));
    sky += opening*(vec3(.39,.22,.106)*glow + vec3(.74,.62,.34)*core);
    sky = mix(sky,vec3(1.,1.,.94),opening*smoothstep(.99974,.99992,facing));
    // Keep the hangar entrance responsive to its own clock.
    return u_garage ? sky*clamp(u_power,.12,1.) : sky;
}

void main() {
    vec3 d = normalize(direction);
    float altitude = max(0.,d.y);
    vec3 sky = mix(vec3(.49,.839,1.), vec3(.0004,.334,.901), sqrt(altitude));
    vec2 uv = vec2(atan(d.x,d.z)/6.2831853,asin(d.y)/3.1415926) * vec2(4.,-2.);
    float field = texture(u_cloud,uv).r;
    if (u_enhanced) {
        result = vec4(eveningSky(d,uv,field),1.);
        return;
    }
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
