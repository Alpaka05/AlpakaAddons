#version 330
#extension GL_ARB_separate_shader_objects : require

// Enchant Glow: the glow, the outline and the runes around the first-person held item, drawn over
// the frame with premultiplied alpha. The outline covers what is behind it; the glow mostly adds
// light, the runes only do. See HandItemGlowRenderer for the passes before this one.

uniform sampler2D MaskSampler;   // 1 on the item
uniform sampler2D DistSampler;   // Pixel: the item grown along its x axis; Smooth: per row, pixels to the nearest item pixel, / 255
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
    vec4 Shape;          // x: outline width (texture pixels; from the screen, Pixel: item pixels, Smooth: px), y: search radius (px), z: inner glow, w: time (s)
    vec4 Runes;          // x: amount (0 = off), y: pixels per glyph texel, z: speed, w: outline mode (see main)
    vec4 Axes;           // xy: one item pixel along the item's x axis, in frame pixels; zw: along its y axis
    vec4 PlaneX;         // the item's texture pixels (x, y, 1) to frame pixels (homogeneous): rows; PlaneX.w: texture pixels across
    vec4 PlaneY;
    vec4 PlaneW;
    vec4 TextureX;       // and back: frame pixels (x, y, 1) to texture pixels, rows
    vec4 TextureY;
    vec4 TextureW;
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

// The Pixel outline's half step: 1 where an item pixel lies on the segment from p - reach to
// p + reach, sampled at most a pixel apart. Two of these, along the item's two pixel axes, grow
// the item by a parallelogram of its own pixels.
float grow(sampler2D s, vec2 p, vec2 reach) {
    ivec2 size = textureSize(s, 0);
    int n = max(1, min(64, int(ceil(length(reach)))));
    for (int k = -n; k <= n; k++) {
        ivec2 t = clamp(ivec2(floor(p + reach * (float(k) / float(n)))), ivec2(0), size - 1);
        if (texelFetch(s, t, 0).r >= 0.5) return 1.0;
    }
    return 0.0;
}

vec2 toTexture(vec2 p) {
    vec3 h = vec3(dot(TextureX.xyz, vec3(p, 1.0)), dot(TextureY.xyz, vec3(p, 1.0)), dot(TextureW.xyz, vec3(p, 1.0)));
    return h.xy / h.z;
}

vec2 toFrame(vec2 t) {
    vec3 h = vec3(dot(PlaneX.xyz, vec3(t, 1.0)), dot(PlaneY.xyz, vec3(t, 1.0)), dot(PlaneW.xyz, vec3(t, 1.0)));
    return h.xy / h.z;
}

// A flat item's outline, on its texture: how far t (in texture pixels) is from the nearest opaque
// texture pixel, measured as a square around each pixel (Pixel) or a circle (Smooth). A texture
// pixel is opaque where the mask is set at its center on the screen.
float textureDistance(vec2 t, float width, bool rounded) {
    float grid = PlaneX.w;
    ivec2 size = textureSize(MaskSampler, 0);
    ivec2 base = ivec2(floor(t));
    int reach = int(ceil(width)) + 1;
    float best = 1.0e9;
    for (int dy = -reach; dy <= reach; dy++) {
        for (int dx = -reach; dx <= reach; dx++) {
            vec2 cell = vec2(base + ivec2(dx, dy));
            if (cell.x < 0.0 || cell.y < 0.0 || cell.x >= grid || cell.y >= grid) continue;
            vec2 q = max(abs(t - cell - 0.5) - 0.5, 0.0);
            float d = rounded ? length(q) : max(q.x, q.y);
            if (d >= best || d > width + 1.0) continue;
            ivec2 s = clamp(ivec2(floor(toFrame(cell + 0.5))), ivec2(0), size - 1);
            if (texelFetch(MaskSampler, s, 0).r >= 0.5) best = d;
        }
    }
    return best;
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
    if (far <= 0.0 && m < 0.5) discard;

    float g = texture(GlowSampler, texCoord).r;
    if (m >= 0.5) {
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
        // 0, 1: from the screen, Pixel or Smooth; 2, 3: on a flat item's texture, Pixel or Smooth.
        int mode = int(Runes.w + 0.5);
        float cover;
        if (mode >= 2) {
            vec2 t = toTexture(p);
            // Texture pixels per frame pixel here, to smooth the edge over one frame pixel.
            float step = 0.5 * (length(toTexture(p + vec2(1.0, 0.0)) - t) + length(toTexture(p + vec2(0.0, 1.0)) - t));
            float d = textureDistance(t, Shape.x, mode == 3);
            cover = clamp((Shape.x - d) / max(step, 1.0e-4) + 0.5, 0.0, 1.0);
        } else if (mode == 1) {
            // Smooth: the real distance to the item, from the rows' distances along the column.
            int search = int(Shape.y);
            ivec2 isize = textureSize(DistSampler, 0);
            ivec2 ip = ivec2(p);
            float best = 1.0e9;
            for (int dy = -search; dy <= search; dy++) {
                int y = clamp(ip.y + dy, 0, isize.y - 1);
                float h = texelFetch(DistSampler, ivec2(ip.x, y), 0).r * 255.0;
                best = min(best, h * h + float(dy * dy));
            }
            cover = clamp(Shape.x + 1.0 - sqrt(best), 0.0, 1.0);
        } else {
            // Pixel: the item grown along its x axis, now along its y axis. The outline's steps
            // and corners are the item's own pixels, square however the item is turned.
            cover = grow(DistSampler, p, Axes.zw * Shape.x);
        }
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
