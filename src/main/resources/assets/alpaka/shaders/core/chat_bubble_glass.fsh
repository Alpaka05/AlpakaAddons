#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

// The blurred frame, as for blur_rect.
uniform sampler2D Sampler0;

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 localPos;
layout(location = 2) flat in vec2 halfSize;
layout(location = 3) flat in vec2 shape;
layout(location = 4) flat in float opacity;

layout(location = 0) out vec4 fragColor;

// The bubble: a rounded box (halfSize, radius shape.x) whose bottom corner on the speaker's side is
// sharp and carries a tail, shape.y screen pixels wide: negative on the left, positive on the
// right, 0 for none. localPos is measured from the box's centre, y pointing down; the quad reaches
// past the box by the tail's width.

// Signed distance to a box of half size b with its own radius per corner.
float bubbleBoxDistance(vec2 p, vec2 b, float topLeft, float topRight, float bottomLeft, float bottomRight) {
    float r = p.x > 0.0 ? (p.y > 0.0 ? bottomRight : topRight) : (p.y > 0.0 ? bottomLeft : topLeft);
    vec2 q = abs(p) - b + vec2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0))) - r;
}

// Coverage of the tail on the left of the box: the corner region outside a quarter ellipse centred
// at the tail's top outer corner, so its outer edge curves in from the box's side, down to a tip
// that is rounded off rather than a point.
float tailCoverage(vec2 p, vec2 b, float width, float height) {
    vec2 c = vec2(-b.x - width, b.y - height);
    vec2 axes = vec2(width, height);
    // Each edge as a distance, negative inside: the ellipse's outside, the box's bottom line.
    float outside = -(length((p - c) / axes) - 1.0) * min(width, height);
    float bottom = p.y - b.y;
    // Where the two meet is the tip: their rounded intersection gives it a radius.
    float r = min(width, height) * 0.4;
    vec2 u = max(vec2(outside + r, bottom + r), vec2(0.0));
    float d = min(-r, max(outside, bottom)) + length(u);
    // Kept to the corner region; these edges lie inside the box or past the rounded tip.
    d = max(d, c.y - p.y);
    d = max(d, c.x - p.x);
    d = max(d, p.x - (-b.x + 1.0));
    return 1.0 - smoothstep(-0.5, 0.5, d);
}

// The whole bubble's coverage; bodyDistance is the box's own signed distance, for effects on its edge.
float bubbleCoverage(vec2 p, vec2 b, float radius, float tail, out float bodyDistance) {
    float r = clamp(radius, 0.0, min(b.x, b.y));
    float tl = r, tr = r, bl = r, br = r;
    float width = abs(tail);
    if (tail < 0.0) bl = 0.0;
    if (tail > 0.0) br = 0.0;
    bodyDistance = bubbleBoxDistance(p, b, tl, tr, bl, br);
    float coverage = 1.0 - smoothstep(-0.5, 0.5, bodyDistance);
    if (width > 0.5) {
        float height = min(width * 1.5, b.y * 1.6);
        // The right tail is the left one mirrored.
        vec2 q = tail < 0.0 ? p : vec2(-p.x, p.y);
        coverage = max(coverage, tailCoverage(q, b, width, height));
    }
    return coverage;
}

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

void main() {
    float d;
    float coverage = bubbleCoverage(localPos, halfSize, shape.x, shape.y, d) * opacity;
    if (coverage <= 0.002) {
        discard;
    }
    vec4 tint = vertexColor * ColorModulator;

    // The same frosted glass as blur_rect: the blurred world behind, a little livelier, under the tint.
    vec2 uv = gl_FragCoord.xy / ScreenSize;
    vec3 blurred = texture(Sampler0, uv).rgb;
    float luma = dot(blurred, vec3(0.2126, 0.7152, 0.0722));
    blurred = clamp(mix(vec3(luma), blurred, 1.25), 0.0, 1.0);
    blurred = blurred * 0.94 + 0.04;
    vec3 color = mix(blurred, tint.rgb, clamp(tint.a, 0.0, 1.0));

    // The light rim along the inside of the box's edge, brightest along the top.
    float rim = 1.0 - smoothstep(0.0, 1.5, -d);
    float top = clamp(0.5 - localPos.y / max(halfSize.y, 1.0) * 0.5, 0.0, 1.0);
    color += vec3(rim * mix(0.04, 0.12, top) * step(d, 0.5));

    color += (hash(gl_FragCoord.xy) - 0.5) / 255.0;
    fragColor = vec4(color, coverage);
}
