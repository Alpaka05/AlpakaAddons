#version 330
#extension GL_ARB_separate_shader_objects : require

// What the full map is drawn on and with (see MapSheet): the parchment and the rolls it comes off, the
// border around the map, the ribbon with the island's name, the stamps and the labels. All of it is
// worked out here, so it is sharp at every GUI scale. Lengths are in GUI pixels.

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 localPos;
layout(location = 2) flat in vec2 halfSize;
// x: which part this is, y: how many screen pixels a GUI pixel has.
layout(location = 3) flat in vec2 shape;
layout(location = 4) flat in float opacity;

layout(location = 0) out vec4 fragColor;

const int SHEET = 0;
const int ROLL = 1;
const int BORDER = 2;
const int RIBBON = 3;
const int STAMP = 4;
const int LABEL = 5;
const int DASHES = 6;

// How far each quad reaches past its shape, for the shadow. MapSheet.kt has the same numbers.
const float SHEET_REACH = 10.0;
const float ROLL_REACH = 10.0;
const float RIBBON_REACH = 4.0;
const float STAMP_REACH = 3.0;
const float LABEL_REACH = 2.0;

const vec3 INK = vec3(0.235, 0.141, 0.078);
const vec3 SHADOW = vec3(0.07, 0.04, 0.02);

float hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
               mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

float fbm(vec2 p) {
    float sum = 0.0;
    float size = 0.5;
    for (int i = 0; i < 4; i++) {
        sum += noise(p) * size;
        p = mat2(1.6, 1.2, -1.2, 1.6) * p + 17.3;
        size *= 0.5;
    }
    return sum / 0.9375;
}

float box(vec2 p, vec2 b) {
    vec2 q = abs(p) - b;
    return min(max(q.x, q.y), 0.0) + length(max(q, vec2(0.0)));
}

float cover(float d) {
    return clamp(0.5 - d * shape.y, 0.0, 1.0);
}

// a over b, both with their alpha multiplied in.
vec4 over(vec4 a, vec4 b) {
    return a + b * (1.0 - a.a);
}

vec4 ink(vec3 color, float alpha) {
    return vec4(color * alpha, alpha);
}

vec3 paper(vec2 p) {
    float large = fbm(p * 0.011 + 3.0);
    float small = fbm(p * 0.07 + 40.0);
    vec3 color = mix(vec3(0.925, 0.845, 0.665), vec3(0.815, 0.695, 0.480), smoothstep(0.25, 0.80, large));
    color *= 0.94 + 0.12 * small;
    // Fibers, mostly lying along the sheet, and the grain.
    color *= 0.975 + 0.05 * noise(p * vec2(0.35, 2.6) + 90.0);
    color *= 0.982 + 0.036 * hash(floor(p * 2.0));
    // It has been crumpled before: soft light on the bumps, from the north-west like the map's.
    vec2 q = p * 0.022 + 7.0;
    color *= 1.0 + 0.42 * (fbm(q + vec2(0.05, 0.05)) - fbm(q));
    return color;
}

// A ring a cup left behind.
float stain(vec2 p, vec2 at, float radius) {
    float r = length(p - at) + (fbm(p * 0.06 + at) - 0.5) * 5.0;
    float ring = exp(-abs(r - radius) * 0.9) * (0.35 + 0.65 * noise(p * 0.12 + at));
    return ring * 0.30 + (1.0 - smoothstep(radius - 3.0, radius, r)) * 0.05;
}

vec4 sheet(vec2 p, vec2 size) {
    vec2 b = size - SHEET_REACH;
    float torn = (fbm(p * 0.13) - 0.5) * 5.0 + (noise(p * 0.9) - 0.5) * 1.1;
    float d = box(p, b - 2.0) + torn;
    vec3 color = paper(p);
    float inner = max(-d, 0.0);
    // Browned towards its edge, unevenly, with a dark line where it is torn.
    color = mix(color, color * vec3(0.66, 0.50, 0.33), exp(-inner / (9.0 + 14.0 * fbm(p * 0.03 + 60.0))) * 0.85);
    color = mix(color, vec3(0.30, 0.18, 0.09), exp(-inner * 1.6) * 0.75);
    float stains = stain(p, vec2(-b.x * 0.62, b.y * 0.55), 21.0) + stain(p, vec2(b.x * 0.55, -b.y * 0.50), 15.0);
    color *= 1.0 - stains * vec3(0.55, 0.80, 1.0);
    float far = clamp(box(p - vec2(0.0, 2.5), b - 2.0) / 7.5, 0.0, 1.0);
    float dark = (1.0 - far) * (1.0 - far) * 0.55;
    return over(ink(color, cover(d)), ink(SHADOW, dark));
}

vec4 roll(vec2 p, vec2 size) {
    float x = p.x;
    float y = abs(p.y);
    float end = size.y - ROLL_REACH;
    // The rolled up paper, then the rod's ends with their knobs sticking out of it.
    // Thicker while there is still map on it.
    float radius = 6.0 + 4.0 * vertexColor.a;
    float rolled = box(p, vec2(radius, end - 8.0)) + (noise(vec2(x * 0.7, p.y * 0.05 + 9.0)) - 0.5) * 1.6;
    float n = clamp(x / radius, -1.0, 1.0);
    float round = sqrt(max(1.0 - n * n, 0.0));
    float light = 0.42 + 0.66 * clamp(round * 0.85 - n * 0.35, 0.0, 1.0);
    vec3 color = paper(p * vec2(1.7, 1.0) + 300.0) * vec3(0.88, 0.79, 0.67) * light;
    // The layers' edges at its two ends.
    float layers = 0.5 + 0.5 * cos(x * 3.4);
    color = mix(color, INK, (1.0 - smoothstep(0.0, 2.2, end - 8.0 - y)) * (0.30 + 0.35 * layers));

    float rod = box(p, vec2(2.4, end - 3.0));
    float m = clamp(x / 2.4, -1.0, 1.0);
    vec3 wood = mix(vec3(0.33, 0.19, 0.10), vec3(0.45, 0.27, 0.14), noise(p * vec2(2.4, 0.22)));
    wood *= 0.45 + 0.85 * clamp(sqrt(max(1.0 - m * m, 0.0)) - m * 0.35, 0.0, 1.0);
    vec2 k = vec2(x, y - (end - 3.6));
    float knob = min(length(k) - 3.6, box(k - vec2(0.0, -4.0), vec2(3.4, 0.8)));
    vec2 kn = k / 3.6;
    float bright = clamp(0.62 - dot(kn, vec2(0.45, sign(p.y) * 0.45)), 0.0, 1.0);
    vec3 brass = mix(vec3(0.36, 0.22, 0.07), vec3(0.93, 0.74, 0.36), bright);
    brass += pow(clamp(1.0 - length(kn + vec2(0.35, sign(p.y) * 0.35)) * 1.6, 0.0, 1.0), 2.0) * 0.5;

    float side = clamp(1.0 - (abs(x) - radius) / ROLL_REACH, 0.0, 1.0);
    float ends = 1.0 - smoothstep(end - 10.0, end + 2.0, y);
    vec4 result = ink(SHADOW, side * side * ends * 0.50);
    result = over(ink(mix(wood, INK * 0.6, cover(abs(rod + 0.3) - 0.3) * 0.7), cover(rod)), result);
    result = over(ink(mix(brass, INK * 0.7, cover(abs(knob + 0.3) - 0.3) * 0.8), cover(knob)), result);
    result = over(ink(mix(color, INK, cover(abs(rolled + 0.25) - 0.25) * 0.6), cover(rolled)), result);
    return result;
}

// The border of an old map: a line, a band of light and dark lengths, another line.
vec4 border(vec2 p, vec2 size) {
    float d = max(abs(p.x) - size.x, abs(p.y) - size.y);
    float worn = 0.80 + 0.20 * smoothstep(0.30, 0.55, fbm(p * 0.09 + 11.0));
    float lines = max(cover(abs(d + 0.5) - 0.5), cover(abs(d + 4.75) - 0.25));
    lines = max(lines, cover(abs(d + 3.75) - 0.25));
    float band = cover(abs(d + 2.25) - 1.0);
    vec2 inner = size - 3.75;
    bool across = abs(p.y) - size.y > abs(p.x) - size.x;
    float along = across ? p.x : p.y;
    float reach = across ? inner.x : inner.y;
    bool corner = abs(p.x) > inner.x && abs(p.y) > inner.y;
    // An odd number of lengths, so both ends of a side look the same.
    float count = floor(reach * 2.0 / 18.0 * 0.5) * 2.0 + 1.0;
    float at = (along + reach) / (reach * 2.0) * count;
    float width = reach * 2.0 / count;
    float edge = (0.5 - abs(fract(at) - 0.5)) * width * shape.y;
    float dark = mod(floor(at), 2.0) < 0.5 ? clamp(edge + 0.5, 0.0, 1.0) : clamp(0.5 - edge, 0.0, 1.0);
    if (corner) {
        dark = 0.0;
        vec2 c = abs(p) - (size - 1.875);
        lines = max(lines, cover(abs(c.x) + abs(c.y) - 1.3));
    }
    vec4 light = ink(vec3(0.96, 0.90, 0.74), band * 0.55);
    return over(ink(INK, max(lines, band * dark) * 0.88 * worn), light);
}

vec4 ribbon(vec2 p, vec2 size) {
    vec2 b = size - RIBBON_REACH;
    vec3 red = vertexColor.rgb;
    float ax = abs(p.x);
    float body = box(p - vec2(0.0, -1.5), vec2(b.x - 9.0, b.y - 1.5));
    // The tails hang behind, a little lower, with a notch cut into their ends.
    vec2 t = vec2(ax, p.y - 1.5);
    float tail = max(box(t - vec2(b.x - 9.0, 0.0), vec2(9.0, b.y - 1.5)), (t.x - b.x) + (b.y - 1.5 - abs(t.y)) * 0.62);
    // The bit folded back between the two.
    float fold = max(max(p.y - (b.y - 3.0) - (ax - (b.x - 18.0)) * 0.34, (b.y - 3.0) - p.y),
                     max((b.x - 18.0) - ax, ax - (b.x - 9.0)));
    float weave = 0.95 + 0.07 * noise(p * vec2(0.8, 3.0)) + 0.03 * sin(p.x * 6.0);
    float bend = 1.0 - 0.30 * smoothstep(b.x - 34.0, b.x - 9.0, ax) + 0.10 * (1.0 - abs(p.y) / b.y);
    vec3 front = red * weave * bend;
    float seam = cover(abs(abs(p.y + 1.5) - (b.y - 3.7)) - 0.25);
    front = mix(front, vec3(0.93, 0.80, 0.52), seam * 0.75);
    vec3 back = red * weave * (0.62 + 0.16 * smoothstep(b.x - 9.0, b.x, ax));

    float shade = clamp(1.0 - max(min(body, tail), 0.0) / RIBBON_REACH, 0.0, 1.0);
    float under = clamp(1.0 - max(box(p - vec2(0.0, 1.0), vec2(b.x - 9.0, b.y - 1.0)), 0.0) / 3.0, 0.0, 1.0);
    vec4 result = ink(SHADOW, shade * shade * 0.45);
    result = over(ink(mix(back, INK * 0.8, cover(abs(tail + 0.3) - 0.3) * 0.8), cover(tail)), result);
    result = over(ink(SHADOW, under * under * 0.35 * cover(tail)), result);
    result = over(ink(red * 0.32, cover(fold)), result);
    result = over(ink(mix(front, INK * 0.8, cover(abs(body + 0.3) - 0.3) * 0.8), cover(body)), result);
    return result;
}

// A round stamp, not printed quite evenly. The color is its ring's; more alpha, more of it in the middle.
vec4 stamp(vec2 p, vec2 size) {
    float r = size.x - STAMP_REACH;
    float angle = atan(p.y, p.x);
    float d = length(p) - r + 0.35 * sin(angle * 3.0 + 1.0) * 0.6;
    float worn = 0.72 + 0.28 * smoothstep(0.32, 0.55, noise(p * 0.9 + 5.0));
    vec3 disc = mix(paper(p * 2.0 + 700.0) * 1.05, vertexColor.rgb, vertexColor.a);
    float ring = max(cover(abs(d + 0.55) - 0.55), cover(abs(d + 2.1) - 0.2) * 0.7);
    float dark = clamp(1.0 - max(length(p - vec2(0.0, 0.8)) - r, 0.0) / STAMP_REACH, 0.0, 1.0);
    return over(ink(mix(disc, vertexColor.a > 0.5 ? INK : vertexColor.rgb, ring * worn), cover(d)), ink(SHADOW, dark * dark * 0.40));
}

// A paper label with its corners cut in, as around the names on an old map.
vec4 label(vec2 p, vec2 size) {
    vec2 b = size - LABEL_REACH;
    float d = max(box(p, b), 2.2 - length(abs(p) - b));
    float line = cover(abs(d + 0.35) - 0.35);
    vec3 color = paper(p * 1.5 + 500.0) * 1.07;
    float dark = clamp(1.0 - max(box(p - vec2(0.0, 0.7), b), 0.0) / LABEL_REACH, 0.0, 1.0);
    return over(ink(mix(color, INK, line * 0.85), cover(d) * 0.97), ink(SHADOW, dark * dark * 0.40));
}

// A route's dashes, along the quad, which reaches a pixel past them to every side for the ink around them.
vec4 dashes(vec2 p, vec2 size) {
    float along = p.x + size.x - 1.0;
    float d = max(box(vec2(mod(along, 7.0) - 2.1, p.y), vec2(1.3, 0.0)) - (size.y - 1.0), abs(p.x) - size.x);
    return over(ink(vertexColor.rgb, cover(d)), ink(INK, cover(d - 0.7) * 0.85));
}

void main() {
    vec2 p = localPos / shape.y;
    vec2 size = halfSize / shape.y;
    int kind = int(shape.x + 0.5);
    vec4 c;
    if (kind == SHEET) c = sheet(p, size);
    else if (kind == ROLL) c = roll(p, size);
    else if (kind == BORDER) c = border(p, size);
    else if (kind == RIBBON) c = ribbon(p, size);
    else if (kind == STAMP) c = stamp(p, size);
    else if (kind == LABEL) c = label(p, size);
    else c = dashes(p, size);
    float alpha = clamp(c.a, 0.0, 1.0);
    if (alpha <= 0.002) {
        discard;
    }
    fragColor = vec4(c.rgb / c.a * ColorModulator.rgb, alpha * opacity * ColorModulator.a);
}
