#version 330
#extension GL_ARB_separate_shader_objects : require

// The 3D map's picture on the map's paper (see VoxelPictureRenderState): the island with an outline.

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
// x: how many screen pixels a GUI pixel has, y: how far in from its edge the picture thins out, in screen pixels.
layout(location = 3) flat in vec2 shape;
layout(location = 4) flat in float opacity;

layout(location = 0) out vec4 fragColor;

const vec3 OUTLINE = vec3(0.16, 0.13, 0.10);

// Whether the paper shows here: along the map's edge its pixels thin out in a pattern, as they do at the
// end of what one of the game's own maps has seen, and while it opens they appear one after the other.
// at and size are in screen pixels, a pixel of the map is as large as one of the paper's (MapSheet.PIXEL).
// island_map.fsh has the same.
bool isPaper(vec2 at, vec2 size, float fade, float drawn) {
    const int ORDER[16] = int[16](0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5);
    float pixel = max(fade / 4.0, 1.0);
    ivec2 cell = ivec2(floor(at / pixel));
    ivec2 last = ivec2(ceil(size / pixel)) - 1;
    ivec2 inner = min(cell, last - cell);
    int edge = min(inner.x, inner.y);
    float order = (float(ORDER[(cell.y & 3) * 4 + (cell.x & 3)]) + 0.5) / 16.0;
    if (edge < 4 && order > (float(edge) + 0.5) / 4.0) {
        return true;
    }
    vec3 q = fract(vec3(cell.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z) >= drawn;
}

void main() {
    vec2 at = localPos + halfSize;
    vec2 size = halfSize * 2.0;
    if (isPaper(vec2(at.x, size.y - at.y), size, shape.y, vertexColor.a)) {
        discard;
    }
    vec4 c = texture(Sampler0, clamp(at / size, 0.0, 1.0));

    // The island's outline, one GUI pixel wide and made of whole ones.
    float line = 0.0;
    if (c.a < 0.999) {
        vec2 middle = (floor(at / shape.x) + 0.5) * shape.x;
        for (int i = 0; i < 4; i++) {
            vec2 to = i < 2 ? vec2(float(i) * 2.0 - 1.0, 0.0) : vec2(0.0, float(i) * 2.0 - 5.0);
            line = max(line, step(0.5, texture(Sampler0, clamp((middle + to * shape.x) / size, 0.0, 1.0)).a));
        }
        line = max(line, step(0.5, texture(Sampler0, clamp(middle / size, 0.0, 1.0)).a));
    }

    float alpha = c.a + line * (1.0 - c.a);
    if (alpha * opacity <= 0.002) {
        discard;
    }
    // The picture's own colors are multiplied with its alpha.
    vec3 result = (c.rgb + OUTLINE * line * (1.0 - c.a)) / alpha;
    fragColor = vec4(result * vertexColor.rgb * ColorModulator.rgb, alpha * opacity * ColorModulator.a);
}
