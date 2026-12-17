#version 300 es
precision highp float;
in vec2 uv;
out vec4 result;
uniform sampler2D u_texture, u_route, u_alpine, u_riviera;
uniform bool u_guided;
uniform vec4 u_roads, u_track, u_east, u_south;
uniform vec3 u_marker, u_waypoint;
uniform vec2 u_heading, u_half;
const vec3 ink=vec3(.014,.043,.079);
const vec3 ice=vec3(.26,.91,1.);
const vec3 white=vec3(.95,1.,1.);
const vec3 pink=vec3(1.,.28235,.53725);

float aa;
float fill(float d) { return 1.-smoothstep(-aa,aa,d); }
float band(float d,float width) { return fill(abs(d)-width); }

vec3 eventBadge(vec2 v,float kind,vec3 base) {
    float d=abs(v.x)+abs(v.y);
    vec3 accent=kind<1.5 ? ice : kind<2.5 ? vec3(1.,.30,.54) : vec3(1.,.76,.16);
    vec3 c=mix(base,ink,fill(d-15.));
    c=mix(c,accent,fill(d-12.8));
    c=mix(c,ink,fill(d-10.7));
    if (kind<1.5) {
        float hands=max(band(v.x,.78)*step(0.,v.y),band(v.y,.78)*step(0.,v.x));
        c=mix(c,white,max(band(length(v)-4.7,.8),hands*fill(length(v)-3.2)));
    } else if (kind<2.5) {
        c=mix(c,white,band(abs(v.x-v.y*.52)-2.1,1.1)*fill(abs(v.y)-4.));
    } else {
        float check=mod(dot(floor(v/3.),vec2(1.)),2.);
        c=mix(c,white,check*fill(max(abs(v.x),abs(v.y))-5.));
    }
    return c;
}

void main() {
    // Logical pixels with the car at the origin and the bonnet pointing up.
    vec2 p=(uv-.5)*vec2(2.,-2.)*u_half.x;
    float r=length(p), radius=u_half.y;
    aa=.66*fwidth(p.x);
    vec2 north=vec2(-u_heading.x,u_heading.y);
    vec2 badge=p-north*radius;
    if (r>radius+8. && length(badge)>13.) discard;
    vec2 map=vec2(dot(p,north.yx*vec2(1.,-1.)),dot(p,north))/radius;
    vec2 original=u_roads.xy+map*u_roads.zw;
    float field=original.x<0. || original.x>1. || original.y>1. ? 1. : textureLod(u_texture,original,0.).a;
    if (u_east.z>0.) field=min(field,textureLod(u_alpine,u_east.xy+map*u_east.zw,0.).a);
    if (u_south.z>0.) field=min(field,textureLod(u_riviera,u_south.xy+map*u_south.zw,0.).a);
    float d=(field*255.-128.)*.25;
    float fade=smoothstep(radius*.5,radius,r);
    vec3 c=mix(vec3(.055,.178,.226),ink,.4+.6*fade);
    // A quiet grid turns with the road network.
    vec2 grid=abs(fract((u_roads.xy+map*u_roads.zw)*vec2(76.,57.)+.5)-.5);
    c+=vec3(.014,.045,.055)*(1.-smoothstep(.0,.047,min(grid.x,grid.y)));
    float edge=(d-6.)*.21;
    c+=vec3(.015,.16,.21)*exp2(-abs(edge)*.52);
    c=mix(c,ink,fill(edge-1.65));
    c=mix(c,vec3(.39,.69,.78),fill(edge-.5));
    vec3 asphalt=mix(vec3(.90,.96,.95),vec3(.36,.50,.54),smoothstep(9.,31.,-d));
    c=mix(c,asphalt,fill(edge+.3));
    float alpha=mix(.86,1.,fill(edge));
    if (u_track.z>0.) {
        float line=textureLod(u_route,u_track.xy+map*u_track.zw,0.).a;
        if (u_guided) {
            // Convert the route mask's 11-texel falloff to dial pixels at this zoom.
            float offset=(1.-line)*11.*radius/(512.*u_track.z);
            c=mix(c,ink,fill(offset-3.45));
            c=mix(c,pink,fill(offset-2.35));
            alpha=max(alpha,fill(offset-3.45));
        } else c=mix(c,vec3(.0,.82,1.),line);
    }
    c*=1.-.26*fade;
    float distanceToMarker=length(u_marker.xy);
    bool hasEvent=u_marker.z>0. && distanceToMarker>15. && distanceToMarker<radius;
    vec2 eventPos=hasEvent ? u_marker.xy*min(1.,(radius-17.)/distanceToMarker) : vec2(0.);
    if (u_waypoint.z>0.) {
        vec2 v=p-u_waypoint.xy;
        float targetDistance=length(v);
        if (targetDistance<30.) {
            // Expand to a halo when the car or an event badge sits on the target.
            float gap=min(length(u_waypoint.xy),distance(u_waypoint.xy,eventPos));
            float ring=mix(18.,8.,smoothstep(3.,18.,gap));
            float shape=min(abs(targetDistance-ring)-1.8,targetDistance-2.2);
            if (u_waypoint.z>1.5) {
                // Trail the target so the compass tab cannot cover the bearing cue.
                vec2 axis=normalize(u_waypoint.xy);
                float side=abs(dot(v,vec2(axis.y,-axis.x)));
                float arrow=abs(dot(v,axis)+side*.86+13.)*.76;
                shape=min(shape,max(arrow-2.,side-8.));
            }
            c=mix(c,ink,fill(shape-2.9));
            c=mix(c,white,fill(shape-1.35));
            c=mix(c,pink,fill(shape));
            alpha=max(alpha,fill(shape-2.9));
        }
    }
    if (hasEvent) {
        vec2 v=p-eventPos;
        if (length(v)<16.) {
            c=eventBadge(v,u_marker.z,c);
            alpha=1.;
        }
    }

    // Two fine concentric rings with illuminated side arcs and compass ticks.
    float rim=r-radius;
    c=mix(c,ink,1.-fill(rim+4.));
    c=mix(c,vec3(.22,.52,.60),band(rim+3.,.56));
    float arc=smoothstep(.64,.68,abs(p.x)/radius);
    c=mix(c,mix(vec3(.36,.61,.68),ice,arc),band(rim-.6,.78+.6*arc));
    c+=ice*arc*.24*band(rim-.6,3.4);
    if (rim>-9.) {
        float angle=atan(map.x,map.y)*3.81971863;
        float dash=abs(fract(angle+.5)-.5)*23.;
        float major=step(.96,max(abs(map.x),abs(map.y)));
        c=mix(c,white,fill(dash-.65-.32*major)*band(rim+1.5,1.8+1.4*major)*.86);
        alpha=mix(alpha,.97,smoothstep(-6.,-2.,rim))*(1.-smoothstep(3.,7.,rim));
    }

    // A north tab stays upright as it orbits the dial.
    float b=length(badge);
    if (b<13.) {
        vec3 tab=mix(ink,ice,band(b-9.5,.72));
        float letter=min(abs(abs(badge.x)-3.1),abs(badge.x+.69*badge.y)*.82);
        tab=mix(tab,white,fill(letter-.95)*fill(abs(badge.y)-4.65));
        c=mix(c,tab,fill(b-11.));
        alpha=max(alpha,fill(b-11.));
    }

    // Faceted player arrow with a dark keyline for white roads.
    if (r<22.) {
        float arrow=max(dot(vec2(abs(p.x),p.y-13.5),vec2(.922,.387)),
                        -p.y-5.-abs(p.x)*.51);
        c=mix(c,ink,fill(arrow-2.));
        c=mix(c,vec3(1.,.97,.69),fill(arrow));
        vec3 amber=mix(vec3(1.,.81,.11),vec3(1.,.45,.03),smoothstep(-aa,aa,p.x));
        c=mix(c,amber,fill(arrow+1.25));
        alpha=max(alpha,fill(arrow-2.));
    }
    result=vec4(c,alpha);
}
