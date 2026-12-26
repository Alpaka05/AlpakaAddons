#version 330
#extension GL_ARB_separate_shader_objects : require

// Copies of dynamictransforms.glsl and projection.glsl, as in rounded_rect.vsh: GUI pipelines are
// compiled at startup, before resource packs (and so #include) are available.
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};
layout(std140) uniform Projection {
    mat4 ProjMat;
};

// The ENTITY vertex format, carrying the map instead of an entity (see IslandMapRenderState):
//   UV0    - the block position this corner shows, in blocks, not wrapped
//   UV1    - the quad's width and height, in screen pixels
//   UV2    - x: its corner radius, y: how far in from its edge the map fades out on the full map's
//            paper (0 for the minimap: it does not), in screen pixels
//   Normal - x and y: which corner this is, -1 or 1 each
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

layout(location = 0) out vec4 vertexColor;
layout(location = 1) out vec2 blockPos;
layout(location = 2) out vec2 corner;
layout(location = 3) flat out vec2 halfSize;
layout(location = 4) flat out float radius;
layout(location = 5) flat out float fade;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vertexColor = Color;
    blockPos = UV0;
    corner = Normal.xy;
    halfSize = vec2(UV1) * 0.5;
    radius = float(UV2.x);
    fade = float(UV2.y);
}
