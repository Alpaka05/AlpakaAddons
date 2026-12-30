#version 330
#extension GL_ARB_separate_shader_objects : require

// A copy of dynamictransforms.glsl: GUI pipelines are compiled at startup, before resource packs
// (and so #include) are available.
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

// Where the fragment lies in the glow, -1 to 1 both ways.
layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

// A soft disc of light, fading from the middle out.
void main() {
    float k = max(0.0, 1.0 - length(texCoord0));
    vec4 color = vertexColor * ColorModulator;
    color.a *= k * k * (0.55 + 0.45 * k);
    if (color.a <= 0.003) {
        discard;
    }
    fragColor = color;
}
