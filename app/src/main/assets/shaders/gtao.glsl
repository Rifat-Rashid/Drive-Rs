uniform highp sampler2D u_gtao;

// Gather the four surrounding GTAO samples. A tilted surface tolerates its
// own local slope, but samples on the other side of a depth edge go to zero.
// If a thin receiver has no representation, leave it unoccluded.
float occlusion(vec2 pixel,float z) {
    // The half-size pass reads full-resolution pixel 2*i at centre 2*i+.5.
    vec2 p = .5*pixel-.25;
    vec2 f = fract(p);
    ivec2 hi = textureSize(u_gtao,0)-1;
    ivec2 a = clamp(ivec2(floor(p)),ivec2(0),hi);
    ivec2 b = clamp(ivec2(floor(p))+1,ivec2(0),hi);
    vec4 x = texelFetch(u_gtao,a,0);
    vec4 y = texelFetch(u_gtao,ivec2(b.x,a.y),0);
    vec4 w = texelFetch(u_gtao,ivec2(a.x,b.y),0);
    vec4 v = texelFetch(u_gtao,b,0);
    vec4 depth = (vec4(x.g,y.g,w.g,v.g)*256.+vec4(x.b,y.b,w.b,v.b))*(255./1024.);
    vec4 tolerance = .0015+z*(.003+min(vec4(.04),vec4(x.a,y.a,w.a,v.a)*.11));
    vec4 support = 1.-smoothstep(.35*tolerance,tolerance,abs(depth-z));
    vec4 weight = support*vec4(1.-f.x,f.x,1.-f.x,f.x)*vec4(1.-f.y,1.-f.y,f.y,f.y);
    return dot(weight,vec4(x.r,y.r,w.r,v.r))/max(.35,dot(weight,vec4(1.)));
}
