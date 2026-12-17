#version 300 es
precision highp float;
precision highp int;
in vec2 uv;
uniform highp sampler2D u_scene, u_depth, u_history;
uniform mat4 u_projection, u_previous, u_previousCar;
uniform vec2 u_texel;
uniform bool u_valid;
out vec4 result;

float eyeDepth(float depth) {
    return u_projection[3].z/(2.*depth-1.+u_projection[2].z);
}

// REFLECTIONS
// GTAO

// Bound the incoming history by the five-sample cross around this pixel.
// Clipping along the vector from the box center keeps hues on the same line.
vec3 clipHistory(vec3 history,vec3 current,float shade) {
    vec3 a = textureLodOffset(u_scene,uv,0.,ivec2(-1,0)).rgb*shade;
    vec3 b = textureLodOffset(u_scene,uv,0.,ivec2( 1,0)).rgb*shade;
    vec3 c = textureLodOffset(u_scene,uv,0.,ivec2(0,-1)).rgb*shade;
    vec3 d = textureLodOffset(u_scene,uv,0.,ivec2(0, 1)).rgb*shade;
    vec3 low = min(current,min(min(a,b),min(c,d)));
    vec3 high = max(current,max(max(a,b),max(c,d)));
    vec3 mid = .5*(low+high);
    vec3 extent = .5*(high-low)+.002;
    vec3 delta = history-mid;
    vec3 units = abs(delta)/extent;
    return mid+delta/max(1.,max(max(units.x,units.y),units.z));
}

// Keep a relative depth test in the spare byte of each history pixel.
// Reserve 1 for pixels with no motion record (sky, traffic, loose props).
float depthKey(float z) { return min(.98,log2(1.+z)/12.); }

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 scene = texelFetch(u_scene,pixel,0);
    bool player = scene.a>.65;
    result = vec4(scene.rgb,1.);
    float depth = texelFetch(u_depth,pixel,0).r;
    if (depth>=1.) return;

    float z = eyeDepth(depth);
    // The scene is already tone-mapped. Limit attenuation, especially on
    // highlights. Apply it to the receiver before adding screen reflections.
    float shade = 1.;
    if (z<48.) {
        float peak = max(scene.r,max(scene.g,scene.b));
        shade -= occlusion(gl_FragCoord.xy,z)*(.29-.19*smoothstep(.60,.98,peak));
        result.rgb *= shade;
    }
    if (!player && scene.a>.35) return;
    vec2 focal = vec2(u_projection[0].x,u_projection[1].y);
    vec3 position = vec3((2.*uv-1.)/focal,-1.)*z;
    float strength = 4.*(scene.a-(player ? .75 : 0.));
    if (strength>.08 && z<64.) {
        // Trace at the actual jittered sample location in this frame.
        vec3 samplePosition = position;
        samplePosition.xy += z*u_projection[2].xy/focal;
        vec4 hit = traceReflection(uv,samplePosition,player,depth);
        float weight = (player ? .30 : .42)*hit.a*strength;
        result.rgb = mix(result.rgb,hit.rgb,weight);
    }
    result.a = depthKey(z);
    if (!u_valid) return;

    // History is in stable pixel coordinates. Remove jitter from the velocity
    // on both ends, including when the camera is locked to a moving chassis.
    vec4 last = (player ? u_previousCar : u_previous)*vec4(position,1.);
    if (last.w<=0. || abs(last.z)>last.w) return;
    vec2 oldUV = .5+.5*last.xy/last.w;
    if (any(lessThan(min(oldUV,1.-oldUV),.5*u_texel))) return;
    vec4 history = textureLod(u_history,oldUV,0.);
    float mismatch = abs(history.a-depthKey(last.w));
    if (mismatch>=.006) return;

    // The box includes the current result plus a .002 margin on every side.
    // Samples inside that margin cannot clip. Avoid four reads in stable areas.
    vec3 clipped = history.rgb;
    if (any(greaterThan(abs(history.rgb-result.rgb),vec3(.002))))
        clipped = clipHistory(history.rgb,result.rgb,shade);
    float motion = length((oldUV-uv)/u_texel);
    float weight = mix(player ? .78 : .87,.29,smoothstep(.45,15.,motion));
    weight *= 1.-smoothstep(.0025,.006,mismatch);
    // Reduce trails from vegetation, moving specular highlights and lamps.
    float change = abs(dot(clipped-result.rgb,vec3(.25,.5,.25)));
    weight *= 1.-.65*smoothstep(.12,.48,change);
    result.rgb = mix(result.rgb,clipped,weight);
}
