uniform vec4 u_beamProjection;
uniform mat3 u_carAxes;
uniform vec3 u_leftLamp,u_rightLamp;
uniform float u_headlights;

// An independent projector for each outer lens. Slopes are dimensionless,
// measured in the car frame so both cutoffs follow body pitch and roll.
float dippedBeam(vec3 delta, vec3 n, float side, bool particle) {
    float d=-delta.z;
    if (d<=.32 || d>=48. || abs(delta.x)>=.70*d || delta.y<-.35*d || delta.y>.084*d) return 0.;
    float facing=-dot(n,delta);
    if (!particle && facing<=0.) return 0.;
    float inv=1./d;
    vec2 slope=delta.xy*inv;
    // A low horizontal shelf on the oncoming side, rising toward the verge.
    float height=slope.y-.026*smoothstep(-.02,.16,slope.x);
    float cutoff=1.-smoothstep(-.016,.008,height);
    vec2 spot=(slope-vec2(.038*side,-.043))*vec2(6.6,13.);
    vec2 spread=(slope-vec2(.085*side,-.103))*vec2(1.67,3.95);
    float wide=1.-smoothstep(.03,1.,dot(spread,spread));
    float beam=wide*(.43*cutoff+.038*(1.-smoothstep(-.02,.058,height))
                    +1.55*cutoff/(1.+dot(spot,spot)));
    if (beam<=0.) return 0.;
    // Project directly into the upper row of the moving D24 atlas. Each
    // comparison uses bilinear hardware PCF. Add a small depth bias in metres
    // before the perspective divide, plus slope bias when casting.
    vec2 uv=vec2(.5+.25*side,.9375)+slope*u_beamProjection.xy;
    float z=u_beamProjection.z-u_beamProjection.w*inv*(1.+.006*inv)-.0000006;
    vec3 q=vec3(uv,z);
    float dist2=dot(delta,delta);
    float falloff=smoothstep(.32,1.1,d)*(1.-smoothstep(34.,48.,d))/(1.+.0039*dist2);
    // One filtered comparison per drop. Use two on opaque receivers.
    if (particle) return texture(u_moving,q)*beam*falloff;
    vec3 tap=vec3(.66/1536.,.28/1024.,0.);
    float visible=.5*(texture(u_moving,q-tap)+texture(u_moving,q+tap));
    facing*=inversesqrt(dist2);
    return visible*beam*falloff*facing/(.128+facing);
}

// Water particles use world positions for both lenses. Evaluated once at
// the centre so the entire streak or sheet crosses a shadow together.
float scatter(vec3 point) {
    if (u_headlights<=0.) return 0.;
    float energy=dippedBeam((point-u_leftLamp)*u_carAxes,vec3(0.),-1.,true)
                +dippedBeam((point-u_rightLamp)*u_carAxes,vec3(0.),1.,true);
    return u_headlights*energy/(.69+energy);
}
