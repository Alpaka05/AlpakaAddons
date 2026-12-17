#version 330
#extension GL_ARB_separate_shader_objects : require

// Photo Mode's one pass over the finished world: depth of field from the depth buffer, then the
// color grade (exposure, look matrix and saturation in linear light, S-curve, lift and gain), the
// vignette and the grain, and black outside the chosen frame. PhotoGrade.apply is the color part
// written out in Java; keep the two in step.

// The frame as the world left it, copied aside so this pass can draw over the original.
uniform sampler2D InSampler;
// The level's depth, reversed (1 at the near plane, 0 at the far one).
uniform sampler2D DepthSampler;

layout(std140) uniform PhotoConfig {
    // Rows of the look's color matrix; w: exposure multiplier, highlight white point, saturation.
    vec4 GradeR;
    vec4 GradeG;
    vec4 GradeB;
    // rgb: lift of the shadows; w: S-curve weight, -1..1.
    vec4 Lift;
    // rgb: gain of the highlights; w: vignette, 0..1.
    vec4 Gain;
    // The frame in pixels: left, bottom, right, top edges. Black outside.
    vec4 Frame;
    // x, y: distance in blocks = x / (depth + y); z: focus distance in blocks, 0 for the middle of
    // the frame; w: aperture in blocks, 0 for no depth of field.
    vec4 Focus;
    // x: widest blur radius in pixels; y: grain, 0..1; z: grain cell in pixels; w: 1 to dither.
    vec4 Lens;
    // x: a different number every frame, for grain that moves like film.
    vec4 Seed;
};

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
const int BLUR_SAMPLES = 32;
const float GOLDEN_ANGLE = 2.39996323;

// A well mixed hash of three integers (a short PCG-style round); a sin-based hash bands on
// Apple's GPUs once the inputs grow.
uint mix3(uvec3 v) {
    v = v * 1664525u + 1013904223u;
    v.x += v.y * v.z;
    v.y += v.z * v.x;
    v.z += v.x * v.y;
    v ^= v >> 16u;
    v.x += v.y * v.z;
    v.y += v.z * v.x;
    v.z += v.x * v.y;
    return v.x;
}

float random01(uvec3 v) {
    return float(mix3(v) & 0xFFFFu) / 65535.0;
}

float blocksAt(vec2 uv, vec2 size) {
    ivec2 texel = clamp(ivec2(uv * size), ivec2(0), ivec2(size) - 1);
    float depth = texelFetch(DepthSampler, texel, 0).r;
    return Focus.x / max(depth + Focus.y, 1.0e-6);
}

// How far a point at this distance is blurred, in pixels: thin-lens circle of confusion.
float blurAt(float blocks, float focus) {
    return clamp(abs(1.0 / focus - 1.0 / blocks) * Focus.w, 0.0, 1.0) * Lens.x;
}

// A gather that behaves like scattering: each sample counts where its own blur reaches this pixel.
// A sample behind this pixel may blur only as far as this pixel does, so sharp things in front keep
// their edges against a blurred background; one in front may spread over a sharp background, as a
// near out-of-focus object does through a real lens.
vec3 depthOfField(vec2 uv, vec2 size, vec3 center) {
    vec2 texel = 1.0 / size;
    float focus = Focus.z;
    if (focus <= 0.0) {
        // Auto: the nearest of five points around the middle, so a subject there wins over the
        // background showing through a gap.
        float spread = 0.01;
        focus = blocksAt(vec2(0.5), size);
        focus = min(focus, blocksAt(vec2(0.5 - spread * size.y / size.x, 0.5), size));
        focus = min(focus, blocksAt(vec2(0.5 + spread * size.y / size.x, 0.5), size));
        focus = min(focus, blocksAt(vec2(0.5, 0.5 - spread), size));
        focus = min(focus, blocksAt(vec2(0.5, 0.5 + spread), size));
    }
    focus = max(focus, 0.05);

    float centerBlocks = blocksAt(uv, size);
    float centerBlur = blurAt(centerBlocks, focus);
    vec3 sum = center;
    float count = 1.0;
    // Each pixel turns the pattern by its own angle, which trades the pattern's rings for noise.
    float spin = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) * 6.2831853;
    for (int i = 0; i < BLUR_SAMPLES; i++) {
        float radius = sqrt((float(i) + 0.5) / float(BLUR_SAMPLES)) * Lens.x;
        float angle = float(i) * GOLDEN_ANGLE + spin;
        vec2 sampleUv = uv + vec2(cos(angle), sin(angle)) * radius * texel;
        float sampleBlocks = blocksAt(sampleUv, size);
        float sampleBlur = blurAt(sampleBlocks, focus);
        if (sampleBlocks > centerBlocks) sampleBlur = min(sampleBlur, centerBlur * 2.0);
        float reach = smoothstep(radius - 0.5, radius + 0.5, sampleBlur);
        sum += mix(sum / count, texture(InSampler, sampleUv).rgb, reach);
        count += 1.0;
    }
    return sum / count;
}

// The S-curve: smoothstep for more contrast, its inverse for less.
vec3 toneCurve(vec3 c, float k) {
    if (k > 0.0) return mix(c, c * c * (3.0 - 2.0 * c), k);
    if (k < 0.0) return mix(c, 0.5 - sin(asin(1.0 - 2.0 * c) / 3.0), -k);
    return c;
}

void main() {
    vec2 size = vec2(textureSize(InSampler, 0));
    vec2 pixel = texCoord * size;
    if (pixel.x < Frame.x || pixel.x > Frame.z || pixel.y < Frame.y || pixel.y > Frame.w) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    vec3 color = texture(InSampler, texCoord).rgb;
    if (Lens.x >= 0.5 && Focus.w > 0.0) color = depthOfField(texCoord, size, color);

    // The grade, in linear light first.
    vec3 lin = pow(max(color, vec3(0.0)), vec3(2.2)) * GradeR.w;
    lin = vec3(dot(GradeR.xyz, lin), dot(GradeG.xyz, lin), dot(GradeB.xyz, lin));
    float lum = dot(lin, LUMA);
    lin = max(vec3(lum) + (lin - vec3(lum)) * GradeB.w, vec3(0.0));
    // Extended Reinhard with the white point where the brightest white landed: that white comes
    // back to 1 instead of clipping, and at a white point of 1 nothing changes.
    lin = lin * (1.0 + lin / (GradeG.w * GradeG.w)) / (1.0 + lin);
    color = pow(clamp(lin, 0.0, 1.0), vec3(1.0 / 2.2));
    color = toneCurve(color, Lift.w);
    color = color * Gain.rgb + Lift.rgb * (1.0 - color);

    // The vignette follows the frame's own shape, darkest in its corners.
    vec2 center = (Frame.xy + Frame.zw) * 0.5;
    vec2 halfSize = max((Frame.zw - Frame.xy) * 0.5, vec2(1.0));
    float edge = length((pixel - center) / halfSize);
    float fall = smoothstep(0.45, 1.45, edge);
    color *= 1.0 - Gain.w * 0.9 * fall * fall;

    uvec2 cell = uvec2(floor(pixel / Lens.z));
    uint seed = uint(Seed.x);
    if (Lens.y > 0.0) {
        // Film grain: one value for all three channels, strongest in the midtones, in cells that
        // keep their size in screen terms on a Retina display.
        float grain = random01(uvec3(cell, seed)) + random01(uvec3(cell, seed + 7919u)) - 1.0;
        float tone = dot(color, vec3(0.299, 0.587, 0.114));
        color += grain * Lens.y * 0.16 * (0.35 + 0.65 * (1.0 - abs(2.0 * tone - 1.0)));
    }
    if (Lens.w > 0.0) {
        // Half a step of 8-bit noise, so smooth gradients the grade stretched do not band.
        uvec2 at = uvec2(gl_FragCoord.xy);
        color += (random01(uvec3(at, seed + 104729u)) - random01(uvec3(at, seed + 15485863u))) / 255.0;
    }

    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
