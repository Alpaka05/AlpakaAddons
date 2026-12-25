#version 330
#extension GL_ARB_separate_shader_objects : require

// The 3D map's picture laid on the parchment (see VoxelPictureRenderState): the island with a drawn
// outline and a shadow under it, a little of the paper's color in it, fading out towards the border.

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

// The island alone: solid where there is any, nothing elsewhere.
uniform sampler2D Sampler0;

layout(location = 0) in vec4 vertexColor;
// Counted upwards: the GPU drew the picture with its first row at the bottom.
layout(location = 1) in vec2 localPos;
layout(location = 2) flat in vec2 halfSize;
// x: how many screen pixels a GUI pixel has, y: how far in from its edge the picture fades out, in screen pixels.
layout(location = 3) flat in vec2 shape;
layout(location = 4) flat in float opacity;

layout(location = 0) out vec4 fragColor;

const vec3 INK = vec3(0.20, 0.12, 0.065);

float island(vec2 offset) {
    return texture(Sampler0, clamp((localPos + offset * shape.x + halfSize) / (halfSize * 2.0), 0.0, 1.0)).a;
}

void main() {
    vec4 c = texture(Sampler0, clamp((localPos + halfSize) / (halfSize * 2.0), 0.0, 1.0));

    float line = 0.0;
    float shadow = 0.0;
    for (int i = 0; i < 8; i++) {
        float angle = float(i) * 0.7853982;
        vec2 to = vec2(cos(angle), sin(angle));
        line = max(line, island(to * 0.65));
        // The light comes from the upper left, so the shadow is looked for that way.
        shadow += island(vec2(-2.0, 3.0) + to * 1.2) + island(vec2(-2.6, 4.0) + to * 3.0);
    }
    shadow = shadow / 16.0 * 0.38;

    vec3 color = c.rgb / max(c.a, 0.001);
    color = mix(color, dot(color, vec3(0.30, 0.59, 0.11)) * vec3(1.18, 1.02, 0.76), 0.22);

    float under = max(line * 0.85, shadow);
    float alpha = c.a + under * (1.0 - c.a);
    vec2 inner = halfSize - abs(localPos);
    float edge = min(inner.x, inner.y);
    float out_ = alpha * smoothstep(0.0, max(shape.y, 1.0), edge) * opacity;
    if (out_ <= 0.002) {
        discard;
    }
    vec3 result = (color * c.a + INK * under * (1.0 - c.a)) / alpha;
    fragColor = vec4(result * (vertexColor * ColorModulator).rgb, out_);
}
