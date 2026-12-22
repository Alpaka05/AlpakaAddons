#version 330
#extension GL_ARB_separate_shader_objects : require

// Enchant Glow: the glow, the outline and the runes around the first-person held item, drawn over
// the frame with premultiplied alpha. The outline covers what is behind it; the glow mostly adds
// light, the runes only do. See HandItemGlowRenderer for the passes before this one.

uniform sampler2D MaskSampler;   // red: the item and its outline, green: the item alone (HandItemGlowFeature)
uniform sampler2D GlowSampler;   // the mask's bloom, about ½ along its edge, half the frame's size
uniform sampler2D RuneSampler;   // the enchanting table's alphabet (ascii_sga.png)

layout(std140) uniform ItemGlowConfig {
    vec4 OutlineColor;   // rgb; a: opacity
    vec4 GlowColor;      // rgb; a: strength, with the pulse
    vec4 RuneColor;      // rgb; a: opacity
    vec4 OutlineChroma;  // x: on, y: how far the rainbow moved (0..1), z: pixels per rainbow, w: saturation
    vec4 GlowChroma;
    vec4 RuneChroma;
    vec4 Shape;          // x: outline on, y: widest gap in the outline that is joined (px), z: inner glow, w: time (s)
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

bool body(ivec2 p, ivec2 size) {
    return texelFetch(MaskSampler, clamp(p, ivec2(0), size - 1), 0).r >= 0.5;
}

// How wide the gap in the outline is that p lies in, along one direction; far more than the widest
// looked for if there is none.
int gapAlong(ivec2 p, ivec2 dir, ivec2 size, int widest) {
    int ahead = 1000;
    int behind = 1000;
    for (int k = widest; k >= 1; k--) {
        if (body(p + dir * k, size)) ahead = k;
        if (body(p - dir * k, size)) behind = k;
    }
    return ahead + behind - 1;
}

bool hairline(ivec2 p, ivec2 size, int widest) {
    return min(gapAlong(p, ivec2(1, 0), size, widest), gapAlong(p, ivec2(0, 1), size, widest)) <= widest;
}

// A color option's color here: its own, or its rainbow running across the screen.
vec3 tint(vec3 color, vec4 chroma, vec2 p) {
    if (chroma.x < 0.5) return color;
    return hsv2rgb(fract((p.x + p.y) / chroma.z - chroma.y), chroma.w, 1.0);
}

// The runes: a grid of cells drifting upward, some holding a glyph that fades in and out. A glyph
// only shows where the item is near, and behind the item and its outline.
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
    float near = texture(GlowSampler, center).r;
    float show = smoothstep(0.03, 0.10, near) * (1.0 - smoothstep(0.40, 0.50, near));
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
    float g = texture(GlowSampler, texCoord).r;
    vec2 m = texture(MaskSampler, texCoord).rg;
    if (g < 0.002 && m.r < 0.5) discard;

    if (m.g >= 0.5) {
        // On the item: the inner glow, light along its edges.
        float edge = 1.0 - clamp((g - 0.5) * 2.0, 0.0, 1.0);
        fragColor = vec4(tint(GlowColor.rgb, GlowChroma, p) * edge * Shape.z * GlowColor.a, 0.0);
        return;
    }

    // The glow adds light, and covers what is behind it a little so its color still shows on a
    // bright background, where light alone would only turn white. It levels off toward the outline
    // instead of running into full white, inside corners too. The noise hides steps in its fade.
    float glow = 1.0 - exp(-1.5 * GlowColor.a * g);
    glow = clamp(glow + (hash12(p) - 0.5) * (1.5 / 255.0), 0.0, 1.0) * step(0.001, GlowColor.a);
    vec3 rgb = tint(GlowColor.rgb, GlowChroma, p) * glow;
    float alpha = glow * 0.55;
    float outline = 0.0;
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
                cover += texelFetch(MaskSampler, s, 0).r >= 0.5 ? w : 0.0;
            }
        }
        cover = cover / 16.0;
        // A gap between two parts of the outline can thin out to a hairline, which reads as a
        // scratch; where it is that thin the two sides are joined. Wider gaps stay as they are.
        if (cover < 1.0 && g > 0.25 && hairline(ip, isize, int(Shape.y))) cover = 1.0;
        outline = cover * OutlineColor.a;
        rgb = tint(OutlineColor.rgb, OutlineChroma, p) * outline + rgb * (1.0 - outline);
        alpha = outline + alpha * (1.0 - outline);
    }

    if (Runes.x > 0.0) {
        vec4 rune = runes(p, size);
        rgb += rune.rgb * rune.a * (1.0 - outline);
    }
    fragColor = vec4(rgb, alpha);
}
