#version 300 es
precision highp float;
uniform float u_night;
in vec3 direction;
uniform sampler2D u_cloud;
uniform sampler2D u_grid;
uniform vec2 u_shaftScale;
uniform vec3 u_fogGrid;
uniform bool u_garage, u_city;
uniform bool u_enhanced;
uniform vec3 u_horizon, u_cloudTint, u_fog;
uniform vec3 u_sun, u_direction;
uniform float u_power;
out vec4 result;

// The same two horizon colors and solar direction feed distance fog in surface.frag.
uniform vec3 u_sunDirection, u_haze, u_scatter, u_zenith;
uniform vec4 u_weather; // cloud cover, storm, rainfall, road wetness
uniform float u_phase;
uniform float u_whiteout;

vec3 weatherSky(vec3 d) {
    float h = max(0.,d.y);
    float facing = clamp(dot(d,u_sunDirection),0.,1.);
    float forward = facing*facing;
    float storm = u_weather.y;
    float light = 1.-storm;
    float warmth = clamp(1.55*(u_scatter.r-u_scatter.b),0.,1.)*light;
    float dusk = 1.-smoothstep(.095,.24,u_sunDirection.y);
    vec3 haze = mix(u_haze,u_scatter,forward*forward);
    vec3 blue = mix(u_zenith,vec3(.02,.06,.19),.26*h);
    vec3 sky = mix(haze,blue,1.-1./(1.+8.5*h));
    sky += vec3(.005,.06,.085)*(1.-dusk)*light*(1.-h);

    // Project onto a cloud plane. No polar seam, including in probe faces.
    // Integral texture drifts close the loop. Independent scales shear the cloud edges.
    vec2 p = d.xz/(.24+h);
    vec2 uv = .23*p + vec2(.17,.56);
    vec2 drift = vec2(u_phase,0.);
    float fine = texture(u_cloud,uv*3.53-vec2(3.,1.)*u_phase).r;
    vec2 baseUV = uv-drift+.055*(fine-.73);
    float body = texture(u_cloud,baseUV).r;
    float wisps = texture(u_cloud,p*vec2(.20,.51)-vec2(1.,1.)*u_phase+.16*(fine-.73)).r;
    float field = .83*body+.17*fine;
    float threshold = .813-.162*u_weather.x;
    float cover = smoothstep(threshold-.028,threshold+.030,field);
    float thickness = smoothstep(threshold-.035,threshold+.133,field);
    float detail = smoothstep(.711,.881,wisps)*(1.-.72*storm);
    vec3 sunlight = mix(vec3(1.,.988,.929),vec3(1.,.57,.285),warmth);
    sky = mix(sky,mix(vec3(.97,.969,1.),sunlight,forward),.21*detail);

    // A sunward sample estimates self-shadowing. A second, wider offset picks up
    // silver linings even on dense clouds. Thunderheads have much darker bases.
    vec2 toward = u_sunDirection.xz-.16*p*u_sunDirection.y;
    float inner = texture(u_cloud,baseUV+.013*toward).r;
    float outer = texture(u_cloud,baseUV+.057*toward).r;
    float rim = smoothstep(0.,.093,body-inner);
    float energy = (body-outer)*6.7+.37*rim-.69*thickness + .69*(fine-.7);
    float lit = .5+energy/(1.+2.*abs(energy));
    vec3 shade = mix(vec3(.29,.421,.602),vec3(.316,.226,.423),dusk);
    shade = mix(shade,vec3(.117,.174,.244),storm);
    vec3 crest = mix(vec3(1.,.96,.943),sunlight,.36+forward*.59);
    crest = mix(crest,vec3(.495,.59,.686),storm);
    vec3 cloud = mix(shade,crest,lit);
    cloud += (sunlight*.21*rim + vec3(.163,.15,.126)*(1.-thickness))*(.63+.52*forward)*light;
    cloud += sunlight*(.14+.31*dusk)*forward*light*(1.-.85*thickness);
    cloud += (.60*wisps-.44)*storm;
    sky = mix(sky,cloud,cover);
    sky = mix(haze,sky,smoothstep(0.,.12,h));

    float scatter = 1./(1.+30.*(1.-facing));
    float core = 1./(1.+1300.*(1.-facing));
    float opening = (1.-cover*mix(.40,.96,thickness))*light;
    sky += sunlight*opening*(.39*scatter+.68*core)*smoothstep(0.,.13,h);
    float disc = smoothstep(.99977,.99984,facing);
    sky = mix(sky,vec3(1.,1.,.937),disc*opening);
    // Snow scatters against the cloud deck as well as distant geometry.
    // Let the peaks disappear into a continuous horizon during a squall.
    if (u_whiteout>0.) sky=mix(sky,haze,u_whiteout*(.96-.43*smoothstep(0.,.55,h)));
    return u_garage ? sky*clamp(u_power,.12,1.) : sky;
}

void main() {
    vec3 d = normalize(direction);
    if (u_enhanced) {
        vec3 sky=weatherSky(d);
        if (u_shaftScale.x>0.) {
            vec2 uv=gl_FragCoord.xy*u_shaftScale;
            if (u_fogGrid.z>0.) uv.x=min(uv.x,.5-u_fogGrid.z);
            float beam=texture(u_grid,uv).a;
            sky+=max(vec3(0.),1.-sky)*u_scatter*(.38*beam);
        }
        vec3 twilight=mix(vec3(.145,.165,.24),vec3(.022,.04,.095),smoothstep(.0,.55,d.y));
        twilight+=sky*vec3(.03,.052,.092);
        result = vec4(mix(sky,twilight,u_night),1.);
        return;
    }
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
