#version 300 es
precision highp float;
in vec3 surface;
in vec3 normal;
uniform highp sampler2D u_depth;
uniform sampler2D u_detail, u_cloud;
uniform vec3 u_eye, u_translucency, u_fog, u_optics, u_sun, u_haze, u_zenith;
uniform vec4 u_bumpTiling, u_bumpSpeed01, u_bumpSpeed23, u_sky;
uniform float u_clock, u_horizonGain;
out vec4 result;

vec2 ripple(vec2 uv) {
    return texture(u_detail,uv).rg*2.-1.;
}

vec3 skyColor(vec3 r, vec3 horizon) {
    float height = max(r.y,0.);
    vec2 p = r.xz/(.24+height);
    vec2 uv = .23*p + vec2(.17,.56);
    float fine = texture(u_cloud,uv*3.53-vec2(3.,1.)*u_sky.w).r;
    float field = .83*texture(u_cloud,uv-vec2(u_sky.w,0.)+.055*(fine-.73)).r+.17*fine;
    float shade = smoothstep(.78-.162*u_sky.x,.86-.162*u_sky.x,field);
    vec3 cloud = mix(vec3(.87,.90,.96),vec3(.23,.29,.37),u_sky.y);
    vec3 high = mix(u_zenith,cloud,shade);
    high = mix(high,vec3(.024,.044,.093),u_sky.z);
    return mix(horizon,high,1.-1./(1.+7.*height));
}

void main() {
    vec2 p = surface.xz;
    vec3 view = u_eye-vec3(surface.xy,-surface.z);
    float distanceToEye = length(view);
    view /= max(.001,distanceToEye);
    // Ground depth below mean sea level, sampled in the same frame as the waves.
    vec2 uv = (p-vec2(-5000.,-2981.))/vec2(2048.,6400.);
    float deep = uv.x<0. ? 12. : texture(u_depth,uv).r*15.-3.;
    float depth = max(.0,deep+surface.y-9.);
    vec2 motion = .05*vec2(u_clock);
    vec2 slope = ripple(p*(.1*u_bumpTiling.x)+u_bumpSpeed01.xy*motion);
    slope += .64*ripple(p*(.1*u_bumpTiling.y)+u_bumpSpeed01.zw*motion);
    slope += .36*ripple(p*(.1*u_bumpTiling.z)+u_bumpSpeed23.xy*motion);
    slope *= (1.2+.42*u_sky.y)*(1.-.62*smoothstep(45.,380.,distanceToEye));
    vec3 n = normalize(vec3(normal.x,max(.14,normal.y),normal.z)+vec3(slope.x,0.,-slope.y));
    float incidence = clamp(dot(view,n),0.,1.);
    vec3 ray = reflect(-view,n);
    float f0 = (u_optics.x-1.)/(u_optics.x+1.);
    float fresnel = f0*f0+(1.-f0*f0)*pow(1.-incidence,u_optics.y);
    float reflection = u_optics.z*(.10+.90*fresnel);
    float sun = (1.-.85*u_sky.y)*(1.-u_sky.z);
    vec3 haze = mix(u_haze,vec3(.145,.165,.24),u_sky.z);
    vec3 sky = skyColor(ray,haze);
    float light = clamp(dot(n,u_sun),0.,1.);
    float path = depth/sqrt(max(.01,1.-(1.-incidence*incidence)/(u_optics.x*u_optics.x)));
    float absorption = 1.-exp(-.30*path);
    vec3 shallows = mix(u_translucency,u_fog,.46)*vec3(1.,1.63,1.22);
    vec3 ocean = u_translucency*vec3(.49,.78,.83);
    vec3 body = mix(shallows,ocean,absorption)*(.64+.58*light);
    body *= mix(vec3(1.),vec3(.31,.49,.61),u_sky.y)*(1.-.86*u_sky.z);
    float crest = clamp((surface.y-8.72)*.9,0.,1.);
    body += vec3(.06,.215,.168)*sun*crest*(.32+.68*light);
    float sunDot = max(dot(ray,u_sun),0.);
    vec3 glint = sun*vec3(1.,.94,.76)*(.13*pow(sunDot,75.)+1.32*pow(sunDot,1800.));
    float fog = smoothstep(74.,615.,distanceToEye/max(1.,u_horizonGain));
    float through = .57*(1.-absorption)*(1.-reflection)*(1.-fog);
    vec3 color = body*(1.-through-reflection)+sky*reflection+glint;
    result = vec4(mix(color,haze,fog),1.-through);
}
