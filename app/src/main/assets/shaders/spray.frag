#version 300 es
precision highp float;
in vec2 local;
in vec3 spray;
flat in float illumination;
uniform sampler2D u_detail;
uniform float u_light;
out vec4 result;

void main() {
    float radius=dot(local,local);
    float alpha, light;
    if (spray.y>0.) {
        // Tear the rising sheets into filaments. The two frequencies travel
        // with each patch, so screen movement never reseeds their breakup.
        vec2 q=vec2(spray.y,.29*spray.y)+local*vec2(.16,.078);
        vec2 a=texture(u_detail,q).rg;
        vec2 b=texture(u_detail,2.73*q+vec2(0.,.052*spray.z)).gr;
        float froth=clamp(.53+6.3*(a.x-a.y)+7.6*(b.x-b.y),0.,1.);
        float fringe=1.-smoothstep(.09,1.,radius);
        alpha=fringe*mix(.17,1.38,froth*froth);
        light=.76+.31*froth;
    } else {
        // Sunlit cores and a softer trailing tip on fast droplets.
        float core=1.-smoothstep(.04,.78,radius);
        alpha=core*(.83+.24*local.y);
        light=.81+.37*core;
    }
    vec3 tint=vec3(.84,.96,1.)*u_light+vec3(.93,.84,.68)*illumination;
    if (abs(spray.y)>2.) {
        tint=vec3(.93,.96,1.)*(.25+.86*u_light)+vec3(1.,.93,.82)*illumination;
        if (spray.y>0.) alpha=mix(alpha,.54*(1.-smoothstep(.02,1.,radius)),.6);
    }
    result=vec4(tint*light,alpha*spray.x*(1.+.6*illumination));
}
