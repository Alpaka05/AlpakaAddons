#version 330
#extension GL_ARB_separate_shader_objects : require

// The 3D island map's blocks. Close up the edges between blocks show as faint lines, so a wall of
// one color still reads as blocks; from afar, where a block is a few pixels, they fade away.

layout(location = 0) in vec3 faceColor;
layout(location = 1) in vec2 blockPos;

layout(location = 0) out vec4 fragColor;

void main() {
    vec2 width = fwidth(blockPos);
    vec2 toEdge = abs(fract(blockPos - 0.5) - 0.5) / max(width, vec2(1.0e-5));
    float line = 1.0 - clamp(min(toEdge.x, toEdge.y) - 0.25, 0.0, 1.0);
    float pixels = 1.0 / max(max(width.x, width.y), 1.0e-5);
    float strength = smoothstep(5.0, 18.0, pixels) * 0.13;
    fragColor = vec4(faceColor * (1.0 - line * strength), 1.0);
}
