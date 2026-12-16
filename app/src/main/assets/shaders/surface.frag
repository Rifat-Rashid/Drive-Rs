#version 300 es
precision highp float;
in vec2 tex;
in vec3 normal;
in vec3 ray;
in vec4 tint;
uniform sampler2D u_tex;
uniform int u_mode;
uniform int u_paint;
uniform vec3 u_base;
uniform vec3 u_inner;
uniform vec3 u_outer;
uniform vec4 u_finish;
vec3 linearRGB(vec3 c) {
    return mix(c/12.92,pow((c+.055)/1.055,vec3(2.4)),step(.04045,c));
}
vec3 displayRGB(vec3 c) {
    return mix(12.92*c,1.055*pow(max(c,vec3(0.)),vec3(1./2.4))-.055,step(.0031308,c));
}
uniform float u_brake;
uniform vec3 u_body;
uniform vec3 u_front;
out vec4 result;
void main() {
    vec4 sampleColor = texture(u_tex, tex);
    vec4 albedo = sampleColor * tint;
    if ((u_mode & 1) != 0 && albedo.a < 0.45) discard;
    vec3 n = normalize(normal);
    vec3 v = normalize(ray);
    vec3 sun = normalize(vec3(0.48,0.82,0.32));
    float direct = max(0., dot(n,sun));
    vec3 lit = albedo.rgb * (vec3(.47,.5,.56) + max(0.,n.y)*.14 + vec3(.50,.465,.41)*direct);
    bool painted = (u_mode & 4)!=0 && u_paint!=0;
    float gloss = 1.;
    if (painted) {
        vec3 base = linearRGB(sampleColor.rgb) * linearRGB(u_base);
        gloss = u_finish.x;
        if (u_paint == 2) {
            float t = pow(clamp(dot(n,v),0.,1.),4.);
            base = base * mix(linearRGB(u_outer),linearRGB(u_inner),t) + vec3(t*.2*u_finish.w);
            gloss = mix(u_finish.y,u_finish.x,t);
        }
        lit = displayRGB(base * (vec3(.47,.5,.56) + max(0.,n.y)*.14 + vec3(.50,.465,.41)*direct));
    }
    float alpha = 1.;
    if ((u_mode & 6) != 0) {
        float edge = pow(1. - clamp(dot(n,v),0.,1.), 3.);
        float vertical = smoothstep(-.15,.48, reflect(-v,n).y);
        vec3 sky = mix(vec3(.13,.16,.18), vec3(.64,.78,.90), vertical);
        float glint = pow(max(0.,dot(n,normalize(v+sun))),96.);
        if ((u_mode & 2) != 0) {
            lit = mix(vec3(.04,.065,.08), sky, .28+.47*edge);
            alpha = .78;
        } else {
            if (painted) sky *= mix(vec3(1.),u_base,u_finish.z);
            lit = mix(lit,sky,gloss*(.07+.32*edge));
        }
        lit += vec3(1.,.95,.78)*glint;
    }
    if ((u_mode & 8) != 0) lit += vec3(.78,.06,.02)*u_brake;
    if ((u_mode & 16) != 0) {
        vec3 offset = u_body - ray;
        float along = dot(offset.xz,u_front.xz);
        float across = dot(offset.xz,vec2(-u_front.z,u_front.x));
        float shade = smoothstep(.45,1.4,max(abs(across),abs(along)*.49));
        if (abs(offset.y)<1.2) lit *= .44+.56*shade;
    }
    float haze = smoothstep(76.,575.,length(ray));
    result = vec4(mix(lit,vec3(.77,.84,.89),haze),alpha);
}
