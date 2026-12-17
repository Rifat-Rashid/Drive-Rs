#version 300 es
precision highp float;
precision highp int;

in vec2 uv;
uniform highp sampler2D u_depth;
uniform mat4 u_projection;
uniform float u_radius;
out vec4 result;

float eyeDepth(float depth) {
    return u_projection[3].z/(2.*depth-1.+u_projection[2].z);
}

// Angle between the unblocked tangent and the measured horizon. The error
// of this acos approximation stays below .002 radians on [-1,1].
vec2 arc(vec2 x) {
    vec2 a = min(abs(x),1.);
    vec2 angle = sqrt(1.-a)*(1.5707963+a*(-.2121+a*(.0743-.0187*a)));
    return mix(angle,3.14159265-angle,lessThan(x,vec2(0.)));
}

// Integrate the missing cosine-weighted arcs on both sides of a slice.
// theta is measured from the eye ray. For the positive side the integrand
// is (c*cos(theta)+s*sin(theta))*sin(theta), up to the tangent of the
// projected surface normal. Subtracting each slice's own open hemisphere
// keeps tilted planes unshaded even with only two slices.
float blocked(vec2 horizon,float c,vec2 s,float inverseLength) {
    vec2 sine = sqrt(max(vec2(0.),1.-horizon*horizon));
    vec2 angle = arc((c*sine-s*horizon)*inverseLength);
    vec2 loss = c*horizon*horizon+s*(angle+horizon*sine);
    return max(0.,.5*(loss.x+loss.y));
}

float sampleHorizon(vec2 d,float tangent,vec3 eye,vec3 normal,vec3 ray,float z,
                    vec2 pixel,vec2 size,vec2 texelAngle,float invRadius2) {
    vec2 q = clamp(pixel+d,vec2(0.),size-1.);
    float depth = texelFetch(u_depth,ivec2(q),0).r;
    float sampleZ = eyeDepth(depth);
    vec3 delta = ray*(sampleZ-z)+vec3((q-pixel)*texelAngle*sampleZ,0.);
    float r2 = dot(delta,delta);
    // A depth break farther than the search radius is not a wall. Reject
    // the tangent plane too, including pixel rounding along the ray.
    float weight = 1.-smoothstep(.06,1.,r2*invRadius2);
    if (depth>=1. || dot(normal,delta)<=.16*z*texelAngle.y) weight=0.;
    float h = dot(eye,delta)*inversesqrt(max(1e-12,r2));
    return mix(tangent,h,weight);
}

// Lift a 2-D unit direction into an orthonormal frame about the eye ray.
// This samples equal azimuths even near the sides of a wide display.
float slice(vec2 direction,vec3 eye,vec3 normal,vec3 ray,float z,vec2 pixel,
            vec2 size,vec2 texelAngle,float radius,float offset) {
    float tilt = dot(eye.xy,direction);
    vec3 t = vec3(direction-eye.xy*(tilt/(1.+eye.z)),-tilt);
    float c = max(.0001,dot(eye,normal));
    vec2 s = vec2(1.,-1.)*dot(t,normal);
    float inverseLength = inversesqrt(c*c+s.x*s.x);
    vec2 tangent = -s*inverseLength;
    vec2 horizon = tangent;
    vec2 span = (t.xy+ray.xy*t.z)*(radius/z)/texelAngle;
    float invRadius2 = 1./(radius*radius);
    for (int i=0;i<3;i++) {
        // Close steps resolve arch lips and spokes, long ones reach the
        // adjacent ground. Sample exact D24 texel centers, never mixed Z.
        float f = (float(i)+offset)/3.;
        vec2 stepPx = round(span*f*f+direction*1.4);
        float pos = sampleHorizon(stepPx,tangent.x,eye,normal,ray,z,pixel,size,texelAngle,invRadius2);
        float neg = sampleHorizon(-stepPx,tangent.y,eye,normal,ray,z,pixel,size,texelAngle,invRadius2);
        horizon = max(horizon,vec2(pos,neg));
    }
    return blocked(horizon,c,s,inverseLength);
}

void main() {
    vec2 size = vec2(textureSize(u_depth,0));
    vec2 pixel = 2.*floor(uv*ceil(.5*size));
    float depth = texelFetch(u_depth,ivec2(pixel),0).r;
    float z = eyeDepth(depth);
    result = vec4(0.);
    if (depth>=1. || z>=48.) return;

    // Window depth is affine on a projected plane. Prefer the smaller
    // one-sided derivative so an edge cannot rotate the receiver normal.
    vec2 lo = max(pixel-1.,0.);
    vec2 hi = min(pixel+1.,size-1.);
    vec2 left = depth-vec2(texelFetch(u_depth,ivec2(lo.x,pixel.y),0).r,
                           texelFetch(u_depth,ivec2(pixel.x,lo.y),0).r);
    vec2 right = vec2(texelFetch(u_depth,ivec2(hi.x,pixel.y),0).r,
                      texelFetch(u_depth,ivec2(pixel.x,hi.y),0).r)-depth;
    vec2 slope = mix(left,right,lessThan(abs(right),abs(left)));
    slope = mix(slope,right,equal(pixel,lo));
    slope = mix(slope,left,equal(pixel,hi));
    vec2 focal = vec2(u_projection[0].x,u_projection[1].y);
    vec2 texelAngle = 2./(size*focal);
    vec2 screen = ((2.*pixel+1.)/size-1.+u_projection[2].xy)/focal;
    vec2 gradient = slope*2./texelAngle;
    float scale = -u_projection[3].z/z;
    vec3 normal = normalize(vec3(gradient,scale+dot(gradient,screen)));
    vec3 ray = vec3(screen,-1.);
    vec3 eye = normalize(-ray);
    float radius = min(u_radius,72.*z*texelAngle.y);

    // Spatially interleave the azimuths. Traffic and the cockpit do not
    // accumulate history, so the pattern must stay stable between frames.
    float noise = fract(52.982*fract(dot(gl_FragCoord.xy,vec2(.06711056,.00583715))));
    float phi = 1.5707963*noise;
    vec2 axis = vec2(cos(phi),sin(phi));
    float offset = .42+.48*fract(7.*noise);
    float ao = slice(axis,eye,normal,ray,z,pixel,size,texelAngle,radius,offset)
             + slice(vec2(-axis.y,axis.x),eye,normal,ray,z,pixel,size,texelAngle,radius,1.32-offset);
    ao *= .5*(1.-smoothstep(32.,48.,z));

    // One managed RGBA8 field. Store linear Z at 1/1024 m and the local
    // relative depth slope for the edge-aware full-resolution reconstruction.
    float key = round(z*1024.);
    float slopeZ = 2.*max(abs(slope.x),abs(slope.y))/scale;
    result = vec4(ao,floor(key/256.)/255.,mod(key,256.)/255.,min(1.,slopeZ*24.));
}
