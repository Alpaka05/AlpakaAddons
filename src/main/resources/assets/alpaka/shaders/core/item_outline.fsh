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

// The item alone on a transparent ground, color multiplied by alpha, at twice the screen's
// resolution (see RareDropItemRenderer).
uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

// How wide the white outline is, as a share of the picture's height: a little over half a pixel of
// a 16 pixel item.
const float OUTLINE = 0.0145;
const int DIRECTIONS = 24;
const int SHADOW_TAPS = 24;
const float SHADOW = 0.45;

void main() {
    vec4 item = texture(Sampler0, texCoord0);
    vec4 color = item;
    if (item.a < 0.995) {
        vec2 texel = 1.0 / vec2(textureSize(Sampler0, 0));
        float width = max(OUTLINE / texel.y, 2.0);

        // The outline is the item grown by a disc: covered wherever the item is within reach. The
        // outermost rings count for less, which fades the edge over one screen pixel; the inner
        // one catches parts thinner than the outline is wide.
        float outline = item.a;
        for (int i = 0; i < DIRECTIONS; i++) {
            float angle = 6.28318530 * float(i) / float(DIRECTIONS);
            vec2 dir = vec2(cos(angle), sin(angle)) * texel;
            outline = max(outline, texture(Sampler0, texCoord0 + dir * width * 0.5).a);
            outline = max(outline, texture(Sampler0, texCoord0 + dir * (width - 1.0)).a);
            outline = max(outline, texture(Sampler0, texCoord0 + dir * width).a * 0.66);
            outline = max(outline, texture(Sampler0, texCoord0 + dir * (width + 1.0)).a * 0.33);
        }
        color += vec4(outline * (1.0 - color.a));

        // A soft shadow under it, a little lower (the picture's v runs up), so the white stands out
        // against a bright sky as well: the item blurred by taps spread evenly over a disc.
        if (color.a < 0.995) {
            float shadow = 0.0;
            vec2 under = texCoord0 + vec2(0.0, 1.2 * width) * texel;
            for (int i = 0; i < SHADOW_TAPS; i++) {
                float reach = 3.6 * width * sqrt((float(i) + 0.5) / float(SHADOW_TAPS));
                float angle = 2.39996323 * float(i);
                shadow += texture(Sampler0, under + vec2(cos(angle), sin(angle)) * reach * texel).a;
            }
            color.a += SHADOW * shadow / float(SHADOW_TAPS) * (1.0 - color.a);
        }
    }
    // Color multiplied by alpha throughout, so fading out scales all four.
    color *= vertexColor.a * ColorModulator.a;
    if (color.a <= 0.002) {
        discard;
    }
    fragColor = color;
}
