#version 300 es
precision mediump float;
in highp vec2 flake;
flat in highp vec4 tint;
flat in highp float aggregate;
out vec4 result;

void main() {
    // Rounded crystals with a softly faceted rim only on nearby, slow flakes.
    vec2 p=abs(flake);
    float radius=mix(length(p),max(p.y,dot(p,vec2(.866025,.5))),aggregate);
    float core=1.-smoothstep(.16,.91,radius);
    float halo=1.-smoothstep(.0,1.,radius);
    result=vec4(tint.rgb,tint.a*(.72*core+.28*halo));
}
