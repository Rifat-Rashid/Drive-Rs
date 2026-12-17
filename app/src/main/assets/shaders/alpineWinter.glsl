// The four channels come from physics.AlpineWinter. Coordinates arriving from
// the renderer have reflected Z. Road coverage uses the simulation equations
// unchanged, including their 80 m taper at the four playable boundaries.
uniform vec4 u_alpineWinter; // enabled, storm, thaw, ice
vec2 alpineCoverage(vec3 p,bool road) {
    if (u_alpineWinter.x<=0. || p.x<=5000. || p.y<=150.) return vec2(0.);
    float x=p.x,z=-p.z;
    float boundary=x-5000.;
    // Keep snow continuous into the non-driving mountain backdrop.
    if (road) boundary=min(min(boundary,12000.-x),min(z+3000.,2000.-z));
    // Leave a snowy upper slope on the way out of Livigno. The lower
    // Mediterranean passes warm gradually before winter drawing switches off.
    else if (z< -3000. && x<=12000.) boundary=min(boundary,(z+4980.)*.08);
    float edge=smoothstep(0.,80.,boundary);
    float wave=sin(.017*x+.011*z)+.5*sin(.027*z-.031*x);
    float h=p.y+8.*wave+18.*u_alpineWinter.y-16.*u_alpineWinter.z;
    float snow=u_alpineWinter.x*edge*smoothstep(180.,300.,h);
    if (!road) return vec2(snow,0.);
    return snow*vec2(.70+.22*u_alpineWinter.y-.32*u_alpineWinter.z,
                     u_alpineWinter.w*smoothstep(-.5,.65,wave));
}

// Continuous, world-anchored variation. The integer hash of all four grid
// corners avoids banding at kilometre-scale coordinates and needs no sampler.
vec3 alpineGrain(vec2 p) {
    highp uvec2 grid=uvec2(ivec2(floor(p)));
    highp uvec4 x=grid.x+uvec4(0u,1u,0u,1u),y=grid.y+uvec4(0u,0u,1u,1u);
    highp uvec4 h=(x*0x8da6b343u)^(y*0xd8163841u);
    h=(h^(h>>16u))*0x7feb352du;
    vec4 v=vec4(h>>24u)/255.;
    vec2 t=fract(p),f=t*t*(3.-2.*t);
    vec2 rows=mix(v.xz,v.yw,f.x);
    vec2 gradient=vec2(mix(v.y-v.x,v.w-v.z,f.y),rows.y-rows.x)*6.*t*(1.-t);
    return vec3(mix(rows.x,rows.y,f.y),gradient);
}
float alpineDrift(vec2 p) { return alpineGrain(p).x; }

// The same wind-scoured rock and snow line on the two terrain meshes. A
// little projected elevation breaks up vertical stripes on the crags.
float alpineSlope(vec3 p,vec3 up,float snow,float d2,float verge,
                  inout vec3 c,inout vec3 n) {
    if (snow<=0.) return 0.;
    vec2 q=p.xz+p.y*vec2(.21,-.39);
    float drift=alpineDrift(mat2(.76,.35,-.42,1.2)*q*.019);
    float clump=alpineDrift(q*.073+drift*1.12);
    float grain=clamp(dot(c,vec3(.61,1.35,.51)),0.,1.);
    vec2 tilt=vec2(0.);
    if (u_enhanced && d2<14400.) {
        vec3 fine=alpineGrain(q*.86+vec2(.34,.98)*clump);
        float weight=1.-smoothstep(900.,14400.,d2);
        grain=mix(grain,.42*grain+.58*fine.x,weight);
        tilt=fine.yz*(.073*weight);
        if (d2<400.) {
            vec3 grit=alpineGrain(q*16.);
            float close=1.-smoothstep(49.,400.,d2);
            tilt+=.032*close*grit.yz;
            grain+=.49*(grit.x-.5)*close;
        }
    }
    float height=smoothstep(.04,.89,snow+.52*(drift-.5)+.28*(clump-.5));
    float exposure=up.y+.33*(drift-.5)+.19*(clump-.5)+.12*(grain-.5);
    float resting=smoothstep(.46,.855,exposure+.053*snow);
    float cover=height*resting*smoothstep(0.,.095,snow);
    // Rolled plough banks rise on the verge, leaving a narrow grey slush
    // margin. Follow smooth vertex normals across the irregular cut banks.
    float windrow=4.*verge*(1.-verge)*snow;
    float dirt=verge*verge*(.21+.27*u_alpineWinter.z);
    cover=max(cover,windrow*.91);
    float brightness=.69+.22*drift+.17*clump+.27*(grain-.5)+.095*windrow;
    vec3 powder=mix(vec3(.33,.427,.55),vec3(.62,.703,.785),smoothstep(.34,.93,up.y));
    powder*=brightness*(1.-dirt)*(1.-.17*u_alpineWinter.z);
    vec3 frost=mix(vec3(.23,.299,.35),powder,smoothstep(.02,.62,cover));
    c=mix(c,frost,cover);
    vec2 ridge=up.xz*(windrow*.28*(1.-2.*verge));
    n=normalize(mix(n,up,cover*.43)-vec3(tilt.x,0.,tilt.y)*cover+vec3(ridge.x,0.,ridge.y));
    return cover;
}

#if !defined(OUTDOOR) || defined(ROADS)
float alpinePavement(vec3 p,bool shoulder,float paint,inout vec3 c,inout vec3 n) {
    vec2 field=alpineCoverage(p,true);
    float roadSnow=field.x;
    if (roadSnow<=0.) return 0.;
    float d2=dot(ray,ray);
    float near=1.-smoothstep(324.,3600.,d2);
    float patches=alpineDrift(p.xz*.24);
    float detail=.5;
    vec2 tilt=vec2(0.);
    if (near>0.) {
        detail=mix(.5,alpineDrift(p.xz*2.25),near);
        if (u_enhanced && d2<324.) {
            vec3 grit=alpineGrain(p.xz*16.);
            float weight=1.-smoothstep(49.,324.,d2);
            detail+=.65*(grit.x-.5)*weight;
            tilt=grit.yz*(.046*weight);
        }
    }
    // Lateral UV is shared by both graphics modes and every station. Four
    // compacted wheel paths run along the road, independently of live tracks.
    float halfWidth=abs(tex.x-.5);
    float outside=shoulder ? 1. : smoothstep(.315,.461,halfWidth);
    float offset=(patches-.5)*.023+(detail-.5)*.009;
    float path=abs(abs(halfWidth-.2335+offset)-.086);
    float worn=shoulder ? 0. : 1.-smoothstep(.009,.052+.014*patches,path);
    worn*=.59-.22*u_alpineWinter.y+.22*(patches-.5);
    float cover=clamp(roadSnow*(1.+.51*(patches-.5)+.51*(detail-.5)+.37*outside),0.,1.);
    float compressed=cover*(1.-.67*worn)*(1.-.44*paint);
    vec3 snow=mix(vec3(.39,.47,.55),vec3(.603,.672,.741),outside);
    snow*=.92+.21*(detail-.5)+.16*(patches-.5);
    snow*=1.-.3*worn-.14*u_alpineWinter.z;
    c=mix(c,snow,compressed);
    n=normalize(mix(n,normalize(normal),compressed*.44)-vec3(tilt.x,0.,tilt.y)*compressed);
    if (!u_enhanced) return 0.;
    if (u_trail.w>1.5) tireRelief(p.xz,true,1.4*roadSnow,c,n);
    return clamp(field.y*(.51+.52*worn)+roadSnow*u_alpineWinter.z*.45,0.,1.);
}
#endif

#if !defined(OUTDOOR) || defined(VEGETATION)
void alpineNeedles(vec3 p,bool blade,bool bark,bool card,inout vec3 c,inout vec3 n) {
    float snow=alpineCoverage(p,false).x;
    if (snow<=0.) return;
    float light=clamp(dot(c,vec3(.9,2.6,.8)),0.,1.);
    float branch=alpineDrift(p.xz*.74+vec2(.47,1.26)*p.y);
    // Cutout impostors use a shared upward normal. Preserve the original
    // needle silhouettes and dark trunk by weighting their baked light.
    float upward=card ? .57 : .34+.53*abs(n.y);
    float tip=blade ? .42+.46*(1.-tex.y) : upward;
    float deposit=smoothstep(.38,1.16,tip+.51*light+.61*(branch-.5));
    float amount=snow*(bark ? .15 : blade ? .94 : .87)*(blade ? .68+.32*deposit : deposit);
    vec3 snowcap=mix(vec3(.17,.234,.31),vec3(.625,.70,.78),.58*light+.42*branch);
    c=mix(c,snowcap,amount);
    n=normalize(n+vec3(0.,.48*amount,0.));
}
#endif
