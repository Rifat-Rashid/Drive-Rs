#version 300 es
precision highp float;
in vec2 tex;
in vec3 normal;
in vec3 ray;
in vec3 panel;
in vec4 indirectLight;
in vec4 tint;
uniform sampler2D u_tex, u_floor;
uniform highp samplerCube u_environment, u_local;
uniform highp sampler2DShadow u_landscape, u_moving;
uniform highp sampler2D u_contact;
uniform vec4 u_shadowCrop; // XY crop, inverse tile size, occupied traffic tile
uniform vec2 u_contactScale;
uniform vec4 u_contactRect;
uniform vec4 u_poolPlane;
uniform mat4 u_puddleVP;
uniform sampler2D u_pavement;
uniform vec2 u_roadParams;
uniform vec4 u_roadProfile; // aggregate, repairs, wheel bands, atlas category
uniform vec4 u_asphalt; // 0 previous / 1 light / 2 detailed, wear, visible wetness, reflections
uniform vec2 u_wind;
uniform vec4 u_trail; // centre in simulation XZ, seconds modulo 64, 0 off / 1 detail / 2 live
uniform int u_groundSet;
uniform float u_capture;
in vec3 fixedShadow, farShadow, movingShadow;
in vec3 previousFixedShadow, previousFarShadow;
uniform vec4 u_shadowFrames; // near/far atlas rows, then previous weights
uniform int u_resolve;
uniform vec3 u_eye;
uniform vec4 u_flash;
uniform vec2 u_origin;
uniform vec4 u_scale;
uniform vec4 u_beach, u_seaBounds;
uniform highp sampler2D u_weights, u_ground0, u_ground1, u_ground2, u_ground3;
uniform bool u_garage, u_room, u_city;
uniform bool u_enhanced;
uniform vec4 u_foliageRange;
uniform vec4 u_landscapeDetail; // main world, ground finish, canopy finish, grass tier
uniform float u_worldScale;
uniform float u_terrainRange;
uniform vec3 u_citySun, u_cityDir, u_cityFog;
uniform vec2 u_cityRange;
uniform float u_cityPower;
uniform sampler2D u_grid, u_probe;
uniform vec4 u_gridSpec;
uniform vec3 u_roomSun, u_roomTint, u_spot, u_spotDir;
uniform vec4 u_roomPower, u_roomFog;
uniform vec3 u_roof, u_wall, u_floorLight;
uniform float u_ambient, u_reflect;
uniform highp int u_mode;
uniform int u_paint;
uniform vec3 u_base;
uniform vec3 u_inner;
uniform vec3 u_outer;
uniform vec4 u_finish;
vec3 linearRGB(vec3 c) {
    return mix(c/12.92,pow((c+.055)/1.055,vec3(2.4)),step(.04045,c));
}
vec3 displayRGB(vec3 c) {
    return mix(12.92*c,1.055*pow(max(c,vec3(0.)),vec3(1./2.4))-.055,step(.0031308,c));
}

// Enhanced outdoor lighting. Match the sun, horizon and weather in sky.frag.
uniform vec3 u_sunDirection, u_haze, u_scatter, u_zenith;
uniform vec4 u_weather; // cloud cover, storm, rainfall, road wetness
uniform vec4 u_bodyRain; // player velocity in render space, weather time in seconds
uniform mat4 u_model;
uniform sampler2D u_waterBreakup;
uniform float u_roadCapture;
uniform float u_night;
uniform int u_poolCount, u_trafficCount;
uniform vec4 u_street[10], u_autoLamp[3], u_autoDir[3];

// Pass specializations share the same material equations. The unspecialized
// program also serves Legacy, the garage and mixed or unknown world batches.
#ifdef OUTDOOR
#define u_enhanced true
#define u_room false
#define u_garage false
#endif

vec3 sunlightColor() {
    float height = smoothstep(.075,.45,u_sunDirection.y);
    vec3 key = mix(vec3(1.97,.88,.315),vec3(1.33,1.35,1.23),height);
    return key*(1.-.985*u_weather.y)*(1.-.96*u_night);
}

vec3 filmRGB(vec3 color) {
    // A soft shoulder leaves the body color intact below the highlight range.
    vec3 excess = max(vec3(0.),color-.76);
    return displayRGB(color - excess*excess/(excess+.24));
}

float shadowBorder(vec3 p) {
    vec3 e=abs(p-.5);
    return max(max(e.x,e.y),e.z);
}

// The player occupies the left tile, other actors the right. An actor outside
// the focused frustum can still shadow the car, so take the union of both.
float vehicleSun(vec3 p) {
    float border=shadowBorder(p);
    if (border>=.49) return 1.;
    float light=1.;
    float pixel=u_shadowCrop.z;
    vec2 uv=(p.xy-.5)*u_shadowCrop.xy+.5;
    if (max(abs(uv.x-.5),abs(uv.y-.5))<.49) {
        // Estimate light travel from the caster centre in metres. Grow the
        // penumbra along long sunset shadows, retaining fine wheel detail.
        float travel=max(0.,p.z*287.-151.);
        float radius=clamp(.66+.45*travel,.66,3.3);
        vec2 stepUV=vec2(.5,.75)*(pixel*radius);
        vec3 a=vec3(stepUV*vec2(.97,.24),0.);
        vec3 b=vec3(stepUV*vec2(-.69,.72),0.);
        vec3 c=vec3(stepUV*vec2(.28,.96),0.);
        vec3 q=vec3(.5*uv.x,.75*uv.y,p.z-.000012);
        light=.25*texture(u_moving,q)+.125*(texture(u_moving,q-a)+texture(u_moving,q+a)
                 +texture(u_moving,q-b)+texture(u_moving,q+b)
                 +texture(u_moving,q-c)+texture(u_moving,q+c));
    }
    if (u_shadowCrop.w>0.) {
        vec3 q=vec3(.5+.5*p.x,.75*p.y,p.z-.00005);
        vec3 a=vec3(.24,.21,0.)*pixel;
        vec3 b=vec3(-.14,.36,0.)*pixel;
        float traffic=.25*(texture(u_moving,q-a)+texture(u_moving,q+a)
                          +texture(u_moving,q-b)+texture(u_moving,q+b));
        light=min(light,mix(traffic,1.,smoothstep(.35,.49,border)));
    }
    return light;
}

// Keep each depth comparison in the projection that wrote it. Blend filtered
// light, never depths or screen pixels. Coverage travels with each near tile
// so the near/far transition also follows the car as the cache recentres.
vec2 nearSun(vec3 local,float row) {
    float border=shadowBorder(local);
    if (border>=.47) return vec2(0.);
    vec3 p=vec3(local.xy*.5+vec2(0.,row),local.z-.000066);
    const vec3 a=vec3(.66,.28,0.)/2048.;
    const vec3 b=vec3(-.28,.66,0.)/2048.;
    float shade=.25*(texture(u_landscape,p+a)+texture(u_landscape,p-a)
                    +texture(u_landscape,p+b)+texture(u_landscape,p-b));
    return vec2(shade,1.)*(1.-smoothstep(.34,.47,border));
}

float farSun(vec3 distant,float row) {
    float outer=shadowBorder(distant);
    if (outer>=.49) return 1.;
    vec3 q=vec3(distant.xy*.5+vec2(.5,row),distant.z-.00024);
    const vec3 tap=vec3(.43,.38,0.)/2048.;
    float shade=.5*(texture(u_landscape,q-tap)+texture(u_landscape,q+tap));
    return mix(shade,1.,smoothstep(.39,.49,outer));
}

float staticSun(vec3 local,vec3 distant) {
    vec2 close=nearSun(local,u_shadowFrames.x);
    if (u_shadowFrames.z>0.)
        close=mix(close,nearSun(previousFixedShadow,.5-u_shadowFrames.x),u_shadowFrames.z);
    if (close.y>=1.) return close.x;
    float broad=farSun(distant,u_shadowFrames.y);
    if (u_shadowFrames.w>0.)
        broad=mix(broad,farSun(previousFarShadow,.5-u_shadowFrames.y),u_shadowFrames.w);
    return close.x+(1.-close.y)*broad;
}

float daylight() {
    float scenery=staticSun(fixedShadow,farShadow);
    return min(scenery,vehicleSun(movingShadow));
}

// Estimate relief in metres from packed slope, roughness and marking coverage.
// Worn grooves sit below the slab. Painted stripes are slightly raised.
float roadRelief(vec4 detail) {
    vec2 slope=detail.rg*2.-1.;
    float steepness=dot(slope,slope);
    if (steepness>1.15) return 0.;
    float wear=smoothstep(.64,.96,detail.b);
    float groove=min(1.,3.*steepness);
    return mix(-.012*wear-.006*groove,.002,detail.a);
}

// The HUD and both sides of the shoulder share one signed distance field.
// Its 2.375 m samples locate the verge. The original meshes keep the exact edge.
vec2 shoulderUV(vec2 p) { return (p+vec2(4736.,4160.))/vec2(9728.,7296.); }
float shoulder(float sampleByte,float grit) {
    float metres=(sampleByte*255.-128.)*.25;
    return 1.-smoothstep(.14,2.52,abs(metres)+1.47*(grit-.5));
}

// Bend the scatter coordinates over broad irregular patches, identically on
// both sides of a mesh boundary. Keep the small silhouettes in world metres.
vec2 scatterBend(vec2 p) {
    vec2 wave=abs(2.*fract(mat2(.104,.053,-.037,.081)*p)-1.);
    return wave*wave*(3.-2.*wave);
}

// Read the surface tag and birth tick without interpolation, then filter
// the rut walls in world space. The field rolls by whole pages, never subpixels.
void tireRelief(vec2 p,bool road,float soft,inout vec3 c,inout vec3 n) {
    vec2 sim=p*vec2(1.,-1.);
    vec2 delta=abs(sim-u_trail.xy);
    float edge=max(delta.x,delta.y);
    if (u_trail.w<1.5 || edge>=13.9 || soft<.02) return;
    vec2 uv=fract(sim/32.);
    ivec2 at=ivec2(uv*768.);
    vec2 tag=road ? texelFetch(u_ground1,at,0).ba : texelFetch(u_waterBreakup,at,0).ba;
    if (tag.x==0. || (tag.x>.5)!=road) return;
    float age=mod(u_trail.z-63.75*tag.y+.125,64.);
    if (age>=16.) return;
    vec3 wall=road ? textureLod(u_ground1,uv,0.).rgb : textureLod(u_waterBreakup,uv,0.).rgb;
    float depth=clamp((255.*wall.b-(road ? 128. : 0.))/127.,0.,1.);
    float press=soft*depth*(1.-smoothstep(5.,16.,age))*(1.-smoothstep(11.,13.9,edge));
    vec2 lip=(wall.rg-.502)*vec2(1.,-1.);
    n=normalize(n+vec3(lip.x,0.,lip.y)*(.98*press));
    c*=1.-press*(road ? .35 : .56);
}

void roadside(vec2 p,vec2 dx,vec2 dy,float d2,inout vec3 c,inout vec3 n,inout vec4 detail) {
    float fade=1.-smoothstep(225.,1225.,d2);
    vec2 bend=scatterBend(p);
    vec4 grit=textureGrad(u_weights,p*.215+bend*.145,dx*.167,dy*.167);
    float edge=shoulder(textureLod(u_ground0,shoulderUV(p),0.).a,mix(grit.b,bend.x,.43));
    // The original signed distance map ends at the seam. Here the analytic
    // road cross-section supplies lateral UV, including at stacked bends.
    if (p.x>5000. || p.y>3000.) edge=u_roadProfile.w<0. ? 1. : 1.-smoothstep(.02,.12,min(tex.x,1.-tex.x));
    float weight=fade*(1.-detail.a)*smoothstep(.57,.85,n.y);
    float loose=max(float(u_roadProfile.w<0.),edge)*weight;
    // Work in the road albedo's display encoding. Keep the lane paint intact.
    c=mix(c,vec3(.39,.333,.267),.67*edge*weight);
    c*=1.+(grit.b-.5)*(.18*weight+1.39*loose);
    vec3 dryLeaf=mix(vec3(.41,.23,.1),vec3(.78,.52,.17),bend.y);
    c=mix(c,dryLeaf*(.64+.72*grit.b),grit.a*loose);
    detail.b=mix(detail.b,.91,.59*loose);
    n=normalize(n+vec3(grit.r-.502,0.,grit.g-.502)*(.17*weight+.94*loose));
    if (u_roadProfile.w<0.) tireRelief(p,true,fade,c,n);
}

// Use the mesh derivatives to convert a metric offset to UV on banked roads,
// including mirrored islands. Keep both textures on the original mip footprint.
vec3 roadSurface(vec3 n,bool asphalt,out vec4 detail,out vec4 sampleColor,out float bands) {
    vec3 x=-dFdx(ray), y=-dFdy(ray);
    vec2 a=dFdx(tex), b=dFdy(tex);
    float det=a.x*b.y-a.y*b.x;
    vec2 uv=tex;
    detail=textureGrad(u_pavement,uv,a,b);
    float d2=dot(ray,ray);
    float height=dot(n,ray);
    // Keep the print and repairs registered on detailed asphalt. The old
    // relief pass is retained for the loose surfaces and the original path.
    if (!asphalt && u_enhanced && d2<484. && height>.05 && abs(det)>=1e-12) {
        vec3 across=cross(y,n), along=cross(n,x);
        float area=dot(x,across);
        if (abs(area)>1e-12) {
            vec2 offset=a*dot(across,ray)+b*dot(along,ray);
            float fade=(1.-smoothstep(49.,484.,d2))*(1.-.62*u_weather.w);
            offset*=roadRelief(detail)*fade/(area*max(height,.16*sqrt(d2)));
            uv+=clamp(offset,vec2(-.012),vec2(.012));
            detail=textureGrad(u_pavement,uv,a,b);
        }
    }
    sampleColor=textureGrad(u_tex,uv,a,b);
    if (u_trail.w>.5 && d2<1225. && (!asphalt || u_asphalt.y>.5))
        roadside(u_eye.xz-ray.xz,x.xz,y.xz,d2,sampleColor.rgb,n,detail);
    bands=0.;
    if (abs(det)<1e-12) return n;
    vec3 t=x*b.y-y*a.y, v=y*a.x-x*b.x;
    if (asphalt && u_roadProfile.z>0.) {
        // Reject repurposed highway UVs spanning a whole junction or race
        // course. The two-lane ribbons repeat across roughly 10 to 16 m.
        float width=length(t)/abs(det);
        bands=u_roadProfile.z*smoothstep(6.,9.,width)*(1.-smoothstep(16.,20.,width));
    }
    vec2 xy=detail.rg*2.-1.;
    // Padding outside a normal atlas island can encode impossible unit normals.
    if (dot(xy,xy)>1.15) return n;
    xy*=u_roadParams.y*sign(det);
    vec3 slope=t*(xy.x*inversesqrt(max(dot(t,t),1e-22)))
              +v*(xy.y*inversesqrt(max(dot(v,v),1e-22)));
    return normalize(n*sqrt(max(.04,1.-dot(xy,xy)))+slope);
}

vec3 outdoorLight(vec3 n, float sunlight, bool cutout, float visibility) {
    vec3 bounce = mix(vec3(.072,.082,.113),vec3(.175,.234,.338),clamp(1.+n.y,0.,1.));
    vec3 sky = mix(bounce,vec3(.423,.507,.630),max(n.y,0.));
    float evening = 1.-smoothstep(.095,.219,u_sunDirection.y);
    sky *= 1.-vec3(.33,.48,.31)*evening-vec3(.38,.31,.22)*u_weather.y;
    // Relight the diffuse transport using the current sky and solar spectrum.
    // Keep the directional shadow and local light terms separate from the sky.
    vec3 fill=vec3(.17,.20,.25)+sunlightColor()*(.31*max(u_sunDirection.y,.08));
    float wrap=.18+.82*clamp(.68-.63*n.y,0.,1.);
    sky=sky*indirectLight.a+indirectLight.rgb*fill*wrap;
    float key = max(0.,.91*sunlight+.09);
    // Thin cutouts transmit part of the backlight.
    if (cutout) key += .36*max(0.,-sunlight);
    float strength = .26-.23*u_weather.y;
    return sky*(1.-strength*(1.-visibility)) + sunlightColor()*key*visibility;
}

// Stable 3D cells avoid seams at doors and UV islands. Four independent bytes
// give each cell an offset and lifetime without another material texture.
vec4 dropSeed(vec3 cell) {
    highp uvec3 k=uvec3(ivec3(floor(cell)));
    highp uint h=k.x*73856093u ^ k.y*19349663u ^ k.z*83492791u;
    h=(h^(h>>16u))*2246822519u;
    h=(h^(h>>13u))*3266489917u;
    h^=h>>16u;
    return vec4(uvec4(h,h>>8u,h>>16u,h>>24u)&255u)/255.;
}

// Return water coverage and contact rim. Tilt the reflected ray using the
// tangent component of each spherical cap, leaving the base coat underneath.
vec2 bodyWater(inout vec3 n,bool glass) {
    const mat3 grid=mat3(2.,3.,6., 6.,2.,-3., -3.,6.,-2.)/7.;
    vec3 p=grid*panel;
    vec3 dx=dFdx(panel), dy=dFdy(panel);
    float pixel=sqrt(max(dot(dx,dx),dot(dy,dy)));
    float rain=u_weather.z;
    float speed=smoothstep(2.,36.,length(u_bodyRain.xyz));
    // Water beads remain as the shower ends and drain faster at speed.
    float wet=max(rain,(.77-.42*speed)*smoothstep(.58,1.,u_weather.w));
    vec3 incoming=vec3(3.,-16.,.9)-u_bodyRain.xyz;
    float facing=max(0.,dot(-normalize(incoming),n));
    float exposure=wet*mix(glass ? .76 : .53,1.,facing)*smoothstep(-.42,.04,n.y);
    exposure*=1.-smoothstep(.009,.031,pixel);
    if (exposure<.005) return vec2(0.);
    mat3 toGrid=grid*transpose(mat3(u_model));
    vec3 up=toGrid*n;

    // Fine, pinned beads grow independently while it rains. The rotated
    // lattice keeps broad, flat panels from slicing through a single layer.
    vec3 q=p*31.+vec3(.31,.53,.17);
    vec4 seed=dropSeed(q);
    vec3 d=fract(q)-.5-.48*(seed.xyz-.5);
    float age=fract(u_bodyRain.w*(.19+.23*seed.x)+seed.y);
    float life=smoothstep(.0,.16,age)*(1.-smoothstep(.79,1.,age));
    float radius=(.15+.10*seed.w)*(.65+.35*wet)*(1.-.40*rain*(1.-life));
    float aa=max(.006,15.5*pixel);
    float bead=exposure*(1.-smoothstep(radius-aa,radius+aa,length(d)));
    vec3 tilt=bead*(d-up*dot(up,d))/max(radius,aa);

    // Project gravity and relative air drag onto the panel. The advancing
    // head leaves a narrower trail behind it, reversing with the airflow.
    vec3 flow=toGrid*(vec3(.09,-1.,.027)-.055*u_bodyRain.xyz);
    flow-=up*dot(up,flow);
    float pull=dot(flow,flow);
    flow*=inversesqrt(max(.0001,pull));
    q=p*7.+vec3(.73,.16,.84);
    seed=dropSeed(q);
    d=fract(q)-.5-.36*(seed.xyz-.5);
    float height=dot(up,d);
    d-=up*height;
    age=fract(u_bodyRain.w*(.34+.35*seed.z)+seed.w);
    float run=.17*pull/(.45+pull);
    float travel=2.*run*smoothstep(.08,.92,age);
    float live=smoothstep(0.,.13,age)*(1.-smoothstep(.78,1.,age));
    live*=exposure*rain*(1.-smoothstep(.075,.18,abs(height)));
    vec3 head=d+flow*(run-travel);
    vec3 wake=head+flow*clamp(-dot(head,flow),0.,travel);
    aa=max(.002,3.5*pixel);
    radius=.039+.024*seed.y;
    float drop=live*(1.-smoothstep(radius-aa,radius+aa,length(head)));
    float width=radius*(glass ? .47 : .34);
    float trail=live*min(1.,width/aa)*(1.-smoothstep(width-aa,width+aa,length(wake)));
    tilt+=drop*head/max(radius,aa)+.64*trail*wake/max(width,aa);
    n=normalize(n+.89*(tilt*toGrid));
    return vec2(max(bead,max(drop,.61*trail)),min(1.,dot(tilt,tilt)));
}

// Add a dielectric top layer over the existing color or metal, using the same
// environment lookup as the base layer. Gloss controls both coverage and focus.
vec3 clearcoat(vec3 base, vec3 probe, vec3 r, float edge, float gloss, bool glass, float visibility) {
    float finish = glass ? 1. : smoothstep(.24,.94,gloss);
    float fresnel = mix(glass ? .195 : .052,.835,edge);
    vec3 source;
    if (u_garage) {
        // The room probes contain the fixtures but very little of the walls.
        // Model their broad reflected light separately from the sharp highlights.
        float ceiling = smoothstep(-.12,.38,r.y);
        float h = r.y-.31+.13*r.x;
        float strip = 1./(1.+1900.*h*h);
        source = probe*2.15 + vec3(.09,.128,.19)*ceiling;
        source += vec3(.68,.833,1.)*strip*(.30+.70*finish);
    } else {
        float toward = clamp(dot(r,u_sunDirection),0.,1.);
        float sky = smoothstep(-.08,.22,r.y);
        vec3 tint = mix(u_haze,u_zenith,.72*sky);
        source = mix(probe*mix(vec3(1.08,1.,.78),vec3(.54,.67,.81),u_weather.y),tint*tint,.31*sky);
        // The baked probe has a midday sky. Blend in the warm horizon and
        // resolve the small solar reflection analytically at full resolution.
        float horizon = 1./(1.+65.*r.y*r.y);
        source += mix(u_haze*u_haze,u_scatter*u_scatter,toward*toward)*horizon;
        float spread = 1.-toward;
        float bloom = 1./(1.+128.*spread);
        float disk = 1./(1.+3300.*spread);
        // The local probe already contains the lit sky, horizon and nearby geometry.
        source = mix(source,probe,u_capture);
        source*=mix(.37+.63*indirectLight.a,1.,.64*u_capture);
        source += sunlightColor()*(2.46*bloom*bloom + 29.*disk*disk*finish)*visibility;
    }
    return mix(base,source,fresnel*finish);
}

// Outdoors u_floor holds the terrain profile. R stores floor height in metres,
// G varies the top of the layer and B measures shelter between nearby slopes.
uniform vec2 u_valleyScale;
uniform vec2 u_shaftScale;
uniform vec3 u_fogGrid; // signed sample offsets and half a texel at the atlas seam
float valleyDensity(vec3 p,float height) {
    if (p.x>5000. || p.z>3000.) return 0.;
    vec2 uv = p.xz*u_valleyScale + vec2(.5,3./7.);
    vec3 field = textureLod(u_floor,uv,0.).rgb;
    float above = p.y-255.*field.r;
    return field.b*smoothstep(-9.,-2.,above)*(1.-smoothstep(0.,6.+field.g*height,above));
}

vec3 valleyFog(vec3 color,vec3 v,float distanceToEye,vec3 horizon) {
    float stop = min(distanceToEye,312.);
    if (u_city || u_valleyScale.x==0. || stop<=10. || min(u_eye.y,u_eye.y-v.y*stop)>=240.)
        return color;
    // Integrate only the air in front of the fragment. Fixed intervals keep the
    // nearer banks stationary as distant scenery enters and leaves the view.
    float cool = 1.-smoothstep(.09,.42,u_sunDirection.y);
    float moisture = max(.48*u_weather.x,u_weather.w);
    float height = 12.+5.*cool+9.*moisture;
    vec3 span = clamp(stop-vec3(10.,72.,172.),vec3(0.),vec3(62.,100.,140.));
    float column;
    if (stop>=72. && u_shaftScale.x>0. && u_fogGrid.z>0. && u_resolve==1) {
        // A single bilinear fetch for all complete layers. The opaque scene
        // already reprojects these staggered samples with its depth-tested TAA.
        // Evaluate the one truncated layer at its own midpoint to avoid halos.
        vec2 uv=gl_FragCoord.xy*u_shaftScale-u_fogGrid.xy;
        uv.x=max(.5+uv.x,.5+u_fogGrid.z);
        vec3 field=textureLod(u_grid,uv,0.).rgb;
        column=62.*field.r;
        if (stop<172.) column+=span.y*valleyDensity(u_eye-v*(72.+.5*span.y),height);
        else {
            column+=100.*field.g;
            if (stop<312.) column+=span.z*valleyDensity(u_eye-v*(172.+.5*span.z),height);
            else column+=140.*field.b;
        }
    } else {
        column=span.x*valleyDensity(u_eye-v*(10.+.5*span.x),height);
        if (span.y>0.) column+=span.y*valleyDensity(u_eye-v*(72.+.5*span.y),height);
        if (span.z>0.) column+=span.z*valleyDensity(u_eye-v*(172.+.5*span.z),height);
    }
    float optical = column*(.0007+.002*cool+.0022*moisture)*(1.-.48*u_weather.z);
    float daylight = smoothstep(-.08,.25,u_sunDirection.y);
    vec3 mist = horizon*mix(vec3(.33,.40,.52),vec3(.96,.98,1.),daylight);
    return mix(color,mist,optical/(1.+optical));
}

uniform float u_whiteout;
vec3 atmosphere(vec3 color, vec3 v, float distanceToEye, float fog) {
    float facing = clamp(dot(-v,u_sunDirection),0.,1.);
    float phase = facing*facing;
    vec3 horizon = mix(u_haze,u_scatter,phase*phase);
    horizon=mix(horizon,vec3(.159,.18,.27),u_night);
    float density = (u_city ? .00056 : .00135) + .003*u_weather.y + .005*u_weather.z;
    float air = max(0.,distanceToEye/max(1.,u_worldScale)-14.)*density;
    if (fog<1.) color = valleyFog(color,v,distanceToEye,horizon);
    if (u_terrainRange>0.) {
        // Keep the low coastal haze but let the high slopes rise above it.
        float ridge=smoothstep(20.,185.,u_eye.y-v.y*distanceToEye);
        float storm=.68*u_weather.y+.32*u_weather.z;
        float optical=max(0.,distanceToEye-45.)*(.00085+.0026*storm)*(1.-.46*ridge);
        // Add a low haze layer across long valley views, fading it through
        // the western transition and keeping high ridges above the inversion.
        float east=smoothstep(5020.,5440.,u_eye.x-v.x*distanceToEye);
        float valley=1.-smoothstep(112.,380.,u_eye.y-v.y*distanceToEye*.65);
        optical+=max(0.,distanceToEye-135.)*.00031*east*valley;
        horizon=mix(horizon,mix(u_haze,u_zenith,.23),.48*ridge*(1.-u_night));
        float end=smoothstep(u_terrainRange*.68,u_terrainRange-32.,distanceToEye);
        color=mix(color,horizon,(optical+end)/(1.+optical));
    } else color=mix(color,horizon,(air+fog)/(1.+air));
    if (u_whiteout>0.) {
        // Forward scattering by windblown snow. Preserve contrast in the
        // immediate braking zone, then merge the skyline with the cloud deck.
        float depth=max(0.,distanceToEye-10.)*u_whiteout;
        color=mix(color,horizon,1.-exp2(-.016*depth));
    }
    if (u_shaftScale.x>0.) {
        // Stop in front of this surface. A single filtered lookup interpolates
        // adjacent camera rays, and the ramp interpolates depth along this ray.
        vec2 uv=gl_FragCoord.xy*u_shaftScale;
        if (u_fogGrid.z>0.) uv.x=min(uv.x,.5-u_fogGrid.z);
        vec4 beam=texture(u_grid,uv);
        vec4 ramp=clamp(distanceToEye*.1-vec4(0.,1.,2.,3.),0.,1.);
        float energy=dot(beam,ramp-vec4(ramp.yzw,0.));
        if (u_terrainRange>0.) energy*=1.-u_night;
        color+=max(vec3(0.),1.-color)*u_scatter*(.38*energy);
    }
    return color;
}

// Project the close-view texture onto the actual height of each slab. Its
// two gradients in world space are (1,.18,0) and (0,-.23,1). Adjacent road
// batches share this frame, including where the source UVs restart.
vec2 pavingPoint(vec3 p) { return p.xz+vec2(.18,-.23)*p.y; }

// A small capillary wave expands at each impact. Only solve this inside
// near, rain-exposed pools. The outer ring dies before reaching a cell edge.
vec2 ripple(vec2 p,float footprint) {
    vec2 at=p*2.17;
    vec4 seed=dropSeed(vec3(floor(at),3.));
    float t=fract(u_wind.x*95.492966+seed.z);
    vec2 delta=fract(at)-(.22+.56*seed.xy);
    float r=length(delta);
    float q=(r-.178*t)/(.017+footprint);
    return delta*q*max(0.,1.-q*q)*(1.-t)*(.5+seed.w);
}

// Return perceptual roughness, water film and standing water separately.
// All albedo operations below act on decoded linear light.
vec3 asphaltMaterial(inout vec3 c,inout vec3 n,vec4 detail,float bands) {
    float d2=dot(ray,ray);
    vec3 up=normalize(normal);
    vec2 p=pavingPoint(u_eye-ray);
    vec3 horizontal=-dFdx(ray), vertical=-dFdy(ray);
    vec2 dx=pavingPoint(horizontal), dy=pavingPoint(vertical);
    const mat2 turn=mat2(.8,.6,-.6,.8);
    // Rotate the broad field relative to the grain. Its low-frequency age
    // component controls which of the smaller repairs survive in each area.
    const mat2 district=turn*(1./137.);
    vec2 age=textureGrad(u_ground3,district*p,district*dx,district*dy).rg;
    vec4 field=textureGrad(u_ground3,p/29.7,dx/29.7,dy/29.7);
    float road=smoothstep(.74,.94,up.y);
    // The urban atlas shares its upper and right panels with non-road art.
    if (u_roadProfile.w>1.5)
        road*=float(tex.x<.50 && tex.y>.37);
    float paint=detail.a;
    float binder=road*(1.-paint);
    float margin=abs(fract(tex.x)-.5);
    float near=1.-smoothstep(625.,5184.,d2);
    float grain=0., pores=0.;
    vec2 tilt=vec2(0.);
    if (u_asphalt.x>1.5 && near>0.) {
        // RG slope, B porosity and A relative stone brightness. Both repeats
        // keep their own gradients. Rotate the fine slopes back before mixing.
        vec4 stone=textureGrad(u_ground2,p/1.63,dx/1.63,dy/1.63);
        tilt=stone.rg-.502;
        grain=stone.a-.493;
        pores=stone.b-.504;
        if (d2<100.) {
            const mat2 micro=turn*(1./.267);
            vec4 grit=textureGrad(u_ground2,micro*p,micro*dx,micro*dy);
            float fade=1.-smoothstep(6.,100.,d2);
            tilt+=((grit.rg-.502)*turn)*(.52*fade);
            grain+=(grit.a-.493)*(.89*fade);
        }
        if (bands>0. && d2<484.) {
            // Subdue the oversized flecks in wide source ribbons using the
            // same albedo at a coarser mip. Guard the stripes against bleed.
            float guard=smoothstep(.006,.026,margin)*(1.-smoothstep(.36,.406,margin));
            vec3 substrate=linearRGB(textureLod(u_tex,tex,3.7).rgb*tint.rgb);
            float soft=(1.-smoothstep(81.,484.,d2))*guard*bands*binder;
            c=mix(c,substrate,.54*soft);
        }
    }
    float strength=near*u_roadProfile.x;
    float broad=age.g-.5, local=field.g-.5;
    float weathered=0., seal=0., rubber=0., stain=0.;
    if (u_asphalt.y>.5) {
        float path=abs(abs(margin-.215)-.097+.036*local);
        float tires=bands*(1.-smoothstep(.011,.062,path));
        rubber=tires*(.46+.42*age.r+.25*local)*binder;
        float ageMask=smoothstep(.27,.63,age.g+.23*(age.r-.5));
        weathered=u_roadProfile.y*ageMask*binder;
        // Lower amplitudes reject colour compression at the patch boundary.
        float repair=smoothstep(.13,.7,field.b);
        seal=weathered*max(.72*repair,field.a);
        if (u_roadProfile.w>=1.)
            stain=smoothstep(.76,.89,field.r-.42*local)*weathered;
        // A few chips in the existing paint, with no change to coverage.
        c*=1.-paint*strength*(.026+.37*smoothstep(.19,.48,-grain));
        c*=1.-.32*rubber-.58*seal-.18*stain;
    }
    float flecks=(grain*1.38-.28*pores)*strength*(1.-.56*seal);
    c*=1.+binder*clamp(flecks+.66*broad+.58*local+.21*(field.r-.5),-.79,1.16);
    c*=1.+binder*vec3(.057,.012,-.085)*(broad+local);

    float gloss=clamp((1.-detail.b)*u_roadParams.x,0.,1.);
    float rough=clamp(.94-.59*gloss+.28*pores*strength+.065*local,.66,.95);
    rough=mix(rough,.58-.11*gloss,paint);
    rough-=.084*rubber+.092*seal+.075*stain;
    float film=u_weather.w*u_asphalt.z*road;
    float pool=0.;
    if (film>0.) {
        // Sheltered pavement receives very little rain. A thin film can
        // remain on grades, but drainage precludes deep pools above 8%.
        float sky=smoothstep(.17,.55,indirectLight.a);
        // Some sloping concrete sections have vertical shading normals.
        // Also check the actual triangle plane, independent of its winding.
        vec3 face=cross(horizontal,vertical);
        float grade2=dot(face.xz,face.xz)/max(dot(face,face),1e-24);
        float drainage=1.-smoothstep(.0004,.0064,max(dot(up.xz,up.xz),grade2));
        const mat2 runoff=mat2(.928,-.371,.371,.928)*(1./8.17);
        float dips=textureGrad(u_ground3,runoff*p,runoff*dx,runoff*dy).r;
        float basin=.59*field.r+.12*age.r+.29*dips+.085*rubber-.06*seal;
        film*=mix(.12,1.,sky);
        pool=sky*drainage*smoothstep(.43,.94,film)
            *smoothstep(.622-.066*film,.710-.066*film,basin);
        c*=1.-film*(.39-.26*paint+.05*local)-.12*pool;
        rough=mix(rough,.112+.303*rough+.12*local,film);
        rough=mix(rough,.16,pool);
    }

    // Project slopes onto the local tangent plane. This preserves the road
    // crown and rotation on curves independent of UV handedness.
    vec3 slope=vec3(tilt.x,dot(tilt,vec2(.18,-.23)),tilt.y);
    slope-=up*dot(up,slope);
    vec3 bumps=(n-up)*mix(.47,.26,paint)+slope*(.53*strength*binder);
    n=up+bumps*((1.-.51*film)*(1.-.92*pool));
    if (u_weather.z>0. && pool>.02 && d2<225. && u_asphalt.x>1.5) {
        float footprint=max(length(dx),length(dy));
        n.xz+=ripple(p,footprint)*(pool*u_weather.z*(1.-smoothstep(.012,.067,footprint)));
    }
    n=normalize(n);
    return vec3(rough,film,pool);
}

vec3 roadReflection(vec3 n,vec3 r,float pooling,float lod,bool asphalt) {
    vec3 tint = mix(u_haze,u_zenith,clamp(r.y,0.,1.));
    vec3 reflection = asphalt ? linearRGB(tint) : tint*tint;
    if (u_roadCapture>0. && u_asphalt.w>.5) {
        vec3 sampleRGB = textureLod(u_local,r,lod).rgb;
        reflection = mix(reflection,asphalt ? linearRGB(sampleRGB) : sampleRGB*sampleRGB,u_roadCapture);
    }
    if (pooling>0. && u_poolPlane.w>0.) {
        // Reproject from the camera that captured this frame, including on
        // ticks between captures. Reject other levels, banks and distant road.
        float height = u_poolPlane.w-dot(ray,u_poolPlane.xyz);
        float valid = (1.-smoothstep(.08,.42,abs(height)))
                      *smoothstep(.96,.997,dot(normal,u_poolPlane.xyz))
                      *(1.-smoothstep(34.,78.,length(ray)));
        vec4 clip = u_puddleVP*vec4(u_eye-ray,1.);
        vec2 uv = .5+.5*clip.xy/max(clip.w,.01);
        vec2 edge = min(uv,1.-uv);
        valid *= smoothstep(0.,.017,min(edge.x,edge.y))*step(.1,clip.w);
        // Water levels the road texture. Small residual ripples soften the
        // reflected silhouettes, especially in the rain.
        uv += (n.xz-normal.xz)*(.006+.012*u_weather.z);
        vec3 captured = textureLod(u_probe,uv,0.).rgb;
        reflection = mix(reflection,asphalt ? linearRGB(captured) : captured*captured,valid*pooling);
    }
    return reflection;
}

// Original Enhanced reflection path, also used for loose terrain.
vec3 wetRoad(vec3 base, vec3 n, vec3 v, float grazing, out float reflectivity) {
    vec3 world = u_eye-ray;
    float field = texture(u_waterBreakup,world.xz*.043).r;
    float fine = texture(u_waterBreakup,world.zx*.151+vec2(.37,.21)).r;
    float wet = u_weather.w*smoothstep(.51,.88,normal.y);
    float level = .829-.077*wet;
    float pooling = smoothstep(level-.013,level+.014,mix(field,fine,.22));
    vec3 smoothNormal = normalize(mix(n,normal,.91*pooling));
    vec3 reflection = roadReflection(n,reflect(-v,smoothNormal),pooling,4.2-2.65*pooling,false);
    float fresnel = .16+.66*grazing*grazing;
    reflectivity = u_asphalt.w>1.5 ? wet*(.14+.86*pooling)*(.36+.64*grazing) : 0.;
    return mix(base*(1.-.47*wet),reflection,fresnel*wet*(.17+.83*pooling));
}

uniform float u_brake;
uniform bool u_neon;
uniform highp mat4 u_projector;
uniform vec4 u_neonShape, u_neonColor;
uniform vec3 u_body;
uniform vec3 u_front;
uniform vec2 u_halfSize;
// HEADLAMPS
uniform int u_lensMode;
uniform vec4 u_lens;

// The street and traffic light lists contain only nearby sources in this lens.
vec3 roadLights(vec3 n,vec3 base,vec3 v,float gloss) {
    vec3 point=u_eye-ray;
    vec3 accent=vec3(0.);
    if (u_poolCount>0) {
        vec3 reflected=reflect(-v,n);
        float warm=0.;
        float shine=0.;
        for (int i=0;i<u_poolCount;i++) {
            vec3 d=u_street[i].xyz-point;
            float d2=dot(d,d);
            if (d2>625. || d.y<.1) continue;
            float inv=inversesqrt(max(d2,.04));
            vec3 l=d*inv;
            float falloff=smoothstep(.43,.95,l.y)*(1.-smoothstep(285.,625.,d2));
            float energy=falloff*u_street[i].w*(320./(55.+d2));
            warm+=max(0.,dot(n,l))*energy;
            float s=max(0.,dot(l,reflected));
            s*=s; s*=s; s*=s; s*=s;
            shine+=s*s*energy;
        }
        accent=vec3(1.,.62,.28)*u_night*((base+.014)*warm+gloss*.53*shine);
    }
    for (int i=0;i<u_trafficCount;i++) {
        vec3 axis=u_autoDir[i].xyz;
        vec3 delta=point-u_autoLamp[i].xyz;
        float z=dot(axis,delta)-1.8;
        if (z<0. || z>30.) continue;
        float lateral=abs(dot(delta.xz,vec2(axis.z,-axis.x)))-.74;
        float height=delta.y-(z+1.8)*axis.y-.12+.076*z;
        vec2 p=vec2(lateral,height)/vec2(.51+.31*z,.32+.195*z);
        float beam=1.-smoothstep(.02,1.28,dot(p,p));
        vec3 light=-delta+vec3(0.,.12,0.);
        float facing=max(0.,dot(n,light))*inversesqrt(max(dot(light,light),.04));
        float power=beam*(1.-smoothstep(17.,30.,z))*facing/(.11+facing);
        accent+=vec3(.79,.90,1.)*(base+.018)*power*2.8*u_autoLamp[i].w*u_headlights;
    }
    return accent;
}

float streetEmission() {
    int type=(u_mode>>26)&3;
    if (type==0) return 0.;
    if (type==1) return float(normal.y<-.68 && tex.y>.42 && tex.y<.62);
    if (type==2) return float(normal.y<-.44 && abs(tex.x-.54)<.013 && abs(tex.y-.475)<.021);
    return float(normal.y<-.32 && tex.y<.48);
}

vec3 headlamps(vec3 n,vec3 albedo,vec3 view) {
    // Row-vector multiplication applies the inverse of the car's rotation.
    vec3 p = (u_body-ray)*u_carAxes;
#if !defined(OUTDOOR) || defined(VEHICLES)
    if (u_resolve==3) {
        // Some cars have the lenses built into existing mesh parts. Keep
        // their own depth test, including any hardware in front of the lamp.
        // A chrome projector can protrude through its glass cover.
        if (u_mode!=u_lensMode && !(u_lensMode==2 && u_mode==4096)) return vec3(0.);
        vec3 delta=vec3(abs(p.x),p.yz)-u_lens.xyz;
        float radial=dot(delta,delta)/(u_lens.w*u_lens.w);
        float core=1.-smoothstep(.13,1.,radial);
        float facing=smoothstep(.24,.89,-dot(view,u_carAxes[2]));
        return vec3(4.7,4.32,3.78)*(core*facing*u_headlights);
    }
#endif
    float depth = min(u_leftLamp.z,u_rightLamp.z)-p.z;
    if (depth<.32 || depth>48. || abs(p.x)>1.+.70*depth) return vec3(0.);
    vec3 localNormal = n*u_carAxes;
    float energy = dippedBeam(p-u_leftLamp,localNormal,-1.,false)
                 + dippedBeam(p-u_rightLamp,localNormal,1.,false);
    return (albedo+.008)*vec3(4.85,4.48,3.89)*(u_headlights*energy);
}

// The upward-facing depth texture stores the lowest surface over each point.
// Measure clearance against the receiver's tangent plane so banked roads and
// sloping sand don't leave one side of the car apparently floating.
float underside(vec3 p,vec2 slope,vec2 delta,float reach) {
    float z=textureLod(u_contact,p.xy+delta*u_contactScale.x,0.).r;
    if (z>=1.) return 0.;
    float gap=(z-p.z)/u_contactScale.y-dot(slope,delta);
    float height=max(0.,gap)/reach;
    return smoothstep(-.18,-.04,gap)*(1.-smoothstep(.65,1.15,gap))/(1.+height*height);
}

float contactShade(vec3 offset,vec3 receiver) {
    if (any(lessThan(offset.xz,u_contactRect.xy)) || any(greaterThan(offset.xz,u_contactRect.zw))) return 1.;
    vec3 p = .5+offset.xzy*u_contactScale.xxy;
    vec3 edge = abs(p-.5);
    float extent = max(max(edge.x,edge.y),edge.z);
    if (extent>.49) return 1.;
    vec2 slope=-receiver.xz/max(.25,receiver.y);
    vec2 a=vec2(.042,.017),b=vec2(-a.y,a.x);
    float tire=underside(p,slope,a,.105)+underside(p,slope,-a,.105)
              +underside(p,slope,b,.105)+underside(p,slope,-b,.105);
    vec2 c=vec2(.118,.064),d=vec2(-c.y,c.x);
    vec2 e=vec2(.241,-.078),f=vec2(-e.y,e.x);
    float body=underside(p,slope,c,.38)+underside(p,slope,-c,.38)
              +underside(p,slope,d,.38)+underside(p,slope,-d,.38)
              +underside(p,slope,e,.38)+underside(p,slope,-e,.38)
              +underside(p,slope,f,.38)+underside(p,slope,-f,.38);
    float occlusion=.103*tire+.067*body;
    return 1.-occlusion*(1.-smoothstep(.37,.48,extent));
}

// Soft, rounded footprint on receivers near the player. No extra shadow pass.
float footprint(vec2 point) {
    vec2 local = vec2(dot(point,vec2(-u_front.z,u_front.x)),dot(point,u_front.xz));
    vec2 outside = max(abs(local)-u_halfSize+.36,vec2(0.));
    return length(outside)-.36;
}
out vec4 result;
// Reorient each projected slope into the receiver plane. A neutral sample
// leaves even a diagonal cliff normal unchanged across projection seams.
void rockRelief(sampler2D grain,vec3 p,vec3 x,vec3 y,float amount,inout vec3 c,inout vec3 n) {
    vec3 w=n*n;
    w*=w;
    w/=dot(w,vec3(1.));
    p*=.03125;
    x*=.03125;
    y*=.03125;
    vec3 a=textureGrad(grain,p.zy,x.zy,y.zy).rgb-.502;
    vec3 b=textureGrad(grain,p.xz,x.xz,y.xz).rgb-.502;
    vec3 d=textureGrad(grain,p.xy,x.xy,y.xy).rgb-.502;
    vec3 slope=w.x*vec3(0.,a.g,a.r)+w.y*vec3(b.r,0.,b.g)+w.z*vec3(d.r,d.g,0.);
    n=normalize(n+1.62*amount*(slope-n*dot(slope,n)));
    c*=1.+1.21*amount*dot(w,vec3(a.b,b.b,d.b));
}

void looseGround(vec3 p,vec3 x,vec3 y,float d2,vec4 layers,inout vec3 c,inout vec3 n) {
    float beachWeight=u_groundSet==1 ? layers.r : 0.;
    float grass=layers.a+(u_groundSet==0 ? layers.r : 0.);
    float stone=u_groundSet==1 ? layers.g : u_groundSet==2 ? layers.g+layers.b : .61*layers.b;
    float rock=max(stone,1.-smoothstep(.38,.84,n.y))*(1.-smoothstep(6400.,32400.,d2));
    if (rock>.03) rockRelief(u_pavement,p,x,y,rock,c,n);
    if (d2>=2304.) return;
    float near=1.-smoothstep(324.,2304.,d2);
    vec2 bend=scatterBend(p.xz);
    vec4 grit=textureGrad(u_pavement,p.xz*.215+bend*.145,x.xz*.167,y.xz*.167);
    vec4 bank=textureGrad(u_pavement,p.zx*.058,x.zx*.058,y.zx*.058);
    float edge=shoulder(textureLod(u_probe,shoulderUV(p.xz),0.).a,mix(grit.b,bend.x,.43))
               *smoothstep(.48,.88,n.y);
    if (p.x>5000. || p.z>3000.) edge=tint.r;
    float loose=near*(1.-.78*beachWeight)*(1.-.72*grass);
    float fragments=max(loose,near*edge);
    float leaf=grit.a*near*max(edge,grass)*(.67+.33*bank.b);
    float dirt=clamp(1.-stone-beachWeight-.85*grass,0.,1.);
    float mud=u_weather.w*near*max(dirt+grass*(.39-.3*bend.y),.59*edge);
    // Both road and verge converge towards the same eroded shoulder colour.
    c*=1.+grass*near*vec3(.52,.29,.13)*(bend.x+.47*bend.y-.735);
    c=mix(c,vec3(.126,.091,.058),.79*edge*near);
    c*=mix(vec3(1.),vec3(.62,.49,.41),mud);
    c*=1.+(grit.b-.502)*(.29*near+1.47*fragments)+(bank.b-.502)*.48*near;
    float pebble=smoothstep(.63,.8,grit.b)*max(near*edge,.36*fragments);
    c=mix(c,vec3(.34,.294,.239)*(.48+.67*bank.b),pebble);
    vec3 dryLeaf=mix(vec3(.14,.043,.01),vec3(.57,.236,.024),bend.y);
    c=mix(c,dryLeaf*(.55+.92*grit.b),leaf);
    vec2 tilt=(grit.rg-.502)*(.32*near+fragments)+(bank.gr-.502)*(.31*fragments);
    n=normalize(n+vec3(tilt.x,0.,tilt.y));
    tireRelief(p.xz,false,clamp(beachWeight+mud+.31*grass*u_weather.w,0.,1.),c,n);
}

// The packed alpha contains the same 512-square lattice as GroundCover.
// One bilinear lookup interpolates the four neighbouring lattice values.
float meadowField(vec2 grid) {
    vec2 f=fract(grid);
    vec2 uv=floor(grid)+f*f*(3.-2.*f)+.5;
    return textureLod(u_pavement,uv/512.,0.).a;
}

vec3 meadowCover(vec2 xz) {
    vec2 p=xz*vec2(1.,-1.); // simulation coordinates, including negative cells
    float broad=meadowField(mat2(19.,11.,-11.,19.)*p/1024.);
    float local=meadowField(mat2(27.,-15.,15.,27.)*p/128.);
    return vec3(broad,local,smoothstep(.43,.84,.59*broad+.41*local));
}

// Grazing rays can cross a whole four-metre tuft patch in a pixel.
// Keep the regional colour, fading only unresolved local variation.
vec3 filteredMeadow(vec3 field,vec2 x,vec2 y) {
    float pixel=max(dot(x,x),dot(y,y));
    field.y=mix(field.y,.5,smoothstep(.64,17.,pixel));
    field.x=mix(field.x,.5,smoothstep(81.,2209.,pixel));
    field.z=smoothstep(.43,.84,.59*field.x+.41*field.y);
    return field;
}

// Each axis and layer gets its own footprint. The vertical projections
// drop out on gentle slopes. Their phase is continuous across cell edges.
vec3 groundLayer(highp sampler2D source,vec3 p,vec3 x,vec3 y,vec3 w,float scale) {
    p*=scale;
    x*=scale;
    y*=scale;
    vec3 c=vec3(0.);
    if (w.y>0.) c+=w.y*textureGrad(source,p.xz,x.xz,y.xz).rgb;
    if (w.x>0.) c+=w.x*textureGrad(source,p.zy,x.zy,y.zy).rgb;
    if (w.z>0.) c+=w.z*textureGrad(source,p.xy,x.xy,y.xy).rgb;
    return c;
}

// Keep the original painted grass detail, moderating the strongly saturated
// base with the same deep meadow and pale straw endpoints as the clumps.
vec3 meadowColor(vec3 c,float lightGrass,float dry) {
    vec3 green=mix(vec3(.0865,.150,.0222),vec3(.238,.310,.0595),lightGrass);
    vec3 gold=mix(vec3(.287,.212,.0561),vec3(.474,.342,.100),lightGrass);
    float lightness=dot(c,vec3(.24,.68,.08))/mix(.098,.292,lightGrass);
    vec3 pigment=mix(green,gold,dry)*clamp(.46+.54*lightness,.47,1.72);
    return mix(c,pigment,.64+.25*dry);
}

// Reconstruct a shallow mineral relief from the painted strata. Transpose
// the screen-space gradient into a tangent displacement on the actual face.
vec3 mineralSlope(vec3 x,vec3 y,vec3 n,float h) {
    vec3 a=cross(y,n), b=cross(n,x);
    float area=dot(a,x);
    vec3 slope=(a*dFdx(h)+b*dFdy(h))*sign(area)/max(abs(area),1e-8);
    return slope*inversesqrt(1.+11.*dot(slope,slope));
}

// With a low chase camera the pixel footprint can be several times longer
// than it is wide. Two taps retain strands even on trilinear-only hardware.
vec3 groundBed(vec2 p,vec2 x,vec2 y,float d2) {
    float a=dot(x,x), b=dot(y,y);
    vec3 bed=vec3(0.);
    if (d2<169. && max(a,b)>2.*min(a,b)) {
        float stretch=smoothstep(2.*min(a,b),4.*min(a,b)+1e-12,max(a,b))*(1.-smoothstep(81.,169.,d2));
        vec2 tap=.25*stretch*(a>b ? x : y);
        if (a>b) x*=1.-.5*stretch;
        else y*=1.-.5*stretch;
        bed=.5*(textureGrad(u_pavement,p-tap,x,y).rgb+textureGrad(u_pavement,p+tap,x,y).rgb);
    } else bed=textureGrad(u_pavement,p,x,y).rgb;
    return bed;
}

vec3 landscapeGround(vec4 paint,vec3 p,vec3 dx,vec3 dy,float d2,inout vec3 n,out vec2 finish) {
    vec3 raw=meadowCover(p.xz);
    float region=meadowField(mat2(13.,-16.,16.,13.)*p.xz/4096.);
    // The original layers span 3.3 to 20.8 metres. Warp their sampling
    // gently under larger fields, keeping the paint itself in place.
    vec3 q=p+vec3(2.7*(raw.x-.5)+.41*(raw.y-.5),1.9*(region-.5),
                  4.1*(region-.5)+.64*(raw.x-.5)-.38*(raw.y-.5));
    vec3 x=dFdx(q),y=dFdy(q);
    vec3 field=filteredMeadow(raw,dx.xz,dy.xz);
    float broad=field.x, tuft=field.y, dry=field.z;
    vec3 axis=n*n;
    axis=max(axis*axis-.045,0.);
    axis/=dot(axis,vec3(1.));
    vec4 layers=max(paint-.009,0.);
    layers*=1.+vec4(tuft-broad,region-tuft,broad-region,.5-tuft)*.58;
    layers/=max(dot(layers,vec4(1.)),.001);
    float sand=u_groundSet==1 ? layers.r : 0.;
    float grass=layers.a+(u_groundSet==0 ? layers.r : 0.);
    float stone=u_groundSet==2 ? 1.-grass : u_groundSet==1 ? layers.g : layers.b;
    float soil=max(0.,1.-grass-sand-stone);
    vec3 c=vec3(0.);
    if (layers.r>0.) {
        vec3 r=groundLayer(u_ground0,q,x,y,axis,u_scale.x);
        c+=layers.r*(u_groundSet==0 ? meadowColor(r,1.,dry) : r);
    }
    if (layers.g>0.) c+=layers.g*groundLayer(u_ground1,q,x,y,axis,u_scale.y);
    if (layers.b>0.) c+=layers.b*groundLayer(u_ground2,q,x,y,axis,u_scale.z);
    if (layers.a>0.) c+=layers.a*meadowColor(groundLayer(u_ground3,q,x,y,axis,u_scale.w),0.,dry);
    float moisture=u_weather.w*(1.-.31*dry)*(.72+.28*broad)*(.48+.52*indirectLight.a);
    float roughness=.86-.085*stone+.05*grass+.10*(tuft-.5);
    vec3 slope=-mineralSlope(dx,dy,n,dot(c,vec3(.034,.042,.023)))*stone;
    c*=1.+(.35+.21*stone)*(region-.5)+.34*(broad-.5)+.15*(tuft-.5);
    float edge=0.;
    if (d2<14400.) {
        float near=1.-smoothstep(576.,14400.,d2);
        // The road still uses its original signed distance map. Alpha
        // gates the verge only where the deck and ground share a level.
        float distanceByte=textureLod(u_probe,shoulderUV(p.xz),0.).a;
        edge=shoulder(distanceByte,tuft)*smoothstep(.48,.88,n.y)*near*smoothstep(.25,.8,tint.a);
        if (p.x>5000. || p.z>3000.) edge=tint.r*near;
        c=mix(c,vec3(.126,.091,.058)*(.79+.42*broad),.82*edge);
        float bare=grass*(1.-edge)*smoothstep(.72,.98,dry)*near;
        c=mix(c,vec3(.145,.091,.049)*(.62+.68*tuft),.45*bare);
        float loose=max(edge,soil+.28*grass);
        if (d2<2704.) {
            float detail=1.-smoothstep(256.,2704.,d2);
            vec3 bed=groundBed(q.xz/2.41,x.xz/2.41,y.xz/2.41,d2);
            vec2 tilt=(bed.rg-.502)*(.54+.54*loose);
            float speck=bed.b-.419;
            float strands=0.;
            if (d2<400. && grass>.025) {
                const mat2 bend=mat2(.6,-.8,.8,.6);
                vec3 mat=textureGrad(u_pavement,bend*p.xz/1.51,bend*dx.xz/1.51,bend*dy.xz/1.51).rgb;
                float cover=grass*(1.-smoothstep(36.,400.,d2));
                tilt+=transpose(bend)*(mat.rg-.502)*(.37*cover);
                strands=(1.-smoothstep(.12,.37,mat.b))*cover;
            }
            if (d2<144.) {
                const mat2 turn=mat2(.8,.6,-.6,.8);
                vec3 grain=textureGrad(u_pavement,turn*p.xz/.269,turn*dx.xz/.269,turn*dy.xz/.269).rgb;
                float fine=1.-smoothstep(10.,144.,d2);
                tilt+=transpose(turn)*(grain.rg-.502)*(.31*fine);
                speck+=.48*fine*(grain.b-.419);
            }
            float contact=detail*axis.y;
            vec3 base=c;
            c*=1.+(.82+.47*loose)*speck*contact;
            float pebbles=smoothstep(.70,.89,bed.b)*contact*max(edge,.71*soil+.17*grass);
            c=mix(c,vec3(.272,.231,.186)*(.71+.54*tuft),pebbles);
            // Narrow fallen blades keep the grassy bed legible between tufts.
            // Only the dry field and eroded edge break into straw and litter.
            float stems=(1.-smoothstep(.10,.32,bed.b))*contact*max(edge,grass);
            float straw=smoothstep(.22,.87,dry+.17*broad+.57*(bed.r-.31));
            vec3 gold=mix(vec3(.263,.168,.048),vec3(.52,.365,.128),tuft);
            vec3 tips=mix(base*vec3(1.72,1.56,1.06),gold,straw);
            c=mix(c,tips,.92*strands*contact*(1.-edge));
            vec3 stem=mix(base*vec3(.68,.82,.81),gold*.77,straw);
            stem=mix(stem,vec3(.156,.086,.033)*(.62+.73*tuft),edge);
            c=mix(c,stem,.76*stems);
            slope+=vec3(tilt.x,0.,tilt.y)*contact;
            roughness-=.17*speck*contact;
        }
        tireRelief(p.xz,false,clamp(sand+moisture*(.38*grass+soil+.61*edge),0.,1.),c,n);
    }
    float mud=max(edge,soil);
    c*=mix(vec3(1.),vec3(.72,.76,.70)-.17*mud+.087*grass,moisture);
    n=normalize(n+(slope-n*dot(n,slope))*(1.-.23*moisture));
    finish=vec2(clamp(roughness-(.27+.14*mud+.11*stone)*moisture,.35,.98),moisture);
    return c;
}

// Preserve the two strongest layers in Legacy and the previous Enhanced mode.
vec3 originalTerrain(vec2 p,vec4 w,inout vec3 n) {
    // Count the layers ahead of each channel. Later channels win ties.
    vec3 beatR=step(w.rrr,w.gba);
    vec2 beatG=step(w.gg,w.ba);
    float beatB=step(w.b,w.a);
    vec4 rank=vec4(dot(beatR,vec3(1.)), 1.-beatR.x+beatG.x+beatG.y,
                   2.-beatR.y-beatG.x+beatB, 3.-beatR.z-beatG.y-beatB);
    vec4 pair=w*step(rank,vec4(1.));
    pair/=max(dot(pair,vec4(1.)),.001);
    vec3 x=-dFdx(ray),y=-dFdy(ray);
    vec3 point=u_eye-ray;
    float d2=dot(ray,ray);
    if (u_trail.w>.5 && d2<6400.) {
        // Keep transitional paint channels at their authored positions, then
        // break up the margins with stationary, filtered gravel and soil.
        vec3 fleck=textureGrad(u_pavement,point.xz*.096,x.xz*.096,y.xz*.096).rgb-.502;
        vec4 allLayers=w*max(1.+1.54*vec4(fleck,-fleck.b),.15);
        allLayers/=max(.001,dot(allLayers,vec4(1.)));
        pair=mix(allLayers,pair,smoothstep(1600.,6400.,d2));
    }
    // Use the weighted footprint for both layers. Differentiating the
    // selected UVs would pick a coarser mip wherever the ranking changes.
    float density=dot(pair,u_scale);
    vec2 dx=dFdx(p)*density, dy=dFdy(p)*density;
    vec3 c=vec3(0.);
    if (pair.x>0.) c+=textureGrad(u_ground0,p*u_scale.x,dx,dy).rgb*pair.x;
    if (pair.y>0.) c+=textureGrad(u_ground1,p*u_scale.y,dx,dy).rgb*pair.y;
    if (pair.z>0.) c+=textureGrad(u_ground2,p*u_scale.z,dx,dy).rgb*pair.z;
    if (pair.w>0.) c+=textureGrad(u_ground3,p*u_scale.w,dx,dy).rgb*pair.w;
    if (u_trail.w>.5 && d2<32400.) looseGround(point,x,y,d2,pair,c,n);
    return c;
}

vec3 terrain(vec2 p,out float sand,inout vec3 n,out vec2 finish) {
    vec2 st=p*.001+vec2(0.,1.);
    vec2 page=vec2(textureSize(u_weights,0));
    vec4 w=texture(u_weights,(st*(page-1.)+.5)/page);
    sand=w.r;
    finish=vec2(1.,0.);
    vec3 c=vec3(0.);
    if (u_landscapeDetail.y>.5)
        c=landscapeGround(w,u_eye-ray,-dFdx(ray),-dFdy(ray),dot(ray,ray),n,finish);
    else c=originalTerrain(p,w,n);
    return c;
}

// The sand is layer zero only in terrain batches identified by the renderer.
// The displaced water and both high-water marks use simulation XZ, like ocean.vert.
float beach(float weight,inout vec3 albedo,inout vec3 n,out float glint) {
    glint=0.;
    float pixel=max(length(dFdx(ray.xz)),length(dFdy(ray.xz)));
    float sand=smoothstep(.08,.95,weight);
    if (sand<.001) return 0.;
    vec2 p=vec2(u_eye.x-ray.x,ray.z-u_eye.z);
    float h=u_eye.y-ray.y-u_beach.w;
    float near=1.-smoothstep(32.,126.,length(ray));
    // Resample the local sand at oblique angles and different scales. Coarse
    // mottling breaks up repeats and gives the capillary fringe a porous edge.
    vec2 q=mat2(.8,.6,-.6,.8)*p;
    float mottle=clamp(22.*(textureLod(u_ground0,q*.027,3.).r-.404),-1.,1.)*near;
    vec2 grain=vec2(0.);
    if (near>0.) {
        float mip=max(0.,log2(max(.001,pixel*268.)));
        grain=textureLod(u_ground0,q*.523,mip).rg-vec2(.404,.290);
        grain*=near;
    }
    float damp=0., film=0.;
    if (h<1.8 && all(greaterThanEqual(p,u_seaBounds.xy)) && all(lessThanEqual(p,u_seaBounds.zw))) {
        float y=h+.105*mottle+.14*grain.x;
        damp=.78*(1.-smoothstep(.32,1.58,y));
        vec2 offset=(p-u_beach.xy)*u_beach.z;
        float edge=max(abs(offset.x),abs(offset.y));
        if (u_beach.z>0. && edge<.5) {
            vec3 levels=3.*(textureLod(u_tex,.5+offset,0.).rgb-.5);
            float fade=1.-smoothstep(.33,.5,edge);
            float wash=1.-smoothstep(0.,.38,h-levels.r);
            float stain=1.-smoothstep(-.05,.19,y-levels.b);
            damp=max(damp,fade*max(wash,.93*stain));
            // Newly exposed sand still mirrors the sky. Break up and drain
            // this thin sheet before the slower high-water stain disappears.
            float exposed=smoothstep(-.10,.02,h-levels.r);
            film=exposed*fade*(1.-smoothstep(-.13,.19,h-levels.g+.11*mottle+.24*grain.x));
            glint=smoothstep(.041,.119,grain.x+.022*mottle);
        }
    }
    float dry=1.-damp;
    // Fine, wind-sculpted ridges flatten as the grains pack down. Fade at the
    // pixel footprint before the crests become narrower than two samples.
    float relief=(1.-smoothstep(.029,.145,pixel))*near*dry;
    float ridge=0.;
    if (relief>0.) {
        float flow=dot(p,vec2(.62,-1.15))+1.45*sin(dot(p,vec2(.41,.78)));
        float fold=dot(p,vec2(1.18,.79))+1.8*sin(dot(q,vec2(-.84,.27)));
        float ripple=dot(p,vec2(13.8,4.8))+4.7*sin(flow)+2.9*sin(fold)+.88*mottle;
        ridge=.75*relief*(.58+.36*mottle)*(.77+.23*cos(flow-fold))*(sin(ripple)+.24*sin(2.*ripple));
    }
    vec2 slope=vec2(.1,-.031)*ridge+vec2(grain.x,grain.y-1.5*grain.x)*(.32-.23*damp);
    n=normalize(n+sand*vec3(slope.x,0.,slope.y));
    vec3 tint=mix(vec3(1.075,1.095,1.18),vec3(.455,.375,.335),damp);
    float textureLight=1.+(.10*mottle+.95*grain.x+.058*ridge)*(1.-.54*damp);
    albedo*=mix(vec3(1.),tint*textureLight,sand);
    return sand*film;
}

// The five nonempty faces of the room probe. A one-texel apron handles cube seams.
vec3 fixtureReflection(vec3 r) {
    if (r.y<=0.) return vec3(0.);
    vec3 a = abs(r);
    float face;
    vec2 coord;
    if (a.y>=max(a.x,a.z)) {
        face = 4.;
        coord = r.xz/a.y;
    } else if (a.x>=a.z) {
        face = r.x>0. ? 0. : 1.;
        coord = r.zy/a.x;
    } else {
        face = r.z>0. ? 2. : 3.;
        coord = r.xy/a.z;
    }
    vec2 size=vec2(textureSize(u_probe,0));
    vec2 uv = (coord*.5+.5)*(size.y-2.)+1.;
    uv.x += face*size.y;
    vec4 sampleLight = textureLod(u_probe,uv/size,0.);
    return linearRGB(sampleLight.rgb) * u_reflect;
}

// Mobile GGX with perceptual roughness as input.
float highlight(vec3 n,vec3 v,vec3 l,float rough) {
    vec3 h = v+l;
    h *= inversesqrt(max(.001,dot(h,h)));
    float nh = max(0.,dot(n,h));
    float lh = max(0.,dot(l,h));
    float a = rough*rough;
    float d = 1.00001+nh*nh*(a*a-1.);
    return clamp(a*a / (d*d * max(.1,lh*lh) * (4.*a+2.))-.0001,0.,100.);
}

float attenuation(float d2,float range) {
    float q = d2/(range*range);
    return (1.-smoothstep(.8,1.,q))/(1.+25.*q);
}

vec3 gridLight(vec3 point, vec3 n, vec3 v, float rough, out vec3 spec) {
    // Four surrounding fixtures, with the grid in the scene's positive-Z frame.
    vec2 size = vec2(textureSize(u_grid,0));
    vec2 at = point.xz * vec2(1.,-1.)/u_gridSpec.x + size*.5;
    vec2 cell = floor(at);
    vec3 diffuse = vec3(0.);
    spec = vec3(0.);
    for (int i=0;i<4;i++) {
        vec2 index = cell + vec2(i%2,i/2);
        if (any(lessThan(index,vec2(0.))) || any(greaterThanEqual(index,size))) continue;
        vec2 dxz = (index-at) * vec2(1.,-1.) * u_gridSpec.x;
        vec3 delta = vec3(dxz.x,u_gridSpec.y-point.y,dxz.y);
        float d2 = max(.0001,dot(delta,delta));
        vec3 L = delta*inversesqrt(d2);
        vec4 source = texelFetch(u_grid,ivec2(index),0);
        // The room stores intensities in display space. Apply power before converting to linear RGB.
        vec3 energy = linearRGB(source.rgb * (source.a*u_gridSpec.w)) * attenuation(d2,u_gridSpec.z);
        float facing = max(0.,dot(n,L));
        diffuse += facing*energy;
        spec += facing*energy*highlight(n,v,L,rough);
    }
    return diffuse;
}

vec4 showroom(vec3 n, vec3 v, vec3 base, float red, vec4 wet, float gloss, bool painted) {
    bool slab = (u_mode & 256)!=0;
    bool wheel = (u_mode & 1024)!=0;
    bool glass = (u_mode & 2)!=0;
    vec3 p = u_eye-ray;
    float metal = painted ? u_finish.z : slab ? wet.b : 0.;
    if ((u_mode & 4096)!=0) {
        metal=.21;
        gloss=.83;
    } else if (wheel) {
        // Estimate rubber and metal from the available albedo. See the wheel material survey.
        metal = smoothstep(20./255.,45./255.,red);
        gloss = mix(131.,204.,metal) * (.711/255.);
    } else if (!slab && !painted && !glass) gloss = .5;
    float rough=1.-gloss;
    vec3 spec;
    vec3 grid = gridLight(p,n,v,rough,spec);
    vec3 irradiance = mix(linearRGB(u_wall),linearRGB(n.y>0. ? u_roof : u_floorLight),abs(n.y));
    vec3 light = irradiance*u_ambient + grid;
    if (!(slab && n.y<0.)) {
        vec3 toSpot = u_spot-p;
        float d2 = max(.0001,dot(toSpot,toSpot));
        vec3 L = toSpot*inversesqrt(d2);
        float cone = smoothstep(u_roomPower.z,1.,dot(-L,u_spotDir));
        vec3 spot = linearRGB(u_roomTint*u_roomPower.y) * (cone * attenuation(d2,u_roomPower.w) * max(0.,dot(n,L)));
        vec3 sun = linearRGB(u_roomTint*u_roomPower.x) * max(0.,dot(n,u_roomSun));
        light += sun+spot;
        spec += spot*highlight(n,v,L,rough)+sun*highlight(n,v,u_roomSun,rough);
    }

    float k = .96*(1.-metal);
    vec3 f0 = mix(vec3(.04),base,metal);
    float grazing=clamp(1.+gloss-k,0.,1.);
    float edge=pow(1.-clamp(dot(n,v),0.,1.),4.);
    // Filter flat concrete for the low-resolution probe, retaining the stronger seam normals.
    vec3 probeNormal = n;
    if (slab) probeNormal = normalize(mix(normal,n,smoothstep(.04,.1,length(n.xz))));
    vec3 reflection = fixtureReflection(reflect(-v,probeNormal));
    vec3 indirect = reflection * mix(f0,vec3(grazing),edge) * (1.-rough*rough*rough*(.6-.08*rough));
    // Match the observed floor and rim response with the available packed material channels.
    if (slab && n.y>0.) {
        spec *= .30;
        indirect *= .55;
    }
    if (wheel) spec *= .2;
    vec3 sum = base*light*k + spec*f0 + indirect;
    if (u_enhanced && (painted || glass || (u_mode & 4096)!=0)) {
        vec3 reflectionRay = reflect(-v,n);
        vec3 layer = glass ? base*light*.18 + spec*f0 :
                     base*light*k + spec*f0 + indirect*metal;
        layer += vec3(.052,.078,.12)*base*(.5+.5*n.y);
        vec3 coat = clearcoat(layer,reflection,reflectionRay,edge,gloss,glass,1.);
        float opacity = glass ? ((u_mode & 16)!=0 ? .27843 : tint.a) : 1.;
        return vec4(filmRGB(coat),opacity);
    }
    if (painted) sum = mix(sum,vec3(dot(sum,vec3(.2126,.7152,.0722))),.06);
    vec3 lit = displayRGB(sum);
    float alpha = 1.;
    if (glass) {
        lit = displayRGB(base*light*.25 + spec*f0 + indirect);
        alpha = (u_mode & 16)!=0 ? .27843 : tint.a;
    }
    return vec4(lit,alpha);
}

// Soft, cool light on the open slopes. The warm low sun is below the
// horizon at night, but the shape of the rock is still readable.
vec3 ridgeLight(vec3 n,float altitude) {
    float moon=max(0.,dot(n,vec3(-.70,.56,.44)));
    return vec3(.155,.228,.355)*moon*moon*u_night*smoothstep(15.,80.,altitude);
}

vec3 distantRock(vec3 p,vec3 n) {
    // The filtered terrain map carries the painted colours. Project rock
    // detail on all three axes so vertical faces don't turn into streaks.
    vec3 w=n*n;
    w*=w;
    w/=dot(w,vec3(1.));
    vec3 a=texture(u_weights,p.zy*.026).rgb;
    vec3 b=texture(u_weights,p.xz*.021).rgb;
    vec3 c=texture(u_weights,p.xy*.026).rgb;
    vec3 grain=(a*w.x+b*w.y+c*w.z)*2.38;
    return mix(vec3(1.),clamp(grain*grain,.32,2.2),.42+.54*(1.-n.y));
}

// Thin leaves scatter some incident light towards the viewer. Allow a
// soft wrap over both sides but apply the actual sun and shadow visibility.
vec3 plantLight(vec3 n,vec3 v,vec3 base,float visibility,bool blade,bool bark,float damp) {
    float nl=dot(n,u_sunDirection);
    float facing=max(0.,dot(-v,u_sunDirection));
    float forward=facing*facing;
    float through=bark ? 0. : (.16+.36*forward*forward)*(.20+.8*max(0.,-nl));
    vec3 scatter=base*vec3(1.13,1.,.67)*through*(1.-u_night);
    float rough=bark ? .87-.19*damp : (blade ? .79 : .74)-.28*damp;
    float shine=(bark ? .013 : .017+.011*damp)*max(0.,nl)*highlight(n,v,u_sunDirection,rough);
    return sunlightColor()*visibility*(scatter+min(.085,shine));
}

// Use the ordinary atmospheric pass for lakes too. The low frequency colour
// is shared by both ranges, so the distant surface needs no second reflection.
float alpineHaze(float meters,float x) {
    float base=smoothstep(76.,575.,meters);
    if (u_terrainRange<=0. || x<5000.) return base;
    float fog=1.-exp(-max(0.,meters-48.)*.00073);
    float fade=smoothstep(.68*u_terrainRange,u_terrainRange-22.,meters);
    return mix(base,mix(fog,1.,fade),smoothstep(5000.,5210.,u_eye.x));
}

vec3 deepLake() {
    return u_enhanced ? mix(vec3(.080,.213,.251),vec3(.007,.018,.032),u_night)
            : vec3(.092,.235,.264);
}

#if !defined(OUTDOOR) || defined(ROADS)
uniform float u_lakeTime;
uniform vec4 u_lakeZone; // centre in simulation XZ, inverse span, representative height

// The periodic part of this atlas has a 16-texel guard, including at mip 4.
vec4 lakeNoise(vec2 uv,float mip,vec2 size) {
    vec2 q=vec2(16.,size.y-176.)+160.*fract(uv);
    return textureLod(u_tex,q/size,clamp(mip,0.,4.));
}

vec3 lakeSurface(vec3 p,vec3 v,float meters,float visibility) {
    vec3 deep=deepLake();
    if (meters>=490.) return deep;
    vec2 size=vec2(textureSize(u_tex,0));
    vec2 extent=size-vec2(0.,192.);
    vec2 xz=vec2(p.x,-p.z);
    float t=u_lakeTime;
    float mip=log2(max(.01,meters)*.014);
    mat2 twist=mat2(.8,.6,-.6,.8);
    vec4 a=lakeNoise(xz*.024+vec2(1.,-3.)*t,mip,size);
    vec4 b=lakeNoise(twist*xz*.072+vec2(4.,-7.)*t,mip+1.25,size);
    vec4 c=lakeNoise(xz.yx*.244+vec2(-11.,9.)*t,mip+3.,size);
    vec2 slope=(a.rg-.502)*.075+((b.rg-.502)*twist)*.052+(c.gr-.502)*.031;
    float storm=u_enhanced ? u_weather.y : 0.;
    float night=u_enhanced ? u_night : 0.;
    float day=1.-.91*night;
    slope*=(.68+.64*a.b)*(1.+1.23*storm);
    // Combine the travelling ripples with the local simulated vehicle wake.
    float foam=0.;
    vec2 offset=(xz-u_lakeZone.xy)*u_lakeZone.z;
    if (u_lakeZone.z>0. && abs(p.y-u_lakeZone.w)<.5 && dot(offset,offset)<.25) {
        vec4 field=textureLod(u_weights,offset+.5,0.);
        float weight=1.-smoothstep(.29,.49,length(offset));
        float crest=(field.r*255.-128.)/127.;
        foam=weight*smoothstep(.02,.76,field.a);
        slope+=weight*(field.gb-.502)*(.28+.32*foam);
        slope+=foam*(c.rg-.502)*.58;
        foam*=clamp(.48+crest+.61*c.a,0.,1.);
    }
    vec3 n=normalize(vec3(slope.x,1.,-slope.y));
    vec3 r=reflect(-v,n);
    vec2 start=tex*extent;
    vec4 local=textureLod(u_tex,start/size,0.);
    // Signed shoreline range gives a relative optical depth in the absence
    // of bathymetry. Dappled light and bent gravel fade out under deep water.
    float bank=max(0.,(local.b*255.-32.)*.25+dot(slope,vec2(4.,-9.)));
    float clear=exp2(-.147*bank);
    vec4 bed=lakeNoise(xz*.084+slope*.035,mip+1.,size);
    vec3 gravel=mix(vec3(.126,.184,.117),vec3(.34,.329,.223),bed.b);
    gravel*=.53+.81*bed.a+.32*abs(a.g-c.r);
    vec3 turquoise=mix(vec3(.019,.209,.248),vec3(.072,.321,.296),bed.b);
    vec3 bottom=mix(turquoise,gravel,exp2(-bank*.69));
    vec3 water=mix(deep*(.74+.18*a.b),bottom*day,clear);
    water*=mix(.69,1.,visibility)*(1.-.33*storm);

    // Intersect the reflected ray with a coarse, world-registered guide. A
    // soft angular horizon avoids popping when silhouettes cross sample steps.
    float horizontal=max(.04,length(r.xz));
    vec2 direction=vec2(r.x,-r.z)*(.192/horizontal);
    float rise=-.045,span=10.,shade=.4,range=0.;
    for (int i=0;i<12;i++) {
        vec2 q=start+span*direction;
        if (any(lessThan(q,vec2(.5))) || any(greaterThan(q,extent-.5))) break;
        vec4 guide=textureLod(u_tex,q/size,0.);
        float h=dot(guide.rg,vec2(2040.,255./32.));
        // Fade a distant ridge into haze before its sample leaves the
        // registered guide. A hard exit otherwise draws a line across water.
        vec2 edge=min(q,extent-q);
        float valid=smoothstep(.5,24.,min(edge.x,edge.y));
        float angle=mix(-.14,(h-p.y-.6)/span,valid);
        float weight=smoothstep(-.027,.027,angle-rise);
        shade=mix(shade,guide.a,weight);
        range=mix(range,span,weight);
        rise=max(rise,angle);
        span*=1.64;
    }
    float mountain=1.-smoothstep(rise-.071,rise+.071,r.y/horizontal);
    vec3 sky=u_enhanced ? roadReflection(n,r,0.,2.5,false)
            : mix(vec3(.54,.73,.93),vec3(.105,.311,.632),clamp(r.y,0.,1.));
    vec2 cloudUV=r.xz/(.39+max(r.y,0.));
    float cloud=lakeNoise(.24*cloudUV+vec2(t,0.),1.,size).b;
    sky=mix(sky,vec3(.82,.865,.91)*day,.4*smoothstep(.45,.86,cloud)*(1.-storm));
    vec3 ridge=mix(vec3(.018,.055,.052),vec3(.22,.251,.251),shade*shade)*day;
    ridge*=.85+.26*a.b+.15*b.g;
    ridge=mix(ridge,sky,.08+.19*smoothstep(180.,1500.,range));
    float glancing=1.-clamp(dot(n,v),0.,1.);
    float fresnel=.021+.979*pow(glancing,5.);
    float reflection=.085+.62*fresnel;
    water=mix(water,mix(sky,ridge,mountain),reflection);
    vec3 sun=u_enhanced ? u_sunDirection : normalize(vec3(0.,.9135,-.4067));
    vec3 key=u_enhanced ? sunlightColor() : vec3(1.28,1.22,1.06);
    float shine=max(0.,dot(r,sun));
    float glints=.31*pow(shine,140.)+2.7*pow(shine,920.)*(.5+c.a);
    water+=key*visibility*(1.-mountain)*glints;
    water=mix(water,vec3(.68,.82,.79)*day,foam);
    return mix(water,deep,smoothstep(265.,490.,meters));
}
#endif

// ALPINE WINTER
#if !defined(OUTDOOR) || defined(VEHICLES)
// ALPINE CAR SNOW
#endif

void main() {
#if !defined(OUTDOOR) || defined(HIGHLANDS)
#ifndef HIGHLANDS
    if ((u_mode & 536870912)!=0)
#endif
    {
        float meters=length(ray);
        vec3 p=u_eye-ray;
        bool scenic=tint.x>.5 && (p.x>12000. || p.z>3000. || p.z< -2000.);
        if ((!scenic && meters<490.) || meters>=u_terrainRange) discard;
        vec3 n=normalize(normal);
        vec3 diffuse=linearRGB(texture(u_tex,tex).rgb);
        bool lake=p.x>5000. && diffuse.b>diffuse.r*1.9 && diffuse.b>diffuse.g*1.2;
        float snow=lake ? 0. : alpineCoverage(panel,false).x;
        if (!u_enhanced) {
            if (snow>0.) alpineSlope(panel,n,snow,meters*meters,0.,diffuse,n);
            float sun=max(0.,dot(n,normalize(vec3(0.,.9135,-.4067))));
            vec3 light=vec3(.16,.18,.2)+vec3(.94)*sun;
            vec3 lit=displayRGB(lake ? deepLake() : diffuse*light);
            result=vec4(mix(lit,vec3(.77,.84,.89),alpineHaze(meters,p.x)),1.);
            return;
        }
        if (lake) {
            result=vec4(atmosphere(filmRGB(deepLake()),ray/meters,meters,1.),0.);
            return;
        }
        vec3 stone=distantRock(p,n);
        if (u_landscapeDetail.y>.5) {
            vec3 cover=filteredMeadow(meadowCover(p.xz),-dFdx(ray.xz),-dFdy(ray.xz));
            float region=meadowField(mat2(13.,-16.,16.,13.)*p.xz/4096.);
            float green=smoothstep(.004,.042,diffuse.g-diffuse.r)*smoothstep(.04,.12,diffuse.g-diffuse.b);
            vec3 pigment=meadowColor(diffuse,smoothstep(.12,.31,diffuse.g),cover.z);
            diffuse=mix(diffuse,pigment,green);
            diffuse*=1.+.42*(region-.5)+.34*(cover.x-.5)+.15*(cover.y-.5);
            diffuse*=1.-u_weather.w*(.25-.078*green)*(1.-.31*cover.z)*(.72+.28*cover.x);
            diffuse*=mix(stone,vec3(1.),.18+.70*green);
        } else diffuse*=stone;
        if (snow>0.) alpineSlope(panel,n,snow,meters*meters,0.,diffuse,n);
        vec3 light=outdoorLight(n,dot(n,u_sunDirection),false,1.);
        light=light*mix(vec3(1.),vec3(.19,.25,.39),u_night)+ridgeLight(n,p.y);
        vec3 lit=filmRGB(diffuse*light);
        lit+=vec3(.013,.023,.038)*(1.-lit)*(1.-lit);
        result=vec4(atmosphere(lit,ray/meters,meters,1.),0.);
        return;
    }
#endif
#ifndef HIGHLANDS
    if (u_terrainRange>0. && (u_mode & 16)!=0 && dot(ray,ray)>490.*490.) {
        // Keep the existing reach of roads and trees. Fade them into the
        // terrain before the outer row of streamed objects can unload.
        if (dot(ray,ray)>652.*652.) discard;
        if ((u_mode & 1048608)==0) {
            float threshold=fract(52.982*fract(dot(gl_FragCoord.xy,vec2(.06711,.00584))));
            if (threshold<smoothstep(490.,652.,length(ray))) discard;
        }
    }
#ifndef OUTDOOR
    if ((u_mode & 128)!=0) {
        result = texture(u_tex,vec2(tex.x,.5+(.5-tex.y)/.502552));
        return;
    }
    if ((u_mode & 512)!=0) {
        result = vec4(texture(u_tex,tex).rgb*u_roomFog.z*u_roomFog.w*2.,1.);
        return;
    }
#endif
#if defined(TERRAIN)
    const bool ground=true, pavement=false;
#elif defined(ROADS) || defined(VEGETATION)
    // Cutout road markings share the vegetation pass.
    const bool ground=false;
    bool pavement=(u_mode & 2048)!=0;
#elif defined(VEHICLES)
    const bool ground=false, pavement=false;
#else
    bool ground = (u_mode & 32)!=0;
    bool pavement = (u_mode & 2048)!=0;
#endif
#if defined(VEHICLES) || defined(TERRAIN)
    const bool asphalt=false;
#else
    bool asphalt = pavement && u_asphalt.x>.5 && u_roadProfile.w>=0.;
#endif
    vec2 groundState=vec2(1.,0.);
    vec4 sampleColor, detail;
    float sand=0., bands=0.;
    vec3 n=normalize(normal);
#if !defined(OUTDOOR) || defined(VEGETATION)
    // Thin masonry and railway panels share the two-sided cutout pass.
    if ((u_mode & 131072)!=0 && !gl_FrontFacing) n=-n;
#endif
    if (pavement) n=roadSurface(n,asphalt,detail,sampleColor,bands);
    else if (ground) sampleColor=vec4(terrain((u_eye.xz-u_origin)-ray.xz,sand,n,groundState),1.);
    else sampleColor=(u_mode & 1048576)!=0 ? vec4(1.) : texture(u_tex,tex);
    vec4 albedo = ground ? sampleColor : sampleColor * tint;
#if !defined(ROADS) && !defined(TERRAIN)
    if ((u_mode & 1) != 0 && albedo.a < 0.45) discard;
#endif
#if !defined(OUTDOOR) || defined(VEGETATION)
    // When both tree levels are available, hand off coverage from the mesh to
    // its crossed cards with complementary, stable screen-space thresholds.
    int level=(u_mode>>24)&3;
    if (level!=0) {
        float fade=smoothstep(u_foliageRange.z,u_foliageRange.w,length(ray.xz));
        float threshold=fract(52.982*fract(dot(gl_FragCoord.xy,vec2(.06711,.00584))));
        if ((level==1)==(threshold<fade)) discard;
    }
#endif
#ifdef OUTDOOR
    const bool floorSurface=false;
#else
    bool slab = (u_mode & 256)!=0;
    bool floorSurface = (u_mode & 64)!=0 || slab;
#endif
    vec4 wet=vec4(0.);
    if (floorSurface) {
        wet = texture(u_floor,tex);
        vec2 xy = wet.rg*2.-1.;
        vec3 dpdx = -dFdx(ray), dpdy = -dFdy(ray);
        vec2 dtx = dFdx(tex), dty = dFdy(tex);
        vec3 axisX = cross(dpdy,n), axisY = cross(n,dpdx);
        vec3 tangent = normalize(axisX*dtx.x+axisY*dty.x);
        vec3 bitangent = normalize(axisX*dtx.y+axisY*dty.y);
        n = normalize(n*sqrt(max(0.,1.-dot(xy,xy))) + tangent*xy.x + bitangent*xy.y);
    }
    vec3 v = normalize(ray);
    vec3 diffuse = ground ? albedo.rgb : linearRGB(albedo.rgb);
#if !defined(OUTDOOR) || defined(VEGETATION)
    int species=(u_mode>>21)&7;
    bool blade=u_landscapeDetail.x>.5 && species==6;
    bool bark=u_landscapeDetail.z>.5 && level==1 && species==0 && (u_mode&1)==0;
    bool leaf=blade || (u_landscapeDetail.z>.5 && species>=1 && species<=5);
#else
    const bool blade=false, bark=false, leaf=false;
#endif
    float damp=0.;
    if (leaf || bark) {
        damp=u_weather.w*(.33+.67*indirectLight.a);
        diffuse*=1.-(bark ? .27 : blade ? .13 : .16)*damp;
        if (leaf) {
            // Back faces retain skylight. A tuft's individual blades share
            // an upward component so a crossed card never turns black.
            if (dot(n,v)<0.) n=-n;
            if (blade) {
                float distant=smoothstep(121.,900.,dot(ray,ray));
                float curl=dot(normalize(normal).xz,vec2(.68,.73));
                n=normalize(vec3(n.x,.65*abs(n.y)+1.19+2.7*distant,n.z));
                float root=smoothstep(.04,1.,tex.y);
                vec3 nearTint=mix(vec3(1.43,1.27,1.03),vec3(.64,.70,.67),root);
                nearTint*=1.+vec3(.24,.15,.084)*curl;
                diffuse*=mix(nearTint,vec3(1.09-.12*root),distant);
            } else n=normalize(vec3(n.x,.65*abs(n.y)+.36,n.z));
        }
    }
    vec3 pavementState=vec3(0.);
    if (asphalt) pavementState=asphaltMaterial(diffuse,n,detail,bands);
#if !defined(OUTDOOR) || defined(ROADS) || defined(VEGETATION)
    if ((u_mode & 262144)!=0 && u_trail.w>.5) {
        float rock=1.-smoothstep(8100.,40000.,dot(ray,ray));
        vec3 x=-dFdx(ray),y=-dFdy(ray);
        if (rock>0.) rockRelief(u_weights,u_eye-ray,x,y,rock,diffuse,n);
    }
#endif
    float film=0., glint=0.;
#if !defined(OUTDOOR) || defined(TERRAIN)
    if (u_enhanced && ground && (u_mode & 268435456)!=0) film=beach(sand,diffuse,n,glint);
#endif
    float alpineIce=0.;
#if !defined(OUTDOOR) || !defined(VEHICLES)
    if (u_alpineWinter.x>0. && (u_mode&16)!=0 && u_eye.x-ray.x>5000. && u_eye.y-ray.y>150.) {
        vec3 p=u_eye-ray;
#if !defined(OUTDOOR) || defined(TERRAIN)
        if (ground) {
            vec3 up=normalize(normal);
            float snow=alpineSlope(p,up,alpineCoverage(p,false).x,dot(ray,ray),tint.r,diffuse,n);
            if (u_enhanced && snow>0. && u_trail.w>1.5)
                tireRelief(p.xz,false,1.2*snow,diffuse,n);
        }
#endif
#if !defined(OUTDOOR) || defined(ROADS)
        if ((u_mode&24576)!=0) {
            float paint=pavement ? detail.a : smoothstep(.12,.42,diffuse.g);
            alpineIce=alpinePavement(p,(u_mode&16384)!=0,paint,diffuse,n);
        }
#endif
#if !defined(OUTDOOR) || defined(VEGETATION)
        bool card=(u_mode&32768)!=0;
        if (card || blade || bark || (level==1 && species>0) || species==6)
            alpineNeedles(p,species==6,bark,card,diffuse,n);
#endif
        if ((u_mode&65536)!=0 && n.y>.15)
            alpineSlope(p,n,alpineCoverage(p,false).x,dot(ray,ray),0.,diffuse,n);
    }
#endif
#if !defined(OUTDOOR) || defined(VEHICLES)
    bool painted = (u_mode & 4)!=0 && u_paint!=0;
    bool coated = (u_mode & 4102)!=0 || floorSurface;
#else
    const bool painted=false, coated=false;
#endif
    float gloss = floorSurface ? wet.a : (u_mode & 4096)!=0 ? .83 : 1.;
    if (painted) {
        vec3 base = linearRGB(sampleColor.rgb) * linearRGB(u_base);
        gloss = u_finish.x;
        if (u_paint == 2) {
            float t = pow(clamp(dot(n,v),0.,1.),4.);
            base = base * mix(linearRGB(u_outer),linearRGB(u_inner),t) + vec3(t*.2*u_finish.w);
            gloss = mix(u_finish.y,u_finish.x,t);
        }
        diffuse = base;
    }
    vec3 flashLight = vec3(0.);
    if (u_flash.w>0.) {
        vec3 toLamp = u_flash.xyz+ray;
        float d2 = max(dot(toLamp,toLamp),.001);
        float falloff = clamp(1.-d2/(32.*32.),0.,1.);
        vec3 l = toLamp*inversesqrt(d2);
        float ndl = max(0.,dot(n,l));
        float spec = pow(max(0.,dot(reflect(-l,n),v)),44.);
        flashLight = vec3(1.,.95686,.83922)*(u_flash.w*falloff*falloff/(1.+.025*d2))
                *ndl*(diffuse+vec3(.18*spec));
    }
    float alpha = 1.;
    float reflectivity = 0.;
    vec3 lit;
    if (u_room) {
        vec4 room = showroom(n,v,diffuse,albedo.r,wet,gloss,painted);
        lit = room.rgb;
        alpha = room.a;
    } else if (u_enhanced) {
        float visibility=1.;
        vec3 light;
        if (u_garage) {
            // Keep the roof's sun occlusion, with cooler skylight on upward faces.
            vec3 irradiance = mix(u_wall,n.y>0. ? u_roof : u_floorLight,abs(n.y));
            light = 1.43*linearRGB(irradiance)*u_ambient + vec3(.077,.102,.145)*(.75+.55*n.y);
            light += vec3(.31,.194,.104)*max(0.,dot(n,vec3(.46,.33,.823)));
        } else {
            visibility=daylight();
            light = outdoorLight(n,dot(n,u_sunDirection),(u_mode & 131073)==1 && !leaf,visibility);
        }
        vec3 color = light*diffuse;
        vec2 water=vec2(0.);
        if (coated) {
            bool glass = (u_mode & 2)!=0;
            if (u_resolve==3 && !u_garage && (u_mode & 6)!=0 && (u_weather.z>0. || u_weather.w>.58)) {
                water=bodyWater(n,glass);
                gloss=mix(gloss,1.,water.x);
            }
            float nv = clamp(dot(n,v),0.,1.);
            float edge = (1.-nv)*(1.-nv);
            edge *= edge;
            float rough = 1.-clamp(gloss,0.,1.);
            float lod = rough*(1.7-.7*rough)*(floorSurface ? 6. : 4.);
            vec3 r = reflect(-v,n);
            vec3 env = textureLod(u_environment,r,lod).rgb * ((u_garage || u_city) ? u_reflect : .84);
            if (u_capture>0.) {
                vec3 local=textureLod(u_local,r,lod).rgb;
                env=mix(env,linearRGB(local),u_capture);
            }
            if (glass) {
                color = vec3(.006,.015,.027) + diffuse*.055;
                alpha = u_garage ? ((u_mode & 16)!=0 ? .27843 : tint.a) : .78;
            } else {
                float metal = painted ? u_finish.z : floorSurface ? wet.b : (u_mode & 4096)!=0 ? .21 : 0.;
                color = mix(.96*color,diffuse*env,metal);
                if (u_resolve==3 && !floorSurface) {
                    reflectivity = smoothstep(.32,.90,gloss)*(.47+.3*metal+.23*edge);
                }
                if (floorSurface) color += env*(.04+.51*edge)*gloss;
            }
            if (!floorSurface) color = clearcoat(color,env,r,edge,gloss,glass,visibility);
            if (water.x>0.) {
                float sky=smoothstep(-.18,.55,r.y);
                vec3 lens=mix(env,u_haze*u_haze*(1.-.91*u_night),.55*sky);
                float strength=water.x*((glass ? .27 : .15)+.20*edge);
                color=mix(color,lens,strength)*(1.-.35*water.y);
                // The screen trace uses the smooth body depth behind the bead.
                reflectivity*=1.-.74*water.x;
            }
#if !defined(OUTDOOR) || defined(VEHICLES)
            if (u_resolve==3 && !u_garage && (u_mode & 4102)!=0)
                alpineCarSnow(normal,light,glass,color,reflectivity,alpha);
#endif
        } else if (film>0.) {
            vec3 r=reflect(-v,n);
            float edge=1.-clamp(dot(v,n),0.,1.);
            vec3 sky=mix(u_haze,u_zenith,.75*smoothstep(-.05,.75,r.y));
            float fresnel=.072+.64*edge*edge*edge;
            color=mix(color,sky*sky,film*fresnel*(1.-.42*u_weather.y));
            color+=film*sunlightColor()*visibility*(.12*glint+.029*highlight(n,v,u_sunDirection,.24));
            reflectivity=film*(.31+.43*edge);
        } else if (asphalt) {
            float rough=pavementState.x, moisture=pavementState.y, pool=pavementState.z;
            // Dielectric substrate under a water film. Broaden the specular
            // lobe and limit its grazing response as the surface gets rougher.
            float f0=mix(.038,.020,moisture);
            float grazing=1.-clamp(dot(n,v),0.,1.);
            float edge=grazing*grazing;
            float schlick=edge*edge*grazing;
            // A partially wetted rough surface broadens the grazing lobe.
            float fresnel=mix(f0,1.-rough,mix(schlick,edge,.31*moisture));
            float weight=fresnel*(1.-.82*rough)*mix(.43,1.,visibility)*indirectLight.a;
            vec3 env=u_haze*u_haze;
            if (moisture>0.) {
                vec3 resolved=roadReflection(n,reflect(-v,n),pool,rough*8.,true);
                env=mix(env,resolved,smoothstep(0.,.45,moisture));
                // Restrict the existing screen trace to sharp wet regions.
                if (u_asphalt.w>1.5) reflectivity=pool*(.22+.58*grazing);
            }
            color=mix(color,env,weight);
            float ndl=max(0.,dot(n,u_sunDirection));
            color+=sunlightColor()*visibility*ndl*f0*highlight(n,v,u_sunDirection,rough);
        } else if (pavement) {
            // Gloss resolves worn asphalt. Marking coverage sharpens the paint highlight.
            float glossRoad=clamp((1.-detail.b)*u_roadParams.x,0.,1.);
            float rough=clamp(1.-glossRoad-.13*detail.a,.25,.91);
            float ndl=max(0.,dot(n,u_sunDirection));
            float grazing=1.-clamp(dot(n,v),0.,1.);
            float sheen=(.022+.20*glossRoad)*grazing*grazing;
            color+=u_haze*u_haze*sheen*mix(.40,1.,visibility);
            if (u_weather.w*u_asphalt.z>0.) {
                color=wetRoad(color,n,v,grazing,reflectivity);
                rough=mix(rough,.24,u_weather.w*.68);
            }
            color+=sunlightColor()*(.024+.012*detail.a)
                *visibility*ndl*highlight(n,v,u_sunDirection,rough);
        } else if (ground && u_landscapeDetail.y>.5) {
            float nl=max(0.,dot(n,u_sunDirection));
            float sheen=highlight(n,v,u_sunDirection,groundState.x);
            color+=sunlightColor()*visibility*nl*min(.091,.024*sheen);
            float edge=1.-max(0.,dot(n,v));
            color+=u_haze*u_haze*(.031*groundState.y*edge*edge*indirectLight.a);
        } else if (leaf || bark) {
            color+=plantLight(n,v,diffuse,visibility,blade,bark,damp);
        } else if (!u_garage && (u_mode & 17)==16 && !ground && n.y>.72) {
            // Broad, weak grazing reflection on solid pavement.
            float facing = max(0.,dot(reflect(-v,n),u_sunDirection));
            float sheen = smoothstep(.935,1.,facing);
            color += .058*sunlightColor()*sheen*sheen*visibility;
        }
        if (alpineIce>0.) {
            vec3 r=reflect(-v,n);
            float glancing=1.-clamp(dot(n,v),0.,1.);
            vec3 sky=mix(u_haze,u_zenith,smoothstep(0.,.8,r.y));
            float ice=alpineIce*(.08+.38*glancing*glancing);
            color=mix(color,sky*sky,ice);
            color+=sunlightColor()*visibility*alpineIce*min(.27,.019*highlight(n,v,u_sunDirection,.26));
            reflectivity=max(reflectivity,ice);
        }
        if (!u_garage) {
            color *= mix(vec3(1.),vec3(.19,.25,.39),u_night);
            if (ground && u_terrainRange>0. && u_night>0.)
                color+=diffuse*ridgeLight(n,u_eye.y-ray.y)*smoothstep(160.,420.,length(ray));
            vec3 receiver = pavement ? mix(normal,n,.32) : n;
            if (u_headlights>0.) {
                // On a wet patch more of the headlight beam travels away
                // from the driver. Keep the retroreflective stripes legible.
                vec3 lampColor=diffuse;
                if (asphalt) lampColor*=1.-(1.-detail.a)*(.17*pavementState.y+.54*pavementState.z);
                if (ground && u_landscapeDetail.y>.5) {
                    receiver=mix(normal,n,.46);
                    lampColor*=.75;
                }
                if (blade) lampColor*=.64;
                color+=headlamps(receiver,lampColor,v);
            }
            if (u_night>0.) color+=vec3(3.5,1.76,.65)*streetEmission()*u_night;
            if ((u_poolCount+u_trafficCount)>0 && dot(ray,ray)<16900.) {
                float highlightStrength=pavement ? .06+.5*u_weather.w*u_asphalt.z : painted ? gloss : water.x;
                if (asphalt) highlightStrength=.04+.39*pavementState.y+.30*pavementState.z;
                if (ground && u_landscapeDetail.y>.5) highlightStrength=.014+.10*groundState.y;
                if (leaf || bark) highlightStrength=.016+.058*damp;
                color+=roadLights(receiver,diffuse,v,highlightStrength);
            }
        }
#if !defined(OUTDOOR) || defined(ROADS)
        if ((u_mode & 1048576)!=0) color=lakeSurface(u_eye-ray,v,length(ray),visibility);
        if ((u_mode & 524288)!=0) color=vec3(4.1,3.45,2.7);
#endif
        lit = filmRGB(color+flashLight);
    } else {
        vec3 sun = u_city ? u_cityDir : normalize(vec3(0.,.9135,-.4067));
        float direct = max(0.,dot(n,sun));
        vec3 ambient = mix(vec3(.114,.125,.133),n.y>0. ? vec3(.212,.227,.259) : vec3(.047,.043,.035),abs(n.y));
        vec3 light = ambient * .77 + vec3(.764706) * 1.23 * direct;
        if (u_city) {
            vec3 irradiance = mix(u_wall, n.y>0. ? u_roof : u_floorLight, abs(n.y));
            light = linearRGB(irradiance) * u_ambient + linearRGB(u_citySun*u_cityPower)*direct;
        } else if (u_garage) {
            // Inside the hangar, the roof occludes the directional light.
            vec3 irradiance = mix(u_wall, n.y>0. ? u_roof : u_floorLight, abs(n.y));
            light = linearRGB(irradiance) * u_ambient;
        }
        lit = displayRGB(diffuse * light+flashLight);
        if ((u_mode & 4102) != 0 || floorSurface) {
            float edge = pow(1.-clamp(dot(n,v),0.,1.),4.);
            float roughness = 1.-gloss;
            float lod = roughness * (1.7-.7*roughness)*6.;
            vec3 env = textureLod(u_environment,reflect(-v,n),lod).rgb * ((u_garage || u_city) ? u_reflect : .787);
            if ((u_mode & 2) != 0) {
                lit = mix(vec3(.04,.065,.08),displayRGB(env),.28+.47*edge);
                alpha = u_garage ? ((u_mode & 16)!=0 ? .27843 : tint.a) : .78;
            } else {
                float metal = painted ? u_finish.z : floorSurface ? wet.b : (u_mode & 4096)!=0 ? .21 : 0.;
                float k = .96 * (1.-metal);
                vec3 f0 = mix(vec3(.04),diffuse,metal);
                float grazing = clamp(1.+gloss-k,0.,1.);
                vec3 indirect = env * mix(f0,vec3(grazing),edge);
                float glint = u_garage ? 0. : pow(max(0.,dot(n,normalize(v+sun))),96.);
                lit = displayRGB(diffuse*light*k + indirect + f0*glint+flashLight);
            }
        }
    }
#if !defined(OUTDOOR) || defined(VEHICLES)
    if ((u_mode & 8) != 0) lit += vec3(.78,.06,.02)*u_brake;
#endif
    if (!u_enhanced && (u_mode & 524288)!=0) lit=vec3(1.,.95,.82);
#ifndef OUTDOOR
    if (!u_enhanced && (u_mode & 1048576)!=0)
        lit=displayRGB(lakeSurface(u_eye-ray,v,length(ray),1.));
#endif
    if ((u_mode & 16) != 0) {
        vec3 offset = u_body - ray;
        if (u_enhanced) {
            if (!u_garage && normal.y>.25) lit*=contactShade(offset,normal);
            if (u_garage && dot(offset,offset)<36. && n.y>.25) {
                float proximity = 1.-smoothstep(1.,1.8,abs(offset.y));
                float contact = 1.-smoothstep(-.17,.49,footprint(offset.xz));
                lit *= 1.-proximity*.58*contact;
            }
        } else {
            float along = dot(offset.xz,u_front.xz);
            float across = dot(offset.xz,vec2(-u_front.z,u_front.x));
            float shade = smoothstep(.45,1.4,max(abs(across),abs(along)*.49));
            if (abs(offset.y)<1.2) lit *= .44+.56*shade;
        }
    }
    if (u_neon && (u_mode & 2)==0) {
        // Project onto opaque receivers while their world positions are available.
        vec3 q = abs((u_projector*vec4(u_body-ray,1.)).xyz);
        float m = max(max(q.x,q.y),q.z);
        if (m<=.5) {
            float r = length(q);
            float k = m+pow(max(0.,(r-m)*u_neonShape.x),u_neonShape.y);
            float d = 2.*mix(k,r,u_neonShape.z);
            float a = smoothstep(0.,1.,(1.-min(1.,pow(d,u_neonShape.w)))*u_neonColor.a);
            lit = displayRGB(mix(linearRGB(lit),linearRGB(u_neonColor.rgb),a));
        }
    }
    if (u_enhanced && !u_garage) {
        float meters = length(ray);
        float fog = u_city ? smoothstep(u_cityRange.x,u_cityRange.y,meters) :
                             smoothstep(76.,575.,meters/max(1.,u_worldScale));
        vec3 low = max(vec3(0.),1.-lit);
        lit += vec3(.013,.023,.038)*low*low;
        // Opaque scene alpha stores material data only for the main temporal pass.
        if (u_resolve!=0 && (u_mode & 2)==0) {
            float spec=.25*clamp(reflectivity,0.,1.);
            alpha=u_resolve==3 ? .75+spec : u_resolve==2 ? .5 : spec;
        }
        result = vec4(atmosphere(lit,v,meters,fog),alpha);
        return;
    }
    if (u_room) {
        float fog = clamp((length(ray)-u_roomFog.x)/(u_roomFog.y-u_roomFog.x),0.,1.);
        result = vec4(lit*(1.-fog),alpha);
        return;
    }
    if (u_city) {
        float fog = clamp((length(ray)-u_cityRange.x)/(u_cityRange.y-u_cityRange.x),0.,1.);
        result = vec4(mix(lit,u_cityFog,fog),alpha);
        return;
    }
    float haze = u_garage ? clamp((length(ray)-96.)/288.,0.,1.) : alpineHaze(length(ray),u_eye.x-ray.x);
    result = vec4(mix(lit,u_garage ? vec3(.5) : vec3(.77,.84,.89),haze),alpha);
#endif
}
