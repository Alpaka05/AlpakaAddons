#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
// With "Improved Transparency" on, the bubble is drawn in vanilla's three OIT stages (see
// OverheadBubbleRenderer); each stage's define picks what main() writes, as in position_color.fsh.
#include <minecraft:oit.glsl>

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 localPos;
layout(location = 2) flat in vec2 halfSize;
layout(location = 3) flat in vec2 shape;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

// A speech bubble over a player's head, in the name tag's text pixels: a rounded box (halfSize,
// corner radius shape.x) with a short tail under its middle pointing down at the head, shape.y
// long (0 for none), and a soft shadow under it. localPos is measured from the box's centre, y
// pointing down. The box is the chat bubble's (chat_bubble.fsh); the tail points down rather than
// out of a corner, as the speaker is below.

// How far the shadow falls below the bubble, how soft it is, and how dark, all relative to the
// bubble's own opacity.
const float SHADOW_DROP = 1.5;
const float SHADOW_SOFTNESS = 3.0;
const float SHADOW_STRENGTH = 0.5;
// A faint light along the inside of the edge, brightest at the top, so a dark bubble stands out
// against a dark world.
const float RIM_LIGHT = 0.10;

float roundedBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + vec2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - r;
}

// Signed distance to an isosceles triangle with its tip at the origin and its base q.y below it,
// q.x wide on each side (after Inigo Quilez).
float triangle(vec2 p, vec2 q) {
    p.x = abs(p.x);
    vec2 a = p - q * clamp(dot(p, q) / dot(q, q), 0.0, 1.0);
    vec2 b = p - q * vec2(clamp(p.x / q.x, 0.0, 1.0), 1.0);
    float s = -sign(q.y);
    vec2 d = min(vec2(dot(a, a), s * (p.x * q.y - p.y * q.x)), vec2(dot(b, b), s * (p.y - q.y)));
    return -sqrt(d.x) * sign(d.y);
}

// A union whose seam is rounded off over k units, so the tail grows out of the box.
float smoothUnion(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

// The whole bubble's signed distance, negative inside.
float bubble(vec2 p) {
    float r = clamp(shape.x, 0.0, min(halfSize.x, halfSize.y));
    float d = roundedBox(p, halfSize, r);
    float tail = shape.y;
    if (tail > 0.05) {
        // The tip lies the tail's length under the box; the base reaches a little into it. The
        // triangle is drawn slimmer than it should be and grown back by a pixel's half, which
        // rounds its tip.
        float overlap = 2.0;
        vec2 tip = vec2(0.0, halfSize.y + tail - 0.5);
        vec2 q = vec2(tail * 0.85, -(tail + overlap));
        float t = triangle(p - tip, q) - 0.5;
        d = smoothUnion(d, t, 1.5);
    }
    return d;
}

void main() {
    float d = bubble(localPos);
    // A screen pixel in text pixels, so the edge stays one pixel soft at any distance.
    float aa = max(fwidth(d), 0.0001);
    float coverage = clamp(0.5 - d / aa, 0.0, 1.0);

    float shadowDistance = bubble(localPos - vec2(0.0, SHADOW_DROP));
    float shadow = 1.0 - smoothstep(-SHADOW_SOFTNESS, SHADOW_SOFTNESS, shadowDistance);
    float shadowAlpha = shadow * SHADOW_STRENGTH * vertexColor.a * (1.0 - coverage);

    float top = clamp(0.5 - localPos.y / max(2.0 * halfSize.y, 1.0), 0.0, 1.0);
    float rim = (1.0 - smoothstep(0.0, 1.5, -d)) * RIM_LIGHT * (0.4 + 0.6 * top);
    vec3 body = min(vertexColor.rgb + vec3(rim), vec3(1.0));
    float bodyAlpha = vertexColor.a * coverage;

    float alpha = bodyAlpha + shadowAlpha;
    if (alpha <= 0.002) {
        discard;
    }
    // The shadow is black: over it the body's color keeps its share of the light.
    vec4 color = vec4(body * (bodyAlpha / alpha), alpha) * ColorModulator;

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    #endif
    fragColor = color;
    #endif
}
