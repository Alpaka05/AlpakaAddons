#version 330
#extension GL_ARB_separate_shader_objects : require

// Enchant Glow, outline step 1 of 2: how far along its row the nearest pixel of the held item is,
// up to the search radius. item_glow.fsh goes along the column over these and gets the exact
// distance to the item. Stored as whole pixels / 255; search radius + 1 means "none in reach".

uniform sampler2D MaskSampler;
uniform sampler2D FarSampler;

layout(std140) uniform ItemGlowConfig {
    vec4 OutlineColor;
    vec4 GlowColor;
    vec4 RuneColor;
    vec4 OutlineChroma;
    vec4 GlowChroma;
    vec4 RuneChroma;
    vec4 Shape;   // x: outline width (px), y: search radius (px), z: inner glow, w: time (s)
    vec4 Runes;
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    int search = int(Shape.y);
    // Far from the item altogether: nothing within reach.
    if (texture(FarSampler, texCoord).r <= 0.0) {
        fragColor = vec4(float(search + 1) / 255.0, 0.0, 0.0, 1.0);
        return;
    }
    ivec2 size = textureSize(MaskSampler, 0);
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
