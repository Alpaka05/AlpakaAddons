#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// The ENTITY vertex format, with its texture slots carrying the bubble's shape (see
// OverheadBubbleRenderer), all in the name tag's text pixels:
//   UV0 - this vertex's place relative to the box's centre, y pointing down
//   UV1 - the box's width and height, in sixteenths
//   UV2 - the corner radius and how far the tail reaches down, in sixteenths
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

layout(location = 0) out vec4 vertexColor;
layout(location = 1) out vec2 localPos;
layout(location = 2) flat out vec2 halfSize;
layout(location = 3) flat out vec2 shape;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vertexColor = Color;
    localPos = UV0;
    halfSize = vec2(UV1) / 32.0;
    shape = vec2(UV2) / 16.0;
}
