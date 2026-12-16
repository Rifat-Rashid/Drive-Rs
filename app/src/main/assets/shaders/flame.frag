#version 300 es
precision highp float;
uniform vec3 u_flame;
in vec3 entry;
flat in vec3 eye;
out vec4 result;

void main() {
    vec3 ray=normalize(entry-eye);
    vec3 wall=mix(vec3(-.43,-.215,0.),vec3(.43,.295,1.17),step(vec3(0.),ray));
    vec3 reach=(wall-entry)/(sign(ray)*max(abs(ray),vec3(.00001))+vec3(1.e-7));
    float ds=min(reach.x,min(reach.y,reach.z))/24.;
    // Stagger the ray samples so the flame has no visible cross sections at grazing angles.
    float jitter=fract(52.982*fract(dot(gl_FragCoord.xy,vec2(.06711,.00584))));
    float t=u_flame.x;
    float load=u_flame.y;
    float burst=u_flame.z;
    float strength=max(load,burst);
    vec3 sum=vec3(0.);
    float opacity=0.;
    for (int j=0;j<24;j++) {
        vec3 p=entry+ray*(float(j)+.2+.6*jitter)*ds;
        float side=p.x<0.?-1.:1.;
        float phase=side*1.79+t*35.-p.z*15.;
        float shake=.072*sin(t*37.+side)+.064*cos(phase*.84);
        float span=min(1.13,(.23+.34*load+.96*burst)*(1.+shake));
        float u=p.z/span;
        if (u>=1. || u<0.) continue;
        vec2 q=vec2(abs(p.x)-.126,p.y-.058*u*u);
        q+=u*vec2(.021*sin(phase)+.009*sin(2.9*phase),.025*cos(phase*1.7));
        float ripple=.12*sin(phase+q.x*58.)+.09*cos(phase*2.7+q.y*78.);
        float twist=sin(phase*1.6+q.x*174.+q.y*36.)*.52+cos(q.x*89.-q.y*111.+phase*.61)*.48;
        float radius=.10+.9*(1.-u*u)+ripple*.52;
        vec2 core=q/vec2(.072,.030+.026*u+.012*burst);
        float r2=dot(core,core)/max(radius*radius,.012);
        float tail=(1.-smoothstep(.30,1.,u)) * smoothstep(0.,.04,abs(p.x));
        float tongues=1.-smoothstep(.51,1.18,u+twist*.43);
        float jet=exp2(-3.2*r2)*tail*(.8+.5*twist);
        float edge=(1.-smoothstep(.14,1.28,r2+.55*twist))*tail*tongues;
        float bloom=exp2(-.54*r2)*tail;
        float heat=.86+.14*cos(phase+u*47.);
        vec3 blue=vec3(.18,.28,1.)*edge+vec3(.47,.65,1.1)*heat*jet;
        vec3 gold=vec3(1.,.22,.01)*edge+vec3(1.75,.86,.15)*jet;
        float blend=smoothstep(.24,.76,u+.37*burst+.13*twist);
        vec3 fire=mix(blue,gold,blend)+bloom*mix(vec3(.084,.053,.27),vec3(.42,.083,.005),blend);
        float energy=(9.*strength+7.5*burst)*ds;
        sum+=fire*energy;
        opacity+=edge*energy;
    }
    result=vec4(1.-exp(-sum),min(.85,1.-exp(-opacity)));
}
