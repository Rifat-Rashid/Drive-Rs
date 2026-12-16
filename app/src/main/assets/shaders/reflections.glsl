// Inserted in the Enhanced resolve. Both scene textures contain this frame,
// including the camera jitter. A zero confidence leaves the existing reflection.
vec4 traceReflection(vec2 uv, vec3 position, bool player, float depth) {
    const float range = 52.;
    float distanceZ = -position.z;
    vec2 radius = 2.*u_texel;
    if (distanceZ>=64. || depth>=1. || any(lessThanEqual(min(uv,1.-uv),radius))) return vec4(0.);

    // Window depth is affine across a projected plane. Use a central difference
    // where both sides agree and the shallower slope at silhouettes.
    vec2 left = depth-vec2(textureLod(u_depth,uv-radius*vec2(1.,0.),0.).r,
                          textureLod(u_depth,uv-radius*vec2(0.,1.),0.).r);
    vec2 right = vec2(textureLod(u_depth,uv+radius*vec2(1.,0.),0.).r,
                      textureLod(u_depth,uv+radius*vec2(0.,1.),0.).r)-depth;
    vec2 nearest = mix(left,right,lessThan(abs(right),abs(left)));
    vec2 slope = mix(.5*(left+right),nearest,greaterThan(abs(left-right),.6*abs(nearest)+2e-7));
    float scale = -u_projection[3].z/distanceZ;
    if (max(abs(slope.x),abs(slope.y))>.1*scale) return vec4(0.);
    vec2 focal = vec2(u_projection[0].x,u_projection[1].y);
    vec2 gradient = slope*focal/radius;
    vec2 screen = position.xy/distanceZ;
    vec3 normal = normalize(vec3(gradient,scale+dot(gradient,screen)));
    vec3 incoming = normalize(position);
    vec3 reflected = reflect(incoming,normal);
    float forward = dot(incoming,reflected);
    if (forward<-.5) return vec4(0.);

    // Project once. UV and window depth vary linearly with t / -viewZ(t)
    // for a ray of length t. Clip to the viewport and to the near plane.
    vec3 origin = vec3(uv,depth);
    vec3 velocity = .5*vec3(focal*(reflected.xy+screen*reflected.z),-scale*reflected.z);
    vec3 border = mix(origin,1.-origin,greaterThan(velocity,vec3(0.)));
    vec3 limit = border/max(abs(velocity),vec3(1e-7));
    float end = min(range/max(.001,distanceZ-range*reflected.z),min(limit.x,min(limit.y,limit.z)));
    vec3 delta = velocity*end;
    vec2 pixels = abs(delta.xy)/u_texel;
    float span = max(pixels.x,pixels.y);
    if (span<3.) return vec4(0.);

    // Take shorter strides near the receiver. March nearest D24 samples only,
    // then refine the first crossing before fetching a single source color.
    float pixel = 1./span;
    float depthStep = 1./max(delta.z,1e-8);
    float lo = 0., hi = 0., before = 0., after = 0.;
    for (int i=1;i<=10;i++) {
        float f = float(i)/10.;
        hi = mix(2.*pixel,.999,f*(.42+.58*f));
        // Do not stride over the top of a car. If the last sample would
        // intersect the ray sooner, advance just past that depth instead.
        if (i>1) hi = min(hi,lo+max(pixel,(2e-7-before)*depthStep));
        vec3 p = origin+delta*hi;
        after = p.z-textureLod(u_depth,p.xy,0.).r;
        if (after>=0.) break;
        lo = hi;
        before = after;
    }
    if (after<0.) return vec4(0.);
    for (int i=0;i<3;i++) {
        float mid = .5*(lo+hi);
        vec3 p = origin+delta*mid;
        float gap = p.z-textureLod(u_depth,p.xy,0.).r;
        if (gap<0.) { lo=mid; before=gap; }
        else { hi=mid; after=gap; }
    }
    float hit = mix(lo,hi,-before/max(1e-8,after-before));
    vec3 p = origin+delta*hit;
    float sampleDepth = textureLod(u_depth,p.xy,0.).r;
    if (sampleDepth>=1.) return vec4(0.);
    float z = eyeDepth(sampleDepth);
    float separation = abs(eyeDepth(p.z)-z);
    float thickness = .08+.012*z;
    // A foreground silhouette can flip the sign without a real intersection.
    // Compare the refined sample to the crossing side in window depth units.
    float crossingDepth = depth+hi*delta.z-after;
    if (separation>=thickness || abs(crossingDepth-sampleDepth)*z*z > -u_projection[3].z*thickness)
        return vec4(0.);

    vec4 scene = textureLod(u_scene,p.xy,0.);
    if (player && scene.a>.65) return vec4(0.);
    vec2 edge = min(p.xy,1.-p.xy);
    float travel = hit*end*z;
    float confidence = smoothstep(0.,.045,min(edge.x,edge.y))
                     * smoothstep(2.,9.,hit*span)
                     * smoothstep(-.5,.1,forward)
                     * (1.-smoothstep(.35*thickness,thickness,separation))
                     * (1.-smoothstep(32.,range,travel))
                     * (1.-smoothstep(40.,64.,distanceZ));
    return vec4(scene.rgb,confidence);
}
