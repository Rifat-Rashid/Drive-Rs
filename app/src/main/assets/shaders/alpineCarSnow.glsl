// Amount of compacted snow, loose powder, wet thawing edges and slipstream.
uniform vec4 u_carSnow;

// Four neighboring lattice corners. Use local body coordinates so the crust
// stays attached under motion, including on chrome and glass with different UVs.
float crustNoise(vec2 p) {
    vec2 a=floor(p);
    vec4 x=a.x+vec4(0.,1.,0.,1.);
    vec4 y=a.y+vec4(0.,0.,1.,1.);
    x=fract(x*.1031);
    y=fract(y*.11369);
    vec4 h=(x+y)*(x+y+33.33)+x*y;
    h=fract((x+h)*(y+h));
    vec2 t=fract(p);
    t=t*t*(3.-2.*t);
    return mix(mix(h.x,h.y,t.x),mix(h.z,h.w,t.x),t.y);
}

void alpineCarSnow(vec3 n, vec3 light, bool glass, inout vec3 color,
                   inout float reflection, inout float alpha) {
    if (u_carSnow.x+u_carSnow.y+u_carSnow.z<.001) return;
    // panel is the vehicle model's local position. The headlamp axes can
    // be unbound during daylight and must not control the material.
    vec2 p=panel.xz+panel.y*vec2(.17,.47);
    float pixel=max(length(dFdx(p)),length(dFdy(p)));
    float slope=smoothstep(.34,.995,normalize(n).y);
    if (slope<=.001) return;
    vec2 body=panel.xz/max(u_halfSize,vec2(.4));
    float leading=smoothstep(.26,.91,-body.y);
    float shoulder=smoothstep(.58,.96,abs(body.x));
    float speed=u_carSnow.w;
    // Long patches parallel to the flow. Smaller grains disappear first as
    // the camera pulls away. The compact layer survives after powder blows off.
    // Keep all frequencies fixed in the car frame. Wind removes exposed
    // ridges in lengthwise bands without sliding or rescaling the texture.
    float broad=crustNoise(p*vec2(5.4,3.7)+7.1);
    float clump=crustNoise(p*vec2(19.,15.)-4.7);
    float grain=mix(crustNoise(p*84.),.5,smoothstep(.004,.023,pixel));
    float wind=crustNoise(p*vec2(42.,4.5)+.24*clump);
    float ridge=.47*broad+.29*clump+.24*grain;
    float load=.52*u_carSnow.x+.64*u_carSnow.y;
    float retain=slope*slope*(1.-.29*leading-.12*shoulder);
    // Keep the central glass mostly clear. Snow collects on the margins.
    if (glass) retain*=.33+.53*shoulder;
    else if ((u_mode & 4096)!=0) retain*=.85;
    float depth=load*retain;
    float edge=.46*depth+1.37*(ridge-.5)-.24-speed*(.036+.16*wind+.04*leading);
    float feather=.049+min(.11,pixel*1.7);
    float crustPatch=smoothstep(-feather,feather,edge);
    float cover=(.048+.81*crustPatch)*smoothstep(0.,.16,depth);
    float melt=u_carSnow.z*retain*(1.-cover)*smoothstep(-.35,.15,edge);
    float grainLight=.74+.26*grain+.16*clump;
    vec3 powder=vec3(.80,.875,.953)*grainLight;
    vec3 snow=light*powder*mix(.76,1.02,smoothstep(-.12,.17,edge));
    snow*=1.-.22*u_carSnow.z;
    color=mix(color*(1.-.22*melt),snow,cover);
    reflection=mix(reflection,.68,melt)*(1.-.97*cover);
    if (glass) alpha=mix(alpha,.985,cover);
}
