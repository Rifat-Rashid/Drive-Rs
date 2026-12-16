#version 300 es
precision highp float;
in vec3 direction;
uniform vec3 u_sunDirection, u_eye;
uniform float u_strength;
uniform mat4 u_fixedVP;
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
    vec3 p=start+stepUV*(.13+.74*offset);
    float sum=0.;
    // Store light integrated up to 10, 20, 30 and 40 metres in RGBA.
    vec4 integrated;
    for (int layer=0;layer<4;layer++) {
        for (int j=0;j<4;j++) {
            vec3 edge=abs(p-.5);
            float border=max(edge.x,max(edge.y,edge.z));
            sum+=texture(u_landscape,p)*(1.-smoothstep(.39,.49,border));
            p+=stepUV;
        }
        integrated[layer]=sum;
    }
    result=integrated*(u_strength*phase/16.);
}
