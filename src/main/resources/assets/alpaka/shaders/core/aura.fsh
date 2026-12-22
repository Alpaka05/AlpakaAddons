#version 330
#extension GL_ARB_separate_shader_objects : require

// A copy of globals.glsl, as in starlight.fsh; only GameTime is read, to move the clouds.
layout(std140) uniform Globals {
    ivec3 CameraBlockPos;
    float GlintAlpha;
    vec3 CameraOffset;
    float GameTime;
    vec2 ScreenSize;
    int MenuBlurRadius;
    int UseRgss;
};

// With "Improved Transparency" on, the aura is drawn in vanilla's three OIT stages (see AuraFeature);
// each stage's define picks what main() writes. The two alpha-only stages declare their own outputs.
#include <minecraft:oit.glsl>

layout(location = 0) in vec2 texCoord;
layout(location = 1) in vec4 vertexColor;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

// Every piece of the aura is a quad of soft light; the shape of that light is worked out here, so no
// texture is needed and the glow stays smooth however close the camera comes.
//
//   u in 0..1 - a round glow: a hot core inside a wide halo. Ribbons and rings hold u at 0.5, which
//               leaves only the falloff across their width.
//   u in 2..3 - a four-pointed sparkle, the same glow with two thin rays crossing it.
//   u from 4  - a puff of cloud: not light but matter. The whole part of u above 4 picks the puff's
//               own pattern (u = 4 + 2 * seed + 0..1), so no two puffs look alike.
//   u below 0 - a glyph of digital rain, its strokes picked by the glyph's number
//               (u = -2 - 2 * glyph + 0..1).
//
// Blended premultiplied: the color is light added to the scene, and a little alpha darkens what is
// behind the glow, so it keeps its contrast against a bright sky instead of washing out.
float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float valueNoise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1.0, 0.0)), u.x),
               mix(hash12(i + vec2(0.0, 1.0)), hash12(i + vec2(1.0, 1.0)), u.x), u.y);
}

float fbm2(vec2 p) {
    float value = 0.0;
    float amplitude = 0.5;
    for (int i = 0; i < 4; i++) {
        value += amplitude * valueNoise2(p);
        p = p * 2.03 + vec2(5.3, 1.7);
        amplitude *= 0.5;
    }
    return value;
}

// A puff of storm cloud. Its outline is a circle pushed in and out by drifting noise, so the edge
// billows instead of being a clean disc, and its inside is shaded as if it were a ball lit from
// above: bright, lumpy tops, a dark belly, and thin edges glowing a little where light gets through.
vec4 cloud() {
    float seed = floor(texCoord.x);
    vec2 q = vec2(fract(texCoord.x), texCoord.y) * 2.0 - 1.0;
    float r2 = dot(q, q);
    if (r2 >= 1.0) {
        discard;
    }
    // GameTime runs from 0 to 1 over a Minecraft day of 20 minutes and then starts over. The noise
    // drifts round a circle once in that time rather than along a line, so it is back where it
    // started when GameTime wraps and the clouds never jump. The radii keep the old straight drift's
    // speed (0.058 and 0.081 noise units a second).
    float turn = GameTime * 6.2831853;
    vec2 offset = vec2(seed * 7.13, seed * 3.71);
    float edge = fbm2(q * 1.7 + offset + 11.1 * vec2(cos(turn), sin(turn)));
    float shape = r2 + (edge - 0.5) * 0.95;
    float density = 1.0 - smoothstep(0.42, 0.98, shape);
    if (density <= 0.002) {
        discard;
    }
    float bulge = sqrt(max(0.0, 1.0 - r2));
    vec3 normal = normalize(vec3(q.x, q.y, bulge));
    float light = dot(normal, normalize(vec3(0.25, 0.85, 0.45))) * 0.5 + 0.5;
    float detail = fbm2(q * 4.3 + offset * 1.3 + 15.4 * vec2(-sin(turn + 1.0), cos(turn + 1.0)));
    float shade = 0.5 + 0.6 * light + 0.35 * (detail - 0.5);
    vec3 color = vertexColor.rgb * shade + vec3(0.1) * (1.0 - density) * light;
    float alpha = density * vertexColor.a;
    return vec4(color * alpha, alpha);
}

// The strokes a glyph is made of, as line segments (x0, y0, x1, y1) in a box from -1 to 1: the
// outline and middle of a seven-segment digit, a centre stem and three slants. Each glyph switches on
// its own mix of them, which reads as an alphabet of its own rather than as letters or digits.
const vec4 STROKES[12] = vec4[12](
    vec4(-0.8, 0.9, 0.8, 0.9),
    vec4(-0.8, 0.0, 0.8, 0.0),
    vec4(-0.8, -0.9, 0.8, -0.9),
    vec4(-0.8, 0.9, -0.8, 0.0),
    vec4(-0.8, 0.0, -0.8, -0.9),
    vec4(0.8, 0.9, 0.8, 0.0),
    vec4(0.8, 0.0, 0.8, -0.9),
    vec4(0.0, 0.9, 0.0, 0.0),
    vec4(0.0, 0.0, 0.0, -0.9),
    vec4(0.8, 0.9, -0.6, -0.9),
    vec4(0.0, 0.0, 0.8, -0.9),
    vec4(-0.6, 0.5, -0.1, 0.3)
);

float strokeDistance(vec2 p, vec4 s) {
    vec2 a = s.xy;
    vec2 ba = s.zw - a;
    float h = clamp(dot(p - a, ba) / dot(ba, ba), 0.0, 1.0);
    return length(p - a - ba * h);
}

// A glyph of digital rain: sharp strokes in a soft glow that fades out before the quad's edge.
// The glyph's number is read through floor(u / 2), which stays the same over the whole quad
// (u runs from -2 - 2n to -1 - 2n), so no column of pixels at its edge picks up a neighbour's strokes.
vec4 glyph() {
    float cell = floor(texCoord.x * 0.5);
    float seed = -1.0 - cell;
    vec2 local = vec2(texCoord.x - 2.0 * cell, texCoord.y);
    vec2 p = (local - 0.5) * 2.6;
    float d = 10.0;
    for (int i = 0; i < 12; i++) {
        bool on = hash12(vec2(seed * 1.37 + 3.1, float(i) * 7.7)) < 0.36 || i == int(mod(seed * 5.0, 12.0));
        if (on) {
            d = min(d, strokeDistance(p, STROKES[i]));
        }
    }
    vec2 fromCenter = abs(local - 0.5) * 2.0;
    float fade = 1.0 - smoothstep(0.65, 1.0, max(fromCenter.x, fromCenter.y));
    float line = exp(-d * d * 70.0);
    float halo = exp(-d * d * 5.0) * 0.5 * fade;
    float glow = line + halo;
    if (glow * fade < 0.003) {
        discard;
    }
    float strength = vertexColor.a;
    vec3 color = vertexColor.rgb * glow * 1.4 + vec3(line * 0.08);
    return vec4(color * strength, min(glow * strength * 0.55, 1.0));
}

vec4 auraColor() {
    if (texCoord.x > 3.5) {
        return cloud();
    }
    if (texCoord.x < -0.5) {
        return glyph();
    }
    bool sparkle = texCoord.x > 1.5;
    vec2 p = vec2(sparkle ? texCoord.x - 2.0 : texCoord.x, texCoord.y) * 2.0 - 1.0;
    float d2 = dot(p, p);
    if (d2 >= 1.0) {
        discard;
    }
    float edge = 1.0 - d2;
    float core = exp(-d2 * 22.0);
    float halo = exp(-d2 * 4.0) * edge * edge;
    float glow = core * 0.8 + halo * 0.7;
    if (sparkle) {
        float rays = exp(-abs(p.x) * 26.0) + exp(-abs(p.y) * 26.0);
        glow += rays * edge * edge * 0.8;
    }
    float strength = vertexColor.a;
    // The very center runs a little towards white, the way a bright light overexposes; kept slight,
    // or thin lights all read as white and lose their color.
    vec3 color = vertexColor.rgb * glow * 1.25 + vec3(core * 0.25);
    return vec4(color * strength, min(glow * strength * 0.4, 1.0));
}

void main() {
    vec4 color = auraColor();
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #elif defined(OIT_ACCUMULATE)
    // vanilla's sampleColorForAccumulation() takes a straight color and multiplies it by its alpha;
    // the aura's is premultiplied (light with little alpha), so the same is done here without that
    // multiplication.
    #ifdef RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE
    gl_FragDepth = gl_FragCoord.z;
    #endif
    fragColor = color * sampleTransmittance(ivec2(gl_FragCoord.xy), normalizeDepth(gl_FragCoord.z), 1.0 - color.a);
    #else
    fragColor = color;
    #endif
}
