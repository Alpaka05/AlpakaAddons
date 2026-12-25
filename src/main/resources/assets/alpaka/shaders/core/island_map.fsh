#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

// The ring texture: one texel per block, 64 by 64 chunks that wrap around (see TileRing).
uniform sampler2D Sampler0;

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 blockPos;
layout(location = 2) in vec2 corner;
layout(location = 3) flat in vec2 halfSize;
layout(location = 4) flat in float radius;
layout(location = 5) flat in float fade;

layout(location = 0) out vec4 fragColor;

// TileRing.TEXELS, and its power of two.
const int RING = 1024;
const int RING_BITS = 10;

float roundedBoxDistance(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + vec2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - r;
}

// The block at t, premultiplied: its color and 1 where the texel was written for this very block,
// nothing where it is empty or holds a chunk from another turn of the ring. See MapShading.tag.
vec4 block(ivec2 t) {
    vec4 texel = texelFetch(Sampler0, t & ivec2(RING - 1), 0);
    int tag = int(texel.a * 255.0 + 0.5);
    ivec2 wrap = (t >> RING_BITS) & ivec2(7);
    bool known = tag >= 128 && ((tag >> 3) & 7) == wrap.x && (tag & 7) == wrap.y;
    return known ? vec4(texel.rgb, 1.0) : vec4(0.0);
}

void main() {
    // Worked out before anything can discard, so the derivatives are there for every pixel.
    vec2 p = blockPos - 0.5;
    vec2 texelsPerPixel = max(fwidth(p), vec2(1.0e-4));

    vec2 local = corner * halfSize;
    float d = roundedBoxDistance(local, halfSize, clamp(radius, 0.0, min(halfSize.x, halfSize.y)));
    float coverage = 1.0 - smoothstep(-0.5, 0.5, d);
    if (coverage <= 0.002) {
        discard;
    }

    // Blocks stay crisp squares at any size and angle: between two texels the blend only spans one
    // screen pixel, so an edge is smoothed without the map going soft.
    vec2 base = floor(p);
    vec2 f = clamp((p - base - 0.5) / texelsPerPixel + 0.5, 0.0, 1.0);
    ivec2 b = ivec2(base);
    vec4 c = mix(mix(block(b), block(b + ivec2(1, 0)), f.x),
                 mix(block(b + ivec2(0, 1)), block(b + ivec2(1, 1)), f.x), f.y);
    if (c.a <= 0.002) {
        discard;
    }

    vec3 color = c.rgb / c.a;
    if (fade > 0.0) {
        // On paper: a little of its color, and gone before the border (as in map_picture.fsh).
        color = mix(color, dot(color, vec3(0.30, 0.59, 0.11)) * vec3(1.18, 1.02, 0.76), 0.22);
        coverage *= smoothstep(0.0, fade, -d);
    }
    vec4 tint = vertexColor * ColorModulator;
    fragColor = vec4(color * tint.rgb, c.a * coverage * tint.a);
}
