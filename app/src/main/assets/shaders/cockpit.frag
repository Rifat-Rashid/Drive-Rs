#version 300 es
precision highp float;
precision highp int;
uniform sampler2D u_face;
uniform vec2 u_engine;
uniform float u_light;
uniform vec2 u_sceneScale;
in vec3 tint,position,normal;
in vec2 uv;
flat in highp int kind;
out vec4 result;

// GTAO

float grain(vec2 p) {
    vec3 q=fract(p.xyx*vec3(.1031,.103,.0973));
    q+=dot(q,q.yzx+33.33);
    return fract((q.x+q.y)*q.z)-.5;
}

float stroke(float x,float width,float blur) {
    return 1.-smoothstep(width-blur,width+blur,abs(x));
}

// Anti-aliased graduations derived from the actual 256-degree needle sweep.
vec3 face(bool engine) {
    float r=length(uv);
    float blur=max(.003,fwidth(r)*.58);
    float angle=degrees(atan(uv.y,uv.x));
    float t=mod(218.-angle+24.,360.)-24.;
    float travel=t/256.;
    float stepCount=engine?10.:8.;
    float tick=travel*stepCount;
    float major=abs(fract(tick+.5)-.5)*4.468/stepCount;
    float minor=abs(fract(tick*5.+.5)-.5)*4.468/(stepCount*5.);
    float bars=stroke(major,.018,blur)*smoothstep(.767-blur,.767+blur,r);
    bars=max(bars,stroke(minor,.009,blur)*smoothstep(.855-blur,.855+blur,r));
    bars*=1.-smoothstep(.924-blur,.924+blur,r);
    float band=stroke(r-.949,.013,blur);
    float span=step(-2.,t)*step(t,258.);
    vec3 hot=vec3(1.,.19,.075);
    vec3 ink=mix(vec3(.88,.95,1.),hot,engine?step(u_engine.y,travel):0.);
    vec3 c=mix(vec3(.091,.122,.161),vec3(.014,.021,.034),r);
    c+=vec3(.036,.045,.055)*smoothstep(.05,.71,uv.y);
    c+=stroke(r-.49,.006,blur)*vec3(.077,.083,.11);
    c+=span*(band*(engine?mix(tint,hot,step(u_engine.y,travel)):tint)
                +bars*ink);
    if (engine && travel>u_engine.y && travel<1.) {
        c+=hot*.31*stroke(r-.84,.056,blur);
    }
    return c;
}

vec3 rim(vec3 col,float noise) {
    float a=uv.x, b=uv.y;
    float x=a*176.;
    float lateral=abs(sin(a));
    float inside=stroke(b-2.26,.108,.04);
    float seam=stroke(fract(x/5.5+.62*(b-2.26))-.5,.247,.076)*inside;
    float band=stroke(a-1.570796,.038,.004);
    col=mix(col,vec3(.092,.106,.119),step(lateral,.59));
    if (lateral<.59) {
        vec2 tile=vec2(x/5.,b*3.75);
        tile.x+=.5*mod(floor(tile.y),2.);
        col*=1.-.58*stroke(length(fract(tile)-.5),.19,.09);
    }
    col*=1.-.45*stroke(lateral-.59,.006,.004);
    col*=1.-.37*inside;
    col=mix(col,tint,max(.84*seam,band));
    return col+noise*.049;
}

void main() {
    if (kind==5) {
        float d=texture(u_face,uv).a;
        float ink=clamp((d-.467)/max(.012,length(vec2(dFdx(d),dFdy(d))))+.5,0.,1.);
        if (ink<.01) discard;
        result=vec4(tint,ink);
        return;
    }
    if (kind==6 || kind==7) {
        result=vec4(face(kind==6),1.);
        return;
    }
    if (kind==8) {
        float threshold=.55+.05*round(4.+position.x/7.);
        float live=step(threshold,u_engine.x/max(.01,u_engine.y));
        result=vec4(tint*(.12+.88*live)*(1.-.3*dot(uv,uv)),1.);
        return;
    }
    if (kind==4) {
        result=vec4(tint,1.);
        return;
    }
    if (kind==11 && fract(uv.x/6.)>.63) discard;
    vec3 n=normalize(normal);
    vec3 v=normalize(-position);
    vec3 r=reflect(-v,n);
    float noise=grain(gl_FragCoord.xy);
    float edge=1.-max(0.,dot(n,v));
    float up=clamp(n.y*.5+.5,0.,1.);
    float key=max(0.,dot(n,vec3(-.48,.78,.4)));
    float roof=smoothstep(.14,.55,r.y);
    vec3 col=tint;
    if (kind==9) col=rim(vec3(.153,.157,.177),noise);
    if (kind==0 || kind==10) col+=noise*.046;
    if (kind==2) {
        vec2 q=vec2(uv.x+uv.y,uv.x-uv.y)/5.;
        float weave=mod(floor(q.x)+floor(q.y),2.);
        float thread=mix(fract(q.x),fract(q.y),weave);
        col*=.61+.25*weave+.44*sin(3.14159*thread);
    }
    vec3 sky=vec3(.76,.86,1.);
    float spec=pow(max(0.,dot(r,vec3(-.48,.78,.4))),18.);
    vec3 lit=col*(mix(.37,.94,up)+.42*key)+sky*(.052*roof+.091*spec+.10*edge*edge);
    if (kind==3) {
        // Curved satin alloy catches the windshield and the thin dark roof edge.
        float skyline=smoothstep(-.18,.12,r.y+.12*r.x);
        float strip=stroke(r.y-.26-.12*r.x,.13,.045);
        lit=col*(.19+.54*skyline+.27*key+.37*strip+.055*noise)+sky*(.25*edge+.24*spec);
    }
    if (kind==1) lit=col*(.52+.4*up+.21*key);
    // Ambient occlusion under the instrument eyebrow, at the windshield,
    // and where the A pillars meet the pad. Use cabin-space distances.
    if (position.z< -754. && kind!=10) {
        float x=abs(position.x);
        float edgeFade=1.-smoothstep(350.,1230.,x);
        float well=1.-smoothstep(158.,334.,x);
        float groove=stroke(position.y-48.*x*x/2250000.+363.,7.,13.);
        float ledge=smoothstep(-1040.,-940.,position.z);
        float shade=mix(.47,1.,edgeFade)*mix(.36,1.,ledge)*(1.-.65*well)*(1.-.38*groove);
        lit*=mix(1.,shade,smoothstep(754.,823.,-position.z));
    }
    if (kind==10) lit*=mix(.25,1.,smoothstep(-193.,82.,position.y));
    // The cabin mesh uses millimetres. Gauge faces, text and LEDs have
    // already returned and are never shaded by surrounding geometry.
    lit*=1.-.23*occlusion(gl_FragCoord.xy*u_sceneScale,-.001*position.z);
    float daylight=.18+.82*sqrt(u_light);
    lit*=mix(vec3(.68,.79,1.),vec3(1.),daylight)*daylight;
    // Dials cast a faint blue pool over the rim at night.
    float instrument=max(0.,1.-length((position.xy-vec2(0.,-243.))/vec2(257.,150.)));
    lit+=vec3(.031,.059,.085)*instrument*(1.-u_light);
    result=vec4(lit,1.);
}
