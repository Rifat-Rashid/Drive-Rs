#version 300 es
precision highp float;
layout(location=0) in vec3 a_position;
layout(location=1) in vec3 a_normal;
layout(location=2) in vec2 a_texCoord0;
layout(location=3) in vec4 a_color;
layout(location=4) in vec4 a_root;
layout(location=5) in vec4 a_slopeYaw;
layout(location=6) in vec4 a_plant;
uniform mat4 u_viewProjection;
uniform mat4 u_model;
uniform mat4 u_cones[32];
uniform bool u_enhanced, u_garage;
uniform mat4 u_fixedVP, u_farVP, u_movingVP;
out vec3 fixedShadow, farShadow, movingShadow;
uniform mat4 u_previousFixedVP, u_previousFarVP;
out vec3 previousFixedShadow, previousFarShadow;
uniform vec3 u_eye;
uniform vec4 u_foliageRange; // grass start/end, tree start/end
out vec2 tex;
out vec3 normal;
out vec3 ray;
out vec3 panel;
out vec4 tint;
uniform highp int u_mode;
uniform vec4 u_relief; // simulation XZ origin, encoded height scale and base
uniform vec4 u_highlands[32]; // two patch centers per vector
uniform highp sampler2D u_ground0;
uniform highp sampler2D u_irradiance;
uniform bool u_hasIrradiance;
out vec4 indirectLight;
uniform vec2 u_wind; // one turn per weather cycle, strength
uniform vec3 u_grove; // landscape upgrade, fine wind and canopy detail
uniform int u_bendCount;
uniform vec4 u_bendBounds;
uniform vec4 u_bendPath[7], u_bendShape[7], u_bendForce[7];

// The close-view grass and low, flexible leaf tips can brush the car. Its
// footprint is followed by up to six grounded sweeps, aged at each endpoint.
vec3 brushed(vec3 p,vec3 wind,int type,float tip) {
    if (u_bendCount==0 || tip<=0. || any(lessThan(p.xz,u_bendBounds.xy))
            || any(greaterThan(p.xz,u_bendBounds.zw))) return wind;
    float best=0.;
    vec2 push=vec2(0.);
    for (int i=0;i<u_bendCount;i++) {
        vec4 path=u_bendPath[i], shape=u_bendShape[i];
        vec2 offset=p.xz-path.xy;
        float t=clamp(dot(offset,path.zw)*shape.w,0.,1.);
        vec2 side=(offset-t*path.zw)*shape.z;
        float d2=dot(side,side);
        if (d2>=1.) continue;
        float h=p.y-(shape.x+t*shape.y);
        float reach=type==6 ? 1.-smoothstep(.34,.79,abs(h-.23))
                            : smoothstep(.04,.25,h)*(1.-smoothstep(.85,1.36,h));
        vec4 drive=u_bendForce[i];
        float weight=reach*(1.-smoothstep(.26,1.,d2))*mix(drive.z,drive.w,t);
        if (weight>best) {
            best=weight;
            push=.21*drive.xy+.23*side;
        }
    }
    // Fold the blade down and part it in the travel direction. Keep leaf-tip
    // displacement small compared with the wind across the rest of the crown.
    float bend=tip*best*(type==6 ? 1. : .18);
    return mix(wind,p,.82*bend)+bend*vec3(push.x,-.23*bend,push.y);
}

// Shared by surface, directional shadow and reflection passes.
vec3 inWind(vec3 p) {
    int type=(u_mode>>21)&7;
    if (type==0) return p;
    vec2 uv=a_texCoord0;
    float weight=1.;
    if (type==6) {
        // Grass tufts have V=1 at the root, reducing bend toward the soil.
        weight=clamp(1.-uv.y,0.,1.);
        weight*=weight;
    } else if (type==2) {
        // Cypress trunk tiles below V=0. Pin each frond at V=1.
        weight=step(0.,uv.y)*(1.-uv.y);
    } else if (type>=3) {
        // Each tree spans two crossed cards. Account for rotated atlas tiles.
        if (type==4) weight=step(uv.y,uv.x<.659 ? .5 : .15);
        // The first card is rotated in the atlas. Its crown lies at U=0.
        else if (type==5) weight=uv.x<.306 ? step(uv.x,.1) : step(uv.y,.95);
        else weight=step(uv.y,.95);
    }
    float t=u_wind.x;
    if (u_grove.x>0.) {
        // One 70 m gust shared by adjacent plants, with slower crown motion
        // and shorter ripples. Integer harmonics join across the weather loop.
        float field=dot(p.xz,vec2(.082,.027));
        float gust=sin(field-29.*t)+.35*sin(field*.48+dot(p.xz,vec2(-.027,.052))-47.*t);
        float sway=sin(dot(p,vec3(.251,.162,.071))-89.*t);
        float ripple=u_grove.y>0. ? sin(dot(p,vec3(1.11,1.32,.67))-281.*t) : 0.;
        bool card=type>=3 && type<=5;
        float amplitude=card ? .225 : type==6 ? .078 : .103;
        if (type==1 && (u_mode & 16777216)!=0)
            weight*=smoothstep(.35,9.,a_position.y);
        vec3 flow=vec3(1.,0.,.30)*(.32+.48*gust+.26*sway);
        if (!card) flow+=vec3(.091,.055,-.103)*ripple;
        if (type==6) flow.y-=.27*abs(flow.x);
        if (type==6 && (u_mode & 134217728)!=0) weight*=smoothstep(0.,.28,a_root.w);
        vec3 displaced=p+weight*u_wind.y*amplitude*flow;
        if (type==6 || type==1 || type==2) return brushed(p,displaced,type,weight);
        return displaced;
    }
    float gust=sin(dot(p.xz,vec2(.126,.035))-39.*t);
    float sway=sin(dot(p,vec3(.19,.24,.081))-91.*t);
    float flutter=sin(dot(p,vec3(.87,1.43,.53))-367.*t);
    bool treeCard=type>=3 && type<=5;
    float bend=treeCard ? .26 : type==6 ? .105 : .086;
    float broad=.28+.55*gust+.36*sway;
    vec3 ripple=vec3(.26,.16,-.21)*flutter;
    vec3 wind=p+weight*u_wind.y*bend*(vec3(1.,0.,.30)*broad+(treeCard ? .15 : 1.)*ripple);
    if (type==6 || type==1 || type==2) return brushed(p,wind,type,weight);
    return wind;
}
// Sample the same stationary probes for the body, traffic and world. The guide
// texels are twice as wide as the transport texels. Deck height is stored as
// a coverage-weighted moment so a bridge does not develop sloping edges.
vec4 transport(vec3 p,vec3 n) {
    const vec4 neutral=vec4(0.,0.,0.,1.);
    float d2=dot(ray,ray);
    if (!u_hasIrradiance || d2>=90000. || p.x>5000.) return neutral;
    vec2 uv=p.xz*vec2(1./10000.,-1./7000.)+vec2(.5,3./7.);
    uv=clamp(uv,vec2(.5/960.,.5/672.),1.-vec2(.5/960.,.5/672.));
    vec4 field=textureLod(u_irradiance,uv*vec2(1.,2./3.),0.);
    vec2 page=uv*vec2(.5,1./3.)+vec2(0.,2./3.);
    vec4 guide=textureLod(u_irradiance,page,0.);
    vec4 deck=textureLod(u_irradiance,page+vec2(.5,0.),0.);
    const vec2 scale=vec2(510.,255./128.);
    float floorY=dot(guide.rg,scale)-16.;
    float overhead=dot(deck.rg,scale)/max(deck.b,.001)-16.;
    float bridge=smoothstep(.15,.85,deck.b)*smoothstep(1.4,4.,overhead-p.y);
    float shelter=max(bridge,smoothstep(2.7,8.,floorY-p.y));
    float altitude=p.y-max(floorY,mix(floorY,overhead,smoothstep(.25,.8,deck.b)));
    float weight=(1.-smoothstep(14400.,90000.,d2))*(1.-smoothstep(4.,28.,altitude));
    float sky=field.a*(1.-.78*shelter);
    // Directional first moment of blocked sky. A door facing a wall receives
    // more of that wall's return than the far door or an upward-facing roof.
    float facing=clamp(dot(n.xz,guide.ba*2.-1.),-.68,.68);
    vec3 bounce=field.rgb*((1.+facing)*(.46+.54*deck.a)*(1.-.93*shelter)/1.7);
    return mix(neutral,vec4(bounce,sky),weight);
}

void main() {
    indirectLight=vec4(0.,0.,0.,1.);
    if ((u_mode & 536870912)!=0) {
        // Each 125 m patch stays on the original 7.8125 m relief lattice.
        vec4 centers=u_highlands[gl_InstanceID/2];
        vec2 xz=((gl_InstanceID & 1)==0 ? centers.xy : centers.zw)+a_position.xy;
        vec2 grid=(xz*vec2(1.,-1.)-u_relief.xy)*.128;
        vec4 field=texelFetch(u_ground0,ivec2(round(grid)),0);
        float y=dot(field.rg,vec2(65280.,255.)*u_relief.z)+u_relief.w;
        vec2 slope=(field.ba*255.-128.)*vec2(1.,-1.)/127.;
        normal=vec3(slope.x,sqrt(max(0.,1.-dot(slope,slope))),slope.y);
        tex=grid/vec2(textureSize(u_ground0,0)-1);
        vec3 p=vec3(xz.x,y,xz.y);
        // Keep the physical elevation for the winter material as the overlap
        // skirt moves vertically during the detailed terrain handoff.
        panel=p;
        tint=vec4(u_relief.x>=5000. ? 1. : 0.,0.,0.,1.);
        // Keep the overlapping coarse surface under the detailed ground.
        float drop=12.*(1.-smoothstep(490.,652.,distance(p,u_eye)));
        if (u_relief.x>=5000.) {
            // The scenic rim has no detailed surface above it. Meet the last
            // row of driveable cells at their unchanged boundary elevations.
            float edge=min(12000.-xz.x,min(3000.-xz.y,xz.y+2000.));
            drop*=smoothstep(0.,32.,edge);
        }
        p.y-=drop;
        ray=u_eye-p;
        gl_Position=u_viewProjection*vec4(p,1.);
        return;
    }
    mat4 model = (u_mode & 1073741824)!=0 ? u_cones[gl_InstanceID] : u_model;
    vec4 world = model * vec4(a_position, 1.);
    tex = a_texCoord0;
    normal = mat3(model) * a_normal;
    tint = a_color;
    if (u_enhanced && !u_garage) {
        if ((u_mode & 134217728)!=0 && ((u_mode>>21)&7)==3) {
            // The atlas fits the original X and Z views side by side. Keep
            // wind anchored to the original unmodified UVs in inWind().
            tex=vec2(tex.x*1.90-.37*step(.37,tex.x)+.015,(tex.y-1.)*2.10+.965);
        } else if ((u_mode & 134217728)!=0) {
            // One compact record per root, shared by curved blades and cutout
            // clumps. The two leading coefficients track the real terrain slope.
            vec2 yaw=a_slopeYaw.zw;
            mat2 turn=mat2(yaw,vec2(-yaw.y,yaw.x));
            float h=a_root.w;
            float width=smoothstep(0.,.16,h);
            vec2 local=turn*a_position.xz*width;
            world.xyz=a_root.xyz+vec3(local.x,dot(local,a_slopeYaw.xy)+a_position.y*h,local.y);
            normal.xz=turn*a_normal.xz-.56*a_slopeYaw.xy;
            float variant=floor(fract(abs(yaw.x-yaw.y)*3.73)*4.);
            tex.x+=.25*variant;
            tint.rgb*=a_plant.rgb;
        } else if (((u_mode>>21)&7)==6) {
            // Three crossed quads share one anchor. Vary the axis per anchor,
            // keeping both roots inside the baked clearance around the road.
            // Three indexed quads per root, four distinct corners each.
            highp int seed=gl_VertexID/12;
            float angle=float(seed)*2.39996323;
            vec2 axis=vec2(cos(angle),sin(angle));
            float offset=.16+.04*fract(float(seed)*.618034);
            world.xz+=axis*(gl_InstanceID==0 ? -offset : offset);
            world.y-=.09*a_texCoord0.y;
            if (gl_InstanceID==1) {
                tex.x=1.-tex.x;
                world.y+=.026*(1.-a_texCoord0.y);
            }
            float fade=smoothstep(u_foliageRange.x,u_foliageRange.y,distance(world.xz,u_eye.xz));
            world.y-=.57*(1.-a_texCoord0.y)*fade;
        } else if ((u_mode & 16777216)!=0 && u_grove.z>0.) {
            // Nonuniform trunk/crown scales need a reciprocal normal transform.
            vec3 scale2=vec3(dot(model[0].xyz,model[0].xyz),dot(model[1].xyz,model[1].xyz),
                             dot(model[2].xyz,model[2].xyz));
            normal=normalize(mat3(model)*(a_normal/max(scale2,vec3(.0001))));
            if ((u_mode & 1)!=0) {
                float variation=fract(dot(model[3].xz,vec2(.0813,.1357)));
                float crown=smoothstep(1.,19.,a_position.y);
                tint.rgb*=mix(vec3(.956,.982,.94),vec3(1.074,1.016,.975),variation)*mix(.92,1.04,crown);
            }
        }
        world.xyz=inWind(world.xyz);
    }
    ray = u_eye - world.xyz;
    // Preserve millimetre-scale detail even kilometres from the world origin.
    panel = a_position;
    if (u_enhanced && !u_garage) {
        indirectLight=transport(world.xyz,normal);
        fixedShadow=(u_fixedVP*world).xyz*.5+.5;
        farShadow=(u_farVP*world).xyz*.5+.5;
        previousFixedShadow=(u_previousFixedVP*world).xyz*.5+.5;
        previousFarShadow=(u_previousFarVP*world).xyz*.5+.5;
        movingShadow=(u_movingVP*world).xyz*.5+.5;
    }
    gl_Position = u_viewProjection * world;
}
