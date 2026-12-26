#version 330
#extension GL_ARB_separate_shader_objects : require

// The 3D island map's blocks: world positions (counted from near the map's middle) and a color that
// already holds the light. Its alpha says which way the face looks: 255 up, 254 along z, 253 along x.

layout(std140) uniform IslandCamera {
    mat4 ViewProjection;
};

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;

layout(location = 0) out vec3 faceColor;
layout(location = 1) out vec2 blockPos;

void main() {
    gl_Position = ViewProjection * vec4(Position, 1.0);
    faceColor = Color.rgb;
    // The two directions the face runs in, for the edges between its blocks.
    blockPos = Color.a > 0.998 ? Position.xz : (Color.a > 0.994 ? Position.xy : Position.zy);
}
