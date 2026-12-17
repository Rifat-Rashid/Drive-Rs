#version 300 es
precision highp float;
precision highp int;
flat in int pane;
in vec3 direction;
uniform vec3 u_sunDirection, u_eye;
uniform float u_strength;
uniform mat4 u_fixedVP, u_farVP;
uniform mat4 u_previousFixedVP, u_previousFarVP;
uniform vec4 u_shadowFrames;
uniform highp sampler2DShadow u_landscape;
uniform sampler2D u_floor;
uniform vec2 u_valleyScale;
uniform float u_moisture;
out vec4 result;

// Match the complete intervals of valleyFog in surface.frag. Partial
// intervals depend on the actual visible depth and stay in the surface pass.
float valleyDensity(vec3 p,float height) {
    vec2 uv=p.xz*u_valleyScale+vec2(.5,3./7.);
    vec3 field=textureLod(u_floor,uv,0.).rgb;
    float above=p.y-255.*field.r;
    return field.b*smoothstep(-9.,-2.,above)*(1.-smoothstep(0.,6.+field.g*height,above));
}

float shaftLight(vec3 coord,float column,float row) {
    vec3 e=abs(coord-.5);
    float fade=1.-smoothstep(.45,.49,max(e.x,max(e.y,e.z)));
    coord.xy=coord.xy*.5+vec2(column,row);
    return texture(u_landscape,coord)*fade;
}

void main() {
    vec3 d=normalize(direction);
    if (pane==1) {
        float cool=1.-smoothstep(.09,.42,u_sunDirection.y);
        float height=12.+5.*cool+9.*u_moisture;
        result=vec4(valleyDensity(u_eye+d*41.,height),
                    valleyDensity(u_eye+d*122.,height),
                    valleyDensity(u_eye+d*242.,height),1.);
        return;
    }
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
    vec3 prevStep=(u_previousFixedVP*vec4(d,0.)).xyz*1.25;
    vec3 prevFarStep=(u_previousFarVP*vec4(d,0.)).xyz*1.25;
    vec3 prevP=(u_previousFixedVP*vec4(u_eye,1.)).xyz*.5+.5+prevStep*fraction;
    vec3 prevQ=(u_previousFarVP*vec4(u_eye,1.)).xyz*.5+.5+prevFarStep*fraction;
    float sum=0.;
    // Store light integrated up to 10, 20, 30 and 40 metres in RGBA.
    vec4 integrated;
    for (int layer=0;layer<4;layer++) {
        for (int j=0;j<4;j++) {
            vec3 edge=abs(mix(p,prevP,u_shadowFrames.z)-.5);
            float border=max(edge.x,max(edge.y,edge.z));
            // Select one atlas tile per stratum. Jitter breaks up the transition.
            bool near=border<.36+.09*offset;
            float column=near?0.:.5;
            vec2 frame=near?u_shadowFrames.xz:u_shadowFrames.yw;
            float light=shaftLight(near?p:q,column,frame.x);
            if (frame.y>0.)
                light=mix(light,shaftLight(near?prevP:prevQ,column,.5-frame.x),frame.y);
            sum+=light;
            p+=stepUV;
            q+=farStep;
            prevP+=prevStep;
            prevQ+=prevFarStep;
        }
        integrated[layer]=sum;
    }
    result=integrated*(u_strength*phase/16.);
}
