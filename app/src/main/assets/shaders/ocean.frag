#version 300 es
precision highp float;
in vec3 surface;
in vec3 normal;
in vec3 movingShadow;
uniform highp sampler2DShadow u_moving;
uniform vec4 u_shadowCrop;
uniform highp sampler2D u_depth;
uniform highp sampler2D u_wash;
uniform highp sampler2D u_surf;
uniform vec4 u_surfMap;
uniform vec4 u_washMap;
uniform vec3 u_center, u_drain;
uniform int u_wheelCount;
uniform vec4 u_sweep[20];
uniform float u_strength[20];
uniform sampler2D u_detail, u_cloud;
uniform vec3 u_eye, u_translucency, u_fog, u_optics, u_sun, u_haze, u_zenith;
uniform vec4 u_bumpTiling, u_bumpSpeed01, u_bumpSpeed23, u_sky;
uniform float u_clock, u_horizonGain;
out vec4 result;

// Test the displaced wave, not the submerged seabed. The two non-overlapping
// tiles use the same depth axis. Noise on the water hides the smaller kernel.
float waveShadow() {
    vec3 p=movingShadow;
    vec3 edge=abs(p-.5);
    float border=max(max(edge.x,edge.y),edge.z);
    if (border>=.49) return 1.;
    vec2 uv=(p.xy-.5)*u_shadowCrop.xy+.5;
    float light=1.;
    if (max(abs(uv.x-.5),abs(uv.y-.5))<.49) {
        vec3 q=vec3(.5*uv.x,.75*uv.y,p.z-.000012);
        vec3 stepUV=vec3(.42,.4875,0.)*u_shadowCrop.z;
        light=.25*(texture(u_moving,q+stepUV)+texture(u_moving,q-stepUV)
                  +texture(u_moving,q+stepUV*vec3(1.,-1.,1.))
                  +texture(u_moving,q-stepUV*vec3(1.,-1.,1.)));
    }
    if (u_shadowCrop.w>0.) {
        float other=texture(u_moving,vec3(.5+.5*p.x,.75*p.y,p.z-.00005));
        light=min(light,mix(other,1.,smoothstep(.35,.49,border)));
    }
    return light;
}

vec2 ripple(vec2 uv) {
    return texture(u_detail,uv).rg*2.-1.;
}

vec4 wash(vec2 p) {
    vec2 uv=(p-u_washMap.xy)*u_washMap.z+.5;
    if (u_washMap.z==0. || any(lessThan(uv,vec2(0.))) || any(greaterThan(uv,vec2(1.)))) return vec4(0.);
    return textureLod(u_wash,uv,0.);
}

vec4 receding(vec2 p) {
    vec3 old=max(vec3(0.),wash(p).gba-u_drain);
    float level=.5+(surface.y-u_center.y)/3.;
    float foam=old.z;
    vec2 car=p-vec2(u_eye.x,-u_eye.z);
    if (dot(car,car)<256.) for (int i=0;i<u_wheelCount;i++) {
        vec2 offset=p-u_sweep[i].xy;
        vec2 path=u_sweep[i].zw-u_sweep[i].xy;
        float f=clamp(dot(offset,path)/max(.0001,dot(path,path)),0.,1.);
        float power=u_strength[i];
        float band=1.-smoothstep(.12,.32+.55*power,length(offset-f*path));
        foam=max(foam,power*band);
    }
    // R is the waterline, G the draining film, B the slowly drying high-water
    // mark. A stores the foam left by wet tires, bumpers and sills.
    return vec4(level,max(old.xy,vec2(level)),foam);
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
    if (u_washMap.w>0.) {
        result=receding(p);
        return;
    }
    vec3 view = u_eye-vec3(surface.xy,-surface.z);
    float distanceToEye = length(view);
    view /= max(.001,distanceToEye);
    // Ground depth below mean sea level, sampled in the same frame as the waves.
    bool riviera=u_center.z< -6000.;
    vec2 uv = riviera ? (p-vec2(-8000.,-12000.))/vec2(20000.,3000.)
                      : (p-vec2(-5000.,-2981.))/vec2(2048.,6400.);
    float deep = uv.x<0. || uv.x>1. ? 12. : texture(u_depth,uv).r*15.-3.;
    float depth = max(.0,deep+surface.y-u_center.y);
    vec2 motion = .05*vec2(u_clock);
    vec2 slope = ripple(p*(.1*u_bumpTiling.x)+u_bumpSpeed01.xy*motion);
    slope += .64*ripple(p*(.1*u_bumpTiling.y)+u_bumpSpeed01.zw*motion);
    slope += .36*ripple(p*(.1*u_bumpTiling.z)+u_bumpSpeed23.xy*motion);
    slope *= (1.2+.42*u_sky.y)*(1.-.62*smoothstep(45.,380.,distanceToEye));
    // Break reflections along the sides of the contact wake. The wash buffer
    // has two texels per metre and stores the actual wet parts of the hull.
    float wake=distanceToEye<85. ? wash(p).a : 0.;
    vec2 current=vec2(0.);
    float lip=0.;
    vec2 offset=(p-u_surfMap.xy)*u_surfMap.z;
    if (u_surfMap.z>0. && all(lessThan(abs(offset),vec2(.5)))) {
        vec4 field=textureLod(u_surf,offset+.5,0.);
        float height=(field.r*255.-128.)*(u_surfMap.w/127.);
        float influence=1.-smoothstep(.24,.47,length(offset));
        // Keep the fast tire streaks but let the crest break on the incoming
        // side. In the lee the quiet, lower surface refills before it foams.
        float exposed=smoothstep(-.10,.14,height);
        wake*=mix(1.,.09+.78*exposed,influence);
        lip=smoothstep(.015,.83,field.a);
        current=(field.gb-.5)*(8.*influence)*max(lip,wake);
        slope+=current*.035+lip*(textureLod(u_detail,p*.31-motion,1.).rg-.485);
        wake=max(wake,lip);
    }
    if (wake>.005) {
        vec2 spread=vec2(wash(p-vec2(.35,0.)).a-wash(p+vec2(.35,0.)).a,
                         wash(p-vec2(0.,.35)).a-wash(p+vec2(0.,.35)).a);
        slope+=spread*(.38*wake)+wake*1.35*(textureLod(u_detail,p*.17-motion,1.).rg-.485);
    }
    vec3 n = normalize(vec3(normal.x,max(.14,normal.y),normal.z)+vec3(slope.x,0.,-slope.y));
    float incidence = clamp(dot(view,n),0.,1.);
    vec3 ray = reflect(-view,n);
    float f0 = (u_optics.x-1.)/(u_optics.x+1.);
    float fresnel = f0*f0+(1.-f0*f0)*pow(1.-incidence,u_optics.y);
    float reflection = u_optics.z*(.10+.90*fresnel);
    float visible=waveShadow();
    float sun = (1.-.85*u_sky.y)*(1.-u_sky.z)*visible;
    float shade=1.-.49*(1.-visible)*(1.-.88*u_sky.y)*(1.-.94*u_sky.z);
    vec3 haze = mix(u_haze,vec3(.145,.165,.24),u_sky.z);
    vec3 sky = skyColor(ray,haze);
    float light = clamp(dot(n,u_sun),0.,1.);
    float path = depth/sqrt(max(.01,1.-(1.-incidence*incidence)/(u_optics.x*u_optics.x)));
    float absorption = 1.-exp(-.30*path);
    vec3 shallows = mix(u_translucency,u_fog,.46)*vec3(1.,1.63,1.22);
    vec3 ocean = u_translucency*vec3(.49,.78,.83);
    if (riviera) {
        shallows=vec3(.028,.46,.39);
        ocean=vec3(.008,.13,.23);
    }
    vec3 body = mix(shallows,ocean,absorption)*(.64+.58*light)*shade;
    body *= mix(vec3(1.),vec3(.31,.49,.61),u_sky.y)*(1.-.86*u_sky.z);
    float crest = clamp((surface.y-8.72)*.9,0.,1.);
    body += vec3(.06,.215,.168)*sun*crest*(.32+.68*light);
    float sunDot = max(dot(ray,u_sun),0.);
    vec3 glint = sun*vec3(1.,.94,.76)*(.13*pow(sunDot,75.)+1.32*pow(sunDot,1800.));
    float fog = smoothstep(74.,615.,distanceToEye/max(1.,u_horizonGain));
    float through = .57*(1.-absorption)*(1.-reflection)*(1.-fog);
    vec3 color = body*(1.-through-reflection)+sky*reflection+glint;
    // A broken edge in the last handspan of water. The displaced height and
    // bed depth locate it, so wave crests offshore never acquire a white rim.
    if ((depth<.31 || wake>.005) && distanceToEye<185.) {
        vec2 q=p*.19+vec2(.04,-.021)*u_clock;
        vec2 froth=textureLod(u_detail,q,1.).rg-.485;
        vec2 bubbles=textureLod(u_detail,q*2.7+vec2(0.,.08*u_clock),1.).gr-.485;
        if (lip>.005) {
            // Cross-fade two staggered advection intervals. The filaments
            // slide with the deflected current without stretching indefinitely.
            float t=fract(u_clock*1.7);
            vec2 flow=.31*current;
            vec2 drift=mix(textureLod(u_detail,p*.53-flow*(t-.5),1.).gr,
                           textureLod(u_detail,p*.53-flow*(fract(t+.5)-.5),1.).gr,
                           abs(2.*t-1.))-.485;
            bubbles=mix(bubbles,drift,smoothstep(0.,.42,lip));
        }
        float lace=clamp(.44+dot(froth,vec2(9.,-8.))+dot(bubbles,vec2(11.,-7.)),0.,1.);
        float edge=1.-smoothstep(.018,.14+.14*lace,depth);
        float foam=max(.72*edge,wake)*(.21+.77*lace+.28*lip*(1.-lace))*(1.-smoothstep(48.,185.,distanceToEye));
        vec3 white=vec3(.83,.94,.96)*(1.-.33*u_sky.y)*(1.-.76*u_sky.z);
        color=mix(color,white*shade,foam);
        through*=1.-foam;
    }
    result = vec4(mix(color,haze,fog),1.-through);
}
