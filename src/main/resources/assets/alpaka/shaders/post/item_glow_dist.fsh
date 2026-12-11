#version 330
#extension GL_ARB_separate_shader_objects : require

// Enchant Glow, outline step 1 of 2. Pixel: the item grown along its own x axis (1 or 0);
// item_glow.fsh grows that along the item's y axis. Smooth: how far along its row the nearest pixel
// of the held item is, up to the search radius; item_glow.fsh goes along the column over these and
// gets the exact distance to the item. Stored as whole pixels / 255; search radius + 1 means "none
// in reach".

uniform sampler2D MaskSampler;
uniform sampler2D FarSampler;

layout(std140) uniform ItemGlowConfig {
    vec4 OutlineColor;
    vec4 GlowColor;
    vec4 RuneColor;
    vec4 OutlineChroma;
    vec4 GlowChroma;
    vec4 RuneChroma;
    vec4 Shape;   // x: outline width (Pixel: item pixels, Smooth: px), y: search radius (px), z: inner glow, w: time (s)
    vec4 Runes;   // w: smooth outline
    vec4 Axes;    // xy: one item pixel along the item's x axis, in frame pixels; zw: along its y axis
    vec4 PlaneX;         // the item's texture pixels (x, y, 1) to frame pixels (homogeneous): rows; PlaneX.w: texture pixels across
    vec4 PlaneY;
    vec4 PlaneW;
    vec4 TextureX;       // and back: frame pixels (x, y, 1) to texture pixels, rows
    vec4 TextureY;
    vec4 TextureW;
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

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

void main() {
    int search = int(Shape.y);
    bool rounded = Runes.w > 0.5;
    // Far from the item altogether: nothing within reach.
    if (texture(FarSampler, texCoord).r <= 0.0) {
        fragColor = vec4(rounded ? float(search + 1) / 255.0 : 0.0, 0.0, 0.0, 1.0);
        return;
    }
    ivec2 size = textureSize(MaskSampler, 0);
    if (!rounded) {
        fragColor = vec4(grow(MaskSampler, texCoord * vec2(size), Axes.xy * Shape.x), 0.0, 0.0, 1.0);
        return;
    }
    ivec2 p = ivec2(texCoord * vec2(size));
    float best = float(search + 1);
    for (int dx = -search; dx <= search; dx++) {
        int x = clamp(p.x + dx, 0, size.x - 1);
        if (texelFetch(MaskSampler, ivec2(x, p.y), 0).r >= 0.5) {
            best = min(best, float(abs(dx)));
        }
    }
    fragColor = vec4(best / 255.0, 0.0, 0.0, 1.0);
}
