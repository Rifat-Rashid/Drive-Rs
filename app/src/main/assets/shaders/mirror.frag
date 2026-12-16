#version 300 es
precision highp float;
in vec2 uv;
uniform sampler2D u_texture;
out vec4 result;

void main() {
    // Shallow taper, a rounded dark housing, and a narrow metallic inner lip.
    vec2 p=(uv-.5)*vec2(320.,80.);
    vec2 q=abs(p)-vec2(145.-p.y*.118,28.);
    float d=length(max(q,vec2(0.)))+min(max(q.x,q.y),0.)-10.;
    float aa=.65*fwidth(d);
    // GL framebuffers have a bottom-left origin. Reverse X for a rear-view mirror.
    vec3 view=texture(u_texture,1.-uv).rgb;
    float corners=smoothstep(.67,1.2,length((uv-.5)*2.));
    view*=vec3(.97,1.,1.02)*(1.-.18*corners);
    vec3 metal=mix(vec3(.10,.15,.19),vec3(.54,.63,.69),1.-uv.y);
    vec3 rim=mix(vec3(.018,.025,.032),metal,1.-smoothstep(.34,1.25,abs(d+2.)));
    result=vec4(mix(rim,view,1.-smoothstep(-4.-aa,-4.+aa,d)),1.-smoothstep(-aa,aa,d));
}
