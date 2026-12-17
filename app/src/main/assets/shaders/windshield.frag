#version 300 es
precision highp float;
uniform highp sampler2D u_scene;
uniform vec4 u_glass; // seat side, tall cabin, daylight, rain fade
uniform vec2 u_pixel;
in vec2 uv;
flat in vec4 detail;
out vec4 result;

vec4 drop() {
    float tail=max(detail.w,0.);
    float back=max(0.,-uv.y);
    vec2 p=vec2(1.2*uv.x,uv.y+.22*min(back,tail));
    float r=length(p);
    float aa=clamp(.55*fwidth(r),.07,.56);
    float body=1.-smoothstep(1.-aa,1.+aa,r);
    float trail=clamp((tail+.8-back)*.76,0.,1.)*smoothstep(.35,.84,back);
    trail*=1.-smoothstep(.06,.34+.13*aa,abs(p.x));
    if (body+trail<.005) discard;

    // Ray slope through a small rounded cap. Fetch the stable resolved view
    // only on the droplet, preserving the rain and road around its outline.
    vec2 slope=mat2(detail.y,-detail.x,detail.x,detail.y)*p;
    slope.x*=u_glass.x;
    vec3 n=normalize(vec3(slope,sqrt(max(.05,1.-r*r))));
    vec2 offset=n.xy*vec2(u_pixel.x/u_pixel.y,1.)*(.006+.0028*detail.z);
    vec3 view=textureLod(u_scene,gl_FragCoord.xy*u_pixel-offset,0.).rgb;
    float light=.34+.66*u_glass.z;
    float rim=smoothstep(.44,.96,r);
    float gleam=pow(max(0.,dot(n,vec3(-.41,.61,.675))),12.);
    float caustic=smoothstep(.27,.94,-n.y);
    vec3 water=view*(.95-.45*rim)+vec3(.72,.87,1.)*light*(.066+.59*gleam+.40*caustic);
    if (detail.w<0.) {
        // Soft ice grains melt back to the same refracting bead. Local UVs
        // keep the mottled edge steady as a flake starts to slip.
        float frozen=smoothstep(.0,.62,-detail.w);
        float granule=.5+.5*sin(9.*p.x+detail.z*5.)*sin(13.*p.y-4.*p.x);
        float ice=frozen*(1.-smoothstep(.57+.21*granule,1.04,r));
        vec3 snow=vec3(.86,.93,1.)*(.84+.21*granule)*(.23+.77*u_glass.z);
        water=mix(water,snow,ice);
    }
    return vec4(water,max(.80*body,.26*trail));
}

vec4 wiper() {
    // A thin, slightly streaked film follows the most recent part of each arc.
    if (detail.z< -3.5) {
        float grain=fract(sin(floor(uv.x*147.))*572.73);
        float edge=1.-smoothstep(.002,.011,min(uv.x,1.-uv.x));
        float sheen=(.026+.051*grain+.091*edge)*(1.-uv.y)*detail.w;
        return vec4(vec3(.72,.86,1.)*(.4+.60*u_glass.z),sheen);
    }
    float x=abs(uv.x);
    float edge=1.-smoothstep(.73,1.,x);
    float coat=.038+.055*(1.-x);
    if (detail.z< -2.5) {
        coat+=.096*(1.-smoothstep(.25,.43,abs(uv.y-.5)));
    } else if (detail.z< -1.5) {
        coat*=.67;
        coat+=.082*(1.-smoothstep(.09,.29,abs(uv.x+.38)));
    } else coat+=.054;
    return vec4(vec3(.90,.97,1.08)*coat*(.46+.54*u_glass.z),.96*edge);
}

void main() {
    result=detail.z>0. ? drop() : wiper();
    result.a*=u_glass.w;
}
