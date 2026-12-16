#version 300 es
precision highp float;
in vec2 tex;
in vec3 normal;
in vec3 ray;
in vec4 tint;
uniform sampler2D u_tex, u_floor;
uniform highp samplerCube u_environment;
uniform vec3 u_eye;
uniform vec2 u_origin;
uniform vec4 u_scale;
uniform sampler2D u_weights, u_ground0, u_ground1, u_ground2, u_ground3;
uniform bool u_garage, u_room;
uniform sampler2D u_grid;
uniform vec4 u_gridSpec;
uniform vec3 u_roomSun, u_roomTint, u_spot, u_spotDir;
uniform vec4 u_roomPower, u_roomFog;
uniform vec3 u_roof, u_wall, u_floorLight;
uniform float u_ambient, u_reflect;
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
vec3 terrain(vec2 world) {
    vec2 uv = (world-u_origin)*.001 + vec2(0.,1.);
    vec4 w = texture(u_weights, (uv*511.+.5)/512.);
    // Stable top pair after bilinear mask filtering. Later channels win ties.
    int a = w.g>=w.r ? 1 : 0;
    int b = 1-a;
    for (int i=2; i<4; i++) {
        if (w[i]>=w[a]) { b=a; a=i; }
        else if (w[i]>=w[b]) b=i;
    }
    vec4 pair = vec4(0.);
    pair[a] = w[a];
    pair[b] = w[b];
    pair /= max(w[a]+w[b],.001);
    return texture(u_ground0,world*u_scale.x).rgb * pair.x
         + texture(u_ground1,world*u_scale.y).rgb * pair.y
         + texture(u_ground2,world*u_scale.z).rgb * pair.z
         + texture(u_ground3,world*u_scale.w).rgb * pair.w;
}

vec3 gridLight(vec3 point, vec3 n, vec3 v, out vec3 spec) {
    // Four surrounding fixtures, with the grid in the scene's positive-Z frame.
    vec2 size = vec2(textureSize(u_grid,0));
    vec2 at = point.xz * vec2(1.,-1.)/u_gridSpec.x + size*.5;
    vec2 cell = floor(at);
    vec3 diffuse = vec3(0.);
    spec = vec3(0.);
    for (int i=0;i<4;i++) {
        vec2 index = cell + vec2(i%2,i/2);
        if (any(lessThan(index,vec2(0.))) || any(greaterThanEqual(index,size))) continue;
        vec2 dxz = (index-at) * vec2(1.,-1.) * u_gridSpec.x;
        vec3 delta = vec3(dxz.x,u_gridSpec.y-point.y,dxz.y);
        float d2 = max(.0001,dot(delta,delta));
        vec3 L = delta*inversesqrt(d2);
        float falloff = max(0.,1.-d2/(u_gridSpec.z*u_gridSpec.z));
        vec4 source = texelFetch(u_grid,ivec2(index),0);
        vec3 energy = linearRGB(source.rgb) * (source.a*u_gridSpec.w*falloff*falloff/d2);
        float facing = max(0.,dot(n,L));
        float cosine = max(0.,dot(n,normalize(v+L)));
        diffuse += facing*energy;
        spec += energy*pow(cosine,96.);
    }
    return diffuse;
}

void main() {
    if ((u_mode & 128)!=0) {
        result = texture(u_tex,vec2(tex.x,.5+(.5-tex.y)/.502552));
        return;
    }
    if ((u_mode & 512)!=0) {
        result = vec4(texture(u_tex,tex).rgb*u_roomFog.z*u_roomFog.w*2.,1.);
        return;
    }
    bool ground = (u_mode & 32)!=0;
    vec4 sampleColor = ground ? vec4(terrain((u_eye-ray).xz),1.) : texture(u_tex,tex);
    vec4 albedo = ground ? sampleColor : sampleColor * tint;
    if ((u_mode & 1) != 0 && albedo.a < 0.45) discard;
    vec3 n = normalize(normal);
    bool slab = (u_mode & 256)!=0;
    bool floorSurface = (u_mode & 64)!=0 || slab;
    vec4 wet;
    if (floorSurface) {
        wet = texture(u_floor,tex);
        vec2 xy = wet.rg*2.-1.;
        vec3 dpdx = -dFdx(ray), dpdy = -dFdy(ray);
        vec2 dtx = dFdx(tex), dty = dFdy(tex);
        vec3 axisX = cross(dpdy,n), axisY = cross(n,dpdx);
        vec3 tangent = normalize(axisX*dtx.x+axisY*dty.x);
        vec3 bitangent = normalize(axisX*dtx.y+axisY*dty.y);
        n = normalize(n*sqrt(max(0.,1.-dot(xy,xy))) + tangent*xy.x + bitangent*xy.y);
    }
    vec3 v = normalize(ray);
    vec3 sun = u_room ? u_roomSun : normalize(vec3(0.,.9135,-.4067));
    float direct = max(0.,dot(n,sun));
    vec3 ambient = mix(vec3(.114,.125,.133),n.y>0. ? vec3(.212,.227,.259) : vec3(.047,.043,.035),abs(n.y));
    vec3 light = ambient * .77 + vec3(.764706) * 1.23 * direct;
    vec3 localSpecular=vec3(0.);
    if (u_garage) {
        // Inside the hangar, the roof occludes the directional light.
        vec3 irradiance = mix(u_wall, n.y>0. ? u_roof : u_floorLight, abs(n.y));
        light = linearRGB(irradiance) * u_ambient;
        if (u_room) {
            vec3 toSpot = u_spot - (u_eye-ray);
            float d = max(.001,length(toSpot));
            vec3 L = toSpot/d;
            float cone = smoothstep(u_roomPower.z,1.,dot(-L,u_spotDir));
            float range = clamp(1.-d*d/(u_roomPower.w*u_roomPower.w),0.,1.);
            float spot = cone*range*max(0.,dot(n,L));
            light += u_roomTint*(u_roomPower.x*direct+u_roomPower.y*spot);
            light += gridLight(u_eye-ray,n,v,localSpecular);
            if (slab && n.y<0.) light = gridLight(u_eye-ray,n,v,localSpecular);
        }
    }
    vec3 lit = displayRGB(linearRGB(albedo.rgb) * light);
    vec3 diffuse = linearRGB(albedo.rgb);
    bool painted = (u_mode & 4)!=0 && u_paint!=0;
    float gloss = floorSurface ? wet.a : 1.;
    if (painted) {
        vec3 base = linearRGB(sampleColor.rgb) * linearRGB(u_base);
        gloss = u_finish.x;
        if (u_paint == 2) {
            float t = pow(clamp(dot(n,v),0.,1.),4.);
            base = base * mix(linearRGB(u_outer),linearRGB(u_inner),t) + vec3(t*.2*u_finish.w);
            gloss = mix(u_finish.y,u_finish.x,t);
        }
        diffuse = base;
        lit = displayRGB(base * light);
    }
    float alpha = 1.;
    if ((u_mode & 6) != 0 || floorSurface) {
        float edge = pow(1.-clamp(dot(n,v),0.,1.),4.);
        float roughness = 1.-gloss;
        float lod = roughness * (1.7-.7*roughness)*6.;
        vec3 env = textureLod(u_environment,reflect(-v,n),lod).rgb * (u_garage ? u_reflect : .787);
        if ((u_mode & 2) != 0) {
            lit = mix(vec3(.04,.065,.08),displayRGB(env),.28+.47*edge);
            alpha = u_garage ? ((u_mode & 16)!=0 ? .27843 : tint.a) : .78;
        } else {
            float metal = painted ? u_finish.z : floorSurface ? wet.b : 0.;
            float k = .96 * (1.-metal);
            vec3 f0 = mix(vec3(.04),diffuse,metal);
            float grazing = clamp(1.+gloss-k,0.,1.);
            vec3 indirect = env * mix(f0,vec3(grazing),edge);
            float glint = u_garage ? 0. : pow(max(0.,dot(n,normalize(v+sun))),96.);
            lit = displayRGB(diffuse*light*k + indirect + f0*glint + localSpecular);
        }
    }
    if ((u_mode & 8) != 0) lit += vec3(.78,.06,.02)*u_brake;
    if ((u_mode & 16) != 0) {
        vec3 offset = u_body - ray;
        float along = dot(offset.xz,u_front.xz);
        float across = dot(offset.xz,vec2(-u_front.z,u_front.x));
        float shade = smoothstep(.45,1.4,max(abs(across),abs(along)*.49));
        if (abs(offset.y)<1.2) lit *= .44+.56*shade;
    }
    float haze = u_garage ? clamp((length(ray)-96.)/288.,0.,1.) : smoothstep(76.,575.,length(ray));
    if (u_room) {
        if (slab) {
            vec3 reflected = reflect(-v,n);
            vec3 point = u_eye-ray;
            float hit = (u_gridSpec.y-point.y)/reflected.y;
            if (hit>0.) {
                vec2 extent = vec2(textureSize(u_grid,0));
                vec2 grid = (point.xz+reflected.xz*hit)*vec2(1.,-1.)/u_gridSpec.x+extent*.5;
                vec2 slot = floor(grid+.5);
                if (all(greaterThanEqual(slot,vec2(0.))) && all(lessThan(slot,extent))) {
                    vec4 bulb = texelFetch(u_grid,ivec2(slot),0);
                    float dist = length(grid-slot)*u_gridSpec.x;
                    lit += bulb.rgb*bulb.a * wet.a * (1.-smoothstep(0.,.5,dist));
                }
            }
        }
        float fog = clamp((length(ray)-u_roomFog.x)/(u_roomFog.y-u_roomFog.x),0.,1.);
        result = vec4(lit*(1.-fog),alpha);
        return;
    }
    result = vec4(mix(lit,u_garage ? vec3(.5) : vec3(.77,.84,.89),haze),alpha);
}
