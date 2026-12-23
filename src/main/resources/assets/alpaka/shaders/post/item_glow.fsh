#version 330
#extension GL_ARB_separate_shader_objects : require

// Enchant Glow: the glow, the outline and the runes around the first-person held item, drawn over
// the frame with premultiplied alpha. The outline covers what is behind it; the glow mostly adds
// light, the runes only do. See HandItemGlowRenderer for the passes before this one.

uniform sampler2D MaskSampler;   // red: the items and their outlines, green: the items alone, blue: the off hand's (HandItemGlowFeature)
uniform sampler2D GlowSampler;   // the mask's bloom, about ½ along its edge, half the frame's size
uniform sampler2D RuneSampler;   // the enchanting table's alphabet (ascii_sga.png)

layout(std140) uniform ItemGlowConfig {
    vec4 OutlineColor[2];  // for the main and the off hand's item. rgb; a: opacity
    vec4 GlowColor[2];     // rgb; a: strength, with the pulse
    vec4 RuneColor[2];     // rgb; a: opacity
    vec4 OutlineChroma;  // x: on for the main (1), the off hand (2) or both (3), y: how far the rainbow moved (0..1), z: pixels per rainbow, w: saturation
    vec4 GlowChroma;
    vec4 RuneChroma;
    vec4 Shape;          // x: outline on, y: widest gap in the outline that is joined (px), z: inner glow, w: time (s)
    vec4 Runes;          // x: amount (0 = off), y: pixels per glyph texel, z: speed
    vec4 ShimmerColor;   // rgb; a: opacity
    vec4 Shimmer;        // x: half the band's width (item px), y: strength on the item, z: pixels per star texel
    vec4 ToItem[6];      // per hand, 3 columns: frame pixel to item pixels. w: band on, steps per item pixel, -
    vec4 Band[2];        // per hand, xy: the way it runs, z: how far it is (item px)
    vec4 Stars[8];       // xy: middle (px), z: size (0..1), w: brightness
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

// A color option's color here: its own for each hand, or its rainbow running across the screen.
// offhand (0..1) is how much of what is lit here belongs to the off hand's item.
vec3 tint(vec4 colors[2], vec4 chroma, vec2 p, float offhand) {
    vec3 mainColor = colors[0].rgb;
    vec3 offColor = colors[1].rgb;
    if (chroma.x > 0.5) {
        vec3 rainbow = hsv2rgb(fract((p.x + p.y) / chroma.z - chroma.y), chroma.w, 1.0);
        if (chroma.x != 2.0) mainColor = rainbow;
        if (chroma.x != 1.0) offColor = rainbow;
    }
    return mix(mainColor, offColor, offhand);
}

// How much of the off hand's item is in the light here; a texel of the mask or of its bloom.
float offhandShare(vec3 light) {
    return light.r > 0.0 ? clamp(light.b / light.r, 0.0, 1.0) : 0.0;
}

// The band of light on a hand's item, 0..1: taken back to the item, and there to the middle of the
// pixel of its texture it lies in, so the band lights whole pixels one after the other.
float band(vec2 p, int hand) {
    int at = hand * 3;
    if (ToItem[at].w < 0.5) return 0.0;
    vec3 h = mat3(ToItem[at].xyz, ToItem[at + 1].xyz, ToItem[at + 2].xyz) * vec3(p, 1.0);
    vec2 on = h.xy / h.z;
    float steps = ToItem[at + 1].w;
    if (steps > 0.0) on = (floor(on * steps) + 0.5) / steps;
    float away = abs(dot(on, Band[hand].xy) - Band[hand].z);
    return 1.0 - smoothstep(0.45, 1.0, away / Shimmer.x);
}

// The stars, drawn in square texels: a cross that tapers off, with short diagonals.
float stars(vec2 p) {
    float light = 0.0;
    for (int i = 0; i < 8; i++) {
        vec4 star = Stars[i];
        if (star.w <= 0.0) continue;
        vec2 t = abs(floor((p - star.xy) / Shimmer.z + 0.5));
        float reach = floor(star.z * 7.0 + 0.5);
        float far = max(t.x, t.y);
        if (far > reach) continue;
        float shape = 0.0;
        if (t.x + t.y <= 1.0) shape = 1.0;
        else if (min(t.x, t.y) == 0.0) shape = 1.0 - 0.75 * far / (reach + 1.0);
        else if (t.x == t.y && far <= floor(reach * 0.5)) shape = 0.75 - 0.5 * far / (reach + 1.0);
        light = max(light, shape * star.w);
    }
    return light;
}

// The stars over a premultiplied color.
vec4 withStars(vec4 color, vec2 p) {
    float star = stars(p) * ShimmerColor.a;
    return color * (1.0 - star) + vec4(ShimmerColor.rgb * star, star);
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
    vec3 light = texture(GlowSampler, center).rgb;
    float near = light.r;
    float show = smoothstep(0.03, 0.10, near) * (1.0 - smoothstep(0.40, 0.50, near));
    if (show <= 0.0) return vec4(0.0);

    float life = fract(t * Runes.z * 0.3 + hash12(id + 5.3));
    float fade = pow(sin(life * PI), 1.5);

    // Lowercase a..z: characters 97..122, 16 to a row of 8x8 cells. Rows count from the image's top.
    int c = 97 + int(hash12(id + 7.9) * 25.999);
    vec2 cellOrigin = vec2(float(c % 16), float(c / 16)) * 8.0;
    vec2 tx = floor(g / texel);
    vec2 uv = (cellOrigin + vec2(tx.x, 7.0 - tx.y) + 0.5) / vec2(textureSize(RuneSampler, 0));
    float a = texture(RuneSampler, uv).a * show * fade * RuneColor[0].a;
    return vec4(tint(RuneColor, RuneChroma, p, offhandShare(light)), a);
}

void main() {
    vec2 size = vec2(textureSize(MaskSampler, 0));
    vec2 p = texCoord * size;
    vec3 bloom = texture(GlowSampler, texCoord).rgb;
    float g = bloom.r;
    vec3 m = texture(MaskSampler, texCoord).rgb;
    if (g < 0.002 && m.r < 0.5) discard;

    if (m.g >= 0.5) {
        // On the item: the inner glow, light along its edges, and the shimmer, which covers a part of it.
        float edge = 1.0 - clamp((g - 0.5) * 2.0, 0.0, 1.0);
        vec3 inner = tint(GlowColor, GlowChroma, p, m.b) * edge * Shape.z * GlowColor[0].a;
        float shine = band(p, m.b >= 0.5 ? 1 : 0) * Shimmer.y * ShimmerColor.a;
        fragColor = withStars(vec4(inner * (1.0 - shine) + ShimmerColor.rgb * shine, shine), p);
        return;
    }

    // The glow adds light, and covers what is behind it a little so its color still shows on a
    // bright background, where light alone would only turn white. It levels off toward the outline
    // instead of running into full white, inside corners too. The noise hides steps in its fade.
    float strength = GlowColor[0].a;
    float offhand = offhandShare(bloom);
    float glow = 1.0 - exp(-1.5 * strength * g);
    glow = clamp(glow + (hash12(p) - 0.5) * (1.5 / 255.0), 0.0, 1.0) * step(0.001, strength);
    vec3 rgb = tint(GlowColor, GlowChroma, p, offhand) * glow;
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
        outline = cover * OutlineColor[0].a;
        if (outline > 0.0) {
            // Its smoothed edge is just outside the mask; what is lit there is the nearer item's.
            float owner = m.r >= 0.5 ? m.b : step(0.5, offhand);
            float shine = band(p, owner >= 0.5 ? 1 : 0) * ShimmerColor.a;
            vec3 color = mix(tint(OutlineColor, OutlineChroma, p, owner), ShimmerColor.rgb, shine);
            rgb = color * outline + rgb * (1.0 - outline);
        }
        alpha = outline + alpha * (1.0 - outline);
    }

    if (Runes.x > 0.0) {
        vec4 rune = runes(p, size);
        rgb += rune.rgb * rune.a * (1.0 - outline);
    }
    fragColor = withStars(vec4(rgb, alpha), p);
}
