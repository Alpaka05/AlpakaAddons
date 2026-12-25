#version 330
#extension GL_ARB_separate_shader_objects : require

// One step up Enchant Glow's bloom: the next smaller level, blurred up as in blur_up, laid over
// this level's own blur by Spread. Every level so adds light on its own scale, and together they
// fall off as light does: steep at the item, then long and faint, with no edge anywhere.

uniform sampler2D InSampler;

layout(std140) uniform BlurConfig {
    float Offset;
    float Spread;   // how much of the light comes from the wider levels (0..1)
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    // Half a texel of the target, which is twice the input's size.
    vec2 h = Offset * 0.5 / vec2(textureSize(InSampler, 0));
    vec3 sum = texture(InSampler, texCoord + vec2(-2.0 * h.x, 0.0)).rgb;
    sum += texture(InSampler, texCoord + vec2(-h.x, h.y)).rgb * 2.0;
    sum += texture(InSampler, texCoord + vec2(0.0, 2.0 * h.y)).rgb;
    sum += texture(InSampler, texCoord + vec2(h.x, h.y)).rgb * 2.0;
    sum += texture(InSampler, texCoord + vec2(2.0 * h.x, 0.0)).rgb;
    sum += texture(InSampler, texCoord + vec2(h.x, -h.y)).rgb * 2.0;
    sum += texture(InSampler, texCoord + vec2(0.0, -2.0 * h.y)).rgb;
    sum += texture(InSampler, texCoord + vec2(-h.x, -h.y)).rgb * 2.0;
    fragColor = vec4(sum / 12.0, Spread);
}
