#version 300 es
precision highp float;
in vec3 direction;
uniform vec3 u_sunDirection, u_eye;
uniform float u_strength;
uniform mat4 u_fixedVP, u_farVP;
uniform highp sampler2DShadow u_landscape;
out vec4 result;

void main() {
    vec3 d=normalize(direction);
    float facing=dot(d,u_sunDirection);
    if (facing<=.04) {
        result=vec4(0.);
        return;
    }
    float phase=smoothstep(.04,.42,facing)/(1.+6.*(1.-facing));
    // The orthographic sun projection makes the entire walk affine. Jitter
    // within each stratum to break up rings without temporal history.
    vec3 start=(u_fixedVP*vec4(u_eye,1.)).xyz*.5+.5;
    vec3 stepUV=(u_fixedVP*vec4(d,0.)).xyz*1.25;
    float offset=fract(52.982*fract(dot(gl_FragCoord.xy,vec2(.06711,.00584))));
    float fraction=.13+.74*offset;
    vec3 p=start+stepUV*fraction;
    vec3 farStep=(u_farVP*vec4(d,0.)).xyz*1.25;
    vec3 q=(u_farVP*vec4(u_eye,1.)).xyz*.5+.5+farStep*fraction;
    float sum=0.;
    // Store light integrated up to 10, 20, 30 and 40 metres in RGBA.
    vec4 integrated;
    for (int layer=0;layer<4;layer++) {
        for (int j=0;j<4;j++) {
            vec3 edge=abs(p-.5);
            float border=max(edge.x,max(edge.y,edge.z));
            // Select one atlas tile per stratum. Jitter breaks up the transition.
            bool near=border<.36+.09*offset;
            vec3 coord=near?p:q;
            vec3 e=abs(coord-.5);
            float fade=1.-smoothstep(.45,.49,max(e.x,max(e.y,e.z)));
            coord.x=coord.x*.5+(near?0.:.5);
            sum+=texture(u_landscape,coord)*fade;
            p+=stepUV;
            q+=farStep;
        }
        integrated[layer]=sum;
    }
    result=integrated*(u_strength*phase/16.);
}
