#version 330
#extension GL_ARB_separate_shader_objects : require

// Enchant Glow: the glow, the outline and the runes around the first-person held item, drawn over
// the frame with premultiplied alpha. The outline covers what is behind it; the glow mostly adds
// light, the runes only do. See HandItemGlowRenderer for the passes before this one.

uniform sampler2D MaskSampler;   // 1 on the item, ½ on its outline (HandItemGlowFeature.outlineCopies)
uniform sampler2D GlowSampler;   // the mask blurred by the glow's size, half the frame's size
uniform sampler2D FarSampler;    // the mask blurred wide, a sixteenth of the frame's size
uniform sampler2D RuneSampler;   // the enchanting table's alphabet (ascii_sga.png)

layout(std140) uniform ItemGlowConfig {
    vec4 OutlineColor;   // rgb; a: opacity
    vec4 GlowColor;      // rgb; a: strength, with the pulse
    vec4 RuneColor;      // rgb; a: opacity
    vec4 OutlineChroma;  // x: on, y: how far the rainbow moved (0..1), z: pixels per rainbow, w: saturation
    vec4 GlowChroma;
    vec4 RuneChroma;
    vec4 Shape;          // x: outline on, y: widest slit in the outline that is closed (px), z: inner glow, w: time (s)
    vec4 Runes;          // x: amount (0 = off), y: pixels per glyph texel, z: speed
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const float PI = 3.14159265;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 hsv2rgb(float h, float s, float v) {
    vec3 k = clamp(abs(fract(h + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
    return v * mix(vec3(1.0), k, s);
}

bool outlined(ivec2 p, ivec2 size) {
    return texelFetch(MaskSampler, clamp(p, ivec2(0), size - 1), 0).r >= 0.25;
}

// Whether p lies in a narrow slit of the outline: the outline or the item within reach on both
// sides of it in at least two of four directions. A slit, however it runs, is crossed that way in
// two directions at least; the inside of a corner only along its diagonal, so corners stay square.
bool gapBetween(ivec2 p, ivec2 size, int reach) {
    const ivec2 dirs[4] = ivec2[4](ivec2(1, 0), ivec2(0, 1), ivec2(1, 1), ivec2(1, -1));
    int across = 0;
    for (int d = 0; d < 4; d++) {
        bool ahead = false;
        bool behind = false;
        for (int k = 1; k <= reach; k++) {
            ahead = ahead || outlined(p + dirs[d] * k, size);
            behind = behind || outlined(p - dirs[d] * k, size);
        }
        if (ahead && behind) across++;
    }
    return across >= 2;
}

// A color option's color here: its own, or its rainbow running across the screen.
vec3 tint(vec3 color, vec4 chroma, vec2 p) {
    if (chroma.x < 0.5) return color;
    return hsv2rgb(fract((p.x + p.y) / chroma.z - chroma.y), chroma.w, 1.0);
}

// The runes: a grid of cells drifting upward, some holding a glyph that fades in and out. A glyph
// only shows where the item is near and not on the item itself.
vec4 runes(vec2 p, vec2 size) {
    float amount = Runes.x;
    float texel = Runes.y;
    float glyph = 8.0 * texel;
    float cell = 2.0 * glyph;
    float t = Shape.w;
    float rise = t * Runes.z * cell * 0.35;

    vec2 q = p - vec2(0.0, rise);
    vec2 id = floor(q / cell);
    if (hash12(id + 0.17) > amount * 0.45) return vec4(0.0);
    vec2 origin = floor(vec2(hash12(id + 3.7), hash12(id + 9.1)) * (cell - glyph));
    vec2 g = q - id * cell - origin;
    if (g.x < 0.0 || g.y < 0.0 || g.x >= glyph || g.y >= glyph) return vec4(0.0);

    vec2 center = (id * cell + origin + glyph * 0.5 + vec2(0.0, rise)) / size;
    float near = texture(FarSampler, center).r;
    float onItem = texture(GlowSampler, center).r;
    float show = smoothstep(0.004, 0.03, near) * (1.0 - smoothstep(0.2, 0.4, onItem));
    if (show <= 0.0) return vec4(0.0);

    float life = fract(t * Runes.z * 0.3 + hash12(id + 5.3));
    float fade = pow(sin(life * PI), 1.5);

    // Lowercase a..z: characters 97..122, 16 to a row of 8x8 cells. Rows count from the image's top.
    int c = 97 + int(hash12(id + 7.9) * 25.999);
    vec2 cellOrigin = vec2(float(c % 16), float(c / 16)) * 8.0;
    vec2 tx = floor(g / texel);
    vec2 uv = (cellOrigin + vec2(tx.x, 7.0 - tx.y) + 0.5) / vec2(textureSize(RuneSampler, 0));
    float a = texture(RuneSampler, uv).a * show * fade * RuneColor.a;
    return vec4(tint(RuneColor.rgb, RuneChroma, p), a);
}

void main() {
    vec2 size = vec2(textureSize(MaskSampler, 0));
    vec2 p = texCoord * size;
    float far = texture(FarSampler, texCoord).r;
    float m = texture(MaskSampler, texCoord).r;
    if (far <= 0.0 && m < 0.25) discard;

    float g = texture(GlowSampler, texCoord).r;
    if (m >= 0.75) {
        // On the item: the inner glow, light along its edges.
        float edge = 1.0 - clamp((g - 0.5) * 2.0, 0.0, 1.0);
        fragColor = vec4(tint(GlowColor.rgb, GlowChroma, p) * edge * Shape.z * GlowColor.a, 0.0);
        return;
    }

    // The glow adds light, and covers a little of what is behind it so its color still shows on
    // a bright background, where light alone would only turn white.
    float glow = pow(clamp(g * 2.0, 0.0, 1.0), 1.4) * GlowColor.a;
    vec3 rgb = tint(GlowColor.rgb, GlowChroma, p) * glow;
    float alpha = clamp(glow * 0.45, 0.0, 0.6);
    if (Shape.x > 0.0) {
        // The outline is drawn into the mask already; this only smooths its edge over the
        // neighboring pixels, as a tent of 3x3, so it doesn't stair-step against the world.
        ivec2 isize = textureSize(MaskSampler, 0);
        ivec2 ip = ivec2(p);
        float cover = 0.0;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                ivec2 s = clamp(ip + ivec2(dx, dy), ivec2(0), isize - 1);
                float w = (dx == 0 ? 2.0 : 1.0) * (dy == 0 ? 2.0 : 1.0);
                cover += texelFetch(MaskSampler, s, 0).r >= 0.25 ? w : 0.0;
            }
        }
        cover = cover / 16.0;
        // Where the item has a gap one of its pixels wide, the outline's two sides meet there, but
        // may leave a hairline between them; close slits that narrow, so the outline stays one band.
        if (cover < 1.0 && gapBetween(ip, isize, int(Shape.y))) cover = 1.0;
        float outline = cover * OutlineColor.a;
        rgb = tint(OutlineColor.rgb, OutlineChroma, p) * outline + rgb * (1.0 - outline);
        alpha = outline + alpha * (1.0 - outline);
    }

    if (Runes.x > 0.0) {
        vec4 rune = runes(p, size);
        rgb += rune.rgb * rune.a;
    }
    fragColor = vec4(rgb, alpha);
}
