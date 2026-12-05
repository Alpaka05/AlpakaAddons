#version 330

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
    mat4 TextureMat;
};

in vec4 vertexColor;
in vec2 localPos;
flat in ivec2 shape;
flat in ivec2 extra;
flat in vec3 accentColor;

out vec4 fragColor;

const float PI = 3.14159265;
const float TAU = 6.28318530;

// Soft and sculpted shapes of light for the GUI, each from one quad (see GlowRenderState):
//   0 glow         - a disc fading from the middle out, localPos in -1..1
//   1 ring         - a soft ring at the edge of that disc, the parameter its width
//   2 ray          - a spoke, localPos.x 0 at its root to 1 at its tip, localPos.y -1..1 across
//   3 sparkle      - a four-pointed star with a bright core, localPos in -1..1
//   4 rainbow      - an arc of rainbow bands, the outer 30 % of that disc, red outside and violet inside,
//                    drawn from the left over the top as far as the parameter (0 left, 1 right); the
//                    vertex color only tints it
//   5 slayer_crest - crossed beveled greatswords and a spiked boss trophy crest in gold + accentColor
//   6 runic_circle - rotating arcane dungeon magic circle with inscribed procedural runes and hexagram
//   7 pet_wings    - symmetrical layered guardian wings that unfurl and breathe in rarity color
//   8 gem_crest    - cut octagonal gemstone with animated facet sheen and beveled 8-point treasure star
//   9 heart        - crisp glowing taming heart particle for pets
vec3 hue(float h) {
    vec3 k = clamp(abs(fract(h + vec3(1.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
    return mix(vec3(1.0), k, 0.85);
}

mat2 rot2(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat2(c, -s, s, c);
}

// Standard straight-alpha "src over dst" compositing inside the shader.
void blendOver(inout vec4 dst, vec3 srcRgb, float srcA) {
    float a = clamp(srcA, 0.0, 1.0);
    if (a <= 0.0001) {
        return;
    }
    float outA = a + dst.a * (1.0 - a);
    dst.rgb = (srcRgb * a + dst.rgb * dst.a * (1.0 - a)) / max(outA, 0.0001);
    dst.a = outA;
}

float sdSegment(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a;
    vec2 ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 0.00001), 0.0, 1.0);
    return length(pa - ba * h);
}

float sdBox(vec2 p, vec2 b) {
    vec2 d = abs(p) - b;
    return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
}

float sdEquilateralTriangle(vec2 p, float r) {
    const float k = 1.7320508;
    p.x = abs(p.x) - r;
    p.y = p.y + r / k;
    if (p.x + k * p.y > 0.0) {
        p = vec2(p.x - k * p.y, -k * p.x - p.y) * 0.5;
    }
    p.x -= clamp(p.x, -2.0 * r, 0.0);
    return -length(p) * sign(p.y);
}

float sdOctagon(vec2 p, float r) {
    const vec3 k = vec3(-0.92387953, 0.38268343, 0.41421356);
    p = abs(p);
    p -= 2.0 * min(dot(vec2(k.x, k.y), p), 0.0) * vec2(k.x, k.y);
    p -= 2.0 * min(dot(vec2(-k.x, k.y), p), 0.0) * vec2(-k.x, k.y);
    p -= vec2(clamp(p.x, -k.z * r, k.z * r), r);
    return length(p) * sign(p.y);
}

// Smoothly fades any fragment to 0 before the quad edge so no rectangular clipping ever shows.
float quadEdgeFade(vec2 p, float aspect) {
    float ex = abs(p.x) / max(aspect, 0.001);
    float ey = abs(p.y);
    return (1.0 - smoothstep(0.89, 0.99, ex)) * (1.0 - smoothstep(0.89, 0.99, ey));
}

// Earlier smooth falloff for wide ambient halos so glow never hints at the quad box at night.
float haloEdgeFade(vec2 p, float aspect) {
    float ex = abs(p.x) / max(aspect, 0.001);
    float ey = abs(p.y);
    return (1.0 - smoothstep(0.72, 0.95, ex)) * (1.0 - smoothstep(0.72, 0.95, ey));
}

// One luminous forged slayer greatsword along the +Y axis (hilt at -0.78, tip at +0.90).
void drawSword(vec2 s, float reveal, float t, vec3 gold, vec3 accent, inout vec4 outCol) {
    // Slides swiftly into place from hilt toward tip on landing.
    float slide = (1.0 - reveal) * 0.42;
    s.y += slide;
    float visClip = mix(-0.34, 0.94, reveal);

    // Blade: sleek tapered greatsword from y=-0.40 to y=+0.90, sharp diamond point above y=+0.56.
    float tipT = clamp((s.y - 0.56) / 0.34, 0.0, 1.0);
    float bodyT = clamp((s.y + 0.40) / 0.96, 0.0, 1.0);
    float bladeHalfW = mix(0.086, 0.066, bodyT) * (1.0 - tipT * tipT);
    float dBladeX = abs(s.x) - bladeHalfW;
    float dBladeY = max(-0.40 - s.y, s.y - min(0.90, visClip));
    float dBlade = max(dBladeX, dBladeY);

    // Swept winged crossguard pushed out to y=-0.42 so it frames the item cleanly.
    vec2 gPos = vec2(s.x, s.y + 0.42 - 0.22 * abs(s.x));
    float guardW = 0.225 * (0.4 + 0.6 * reveal);
    float guardH = mix(0.038, 0.013, clamp(abs(s.x) / max(guardW, 0.01), 0.0, 1.0));
    float dGuard = max(abs(gPos.x) - guardW, abs(gPos.y) - guardH);

    // Grip and faceted pommel.
    float dGrip = sdBox(vec2(s.x, s.y + 0.60), vec2(0.028, 0.15));
    vec2 pomP = vec2(s.x, s.y + 0.78);
    float dPommel = (abs(pomP.x) + abs(pomP.y)) * 0.7071 - 0.052;

    float dWhole = min(min(dBlade, dGuard), min(dGrip, dPommel));

    // Luminous slayer plasma aura + whisper-soft deep-tinted contrast shadow (not hard black ink).
    float aura = exp(-max(dWhole, 0.0) * 15.0) * 0.50;
    blendOver(outCol, accent, aura);
    float softContrast = (1.0 - smoothstep(-0.004, 0.022, dWhole)) * 0.34;
    blendOver(outCol, mix(vec3(0.08, 0.04, 0.12), accent * 0.20, 0.55), softContrast);

    // Grip fill (deep slayer-tinted leather with subtle glowing wraps).
    float gripMask = 1.0 - smoothstep(-0.010, 0.010, dGrip);
    if (gripMask > 0.001) {
        float wrap = 0.5 + 0.5 * sin(s.y * 95.0);
        vec3 gripCol = mix(mix(vec3(0.14, 0.09, 0.18), accent * 0.28, 0.5), mix(gold, accent, 0.45) * 0.85, wrap * 0.5);
        blendOver(outCol, gripCol, gripMask * 0.90);
    }

    // Blade: luminous gold-and-slayer-energy forged blade with blazing plasma edge & glowing fuller.
    float bladeMask = 1.0 - smoothstep(-0.010, 0.010, dBlade);
    if (bladeMask > 0.001) {
        float bevel = smoothstep(-0.014, 0.014, -s.x);
        vec3 brightSide = mix(vec3(1.0, 0.96, 0.86), mix(gold, accent, 0.28), 0.42);
        vec3 shadedSide = mix(gold * 0.72, accent * 0.85, 0.45);
        vec3 bladeCol = mix(shadedSide, brightSide, bevel);

        // Strong luminous slayer plasma along the outer cutting edges and blade tip.
        float edgeGlow = smoothstep(0.036, 0.0, abs(dBladeX)) * (0.65 + 0.35 * bodyT);
        float tipGlow = smoothstep(0.55, 0.88, s.y);
        bladeCol = mix(bladeCol, mix(accent, vec3(1.0), 0.35), clamp(edgeGlow * 0.75 + tipGlow * 0.45, 0.0, 1.0));

        // Hot pulsing slayer energy core down the central fuller.
        float fullerW = 0.022 * (1.0 - smoothstep(0.35, 0.66, s.y));
        float fuller = (1.0 - smoothstep(0.0, max(fullerW, 0.001), abs(s.x)))
                * smoothstep(-0.36, -0.24, s.y) * (1.0 - smoothstep(0.52, 0.66, s.y));
        float pulse = 0.75 + 0.25 * sin(t * 4.0 - s.y * 5.0);
        bladeCol = mix(bladeCol, mix(accent, vec3(1.0), 0.55) * (0.95 + 0.25 * pulse), fuller * 0.92);

        // Periodic bright metallic glint sweep hilt-to-tip.
        float sweepPos = fract(t * 0.45) * 2.5 - 0.7;
        float glint = exp(-pow((s.y - s.x * 0.6 - sweepPos) * 8.5, 2.0));
        bladeCol += vec3(1.0, 0.98, 0.92) * glint * 0.70;

        blendOver(outCol, min(bladeCol, vec3(1.0)), bladeMask * 0.91);
    }

    // Swept winged crossguard + glowing slayer jewel at center.
    float guardMask = 1.0 - smoothstep(-0.010, 0.010, dGuard);
    if (guardMask > 0.001) {
        float gShade = 0.50 + 0.50 * smoothstep(-0.024, 0.024, gPos.y);
        vec3 guardCol = mix(mix(gold * 0.70, accent * 0.55, 0.25), vec3(1.0, 0.96, 0.76), gShade);
        blendOver(outCol, guardCol, guardMask * 0.93);
    }
    float dGem = length(vec2(s.x, s.y + 0.42));
    blendOver(outCol, accent, exp(-dGem * 22.0) * 0.75);
    blendOver(outCol, mix(accent, vec3(1.0), 0.55), (1.0 - smoothstep(0.018, 0.036, dGem)) * 0.95);

    // Pommel gold + glowing slayer gem.
    float pomMask = 1.0 - smoothstep(-0.010, 0.010, dPommel);
    if (pomMask > 0.001) {
        vec3 pomCol = mix(gold * 0.78, vec3(1.0, 0.96, 0.78), smoothstep(-0.04, 0.04, pomP.y - pomP.x * 0.5));
        float gem = 1.0 - smoothstep(0.014, 0.030, length(pomP));
        pomCol = mix(pomCol, mix(accent, vec3(1.0), 0.45), gem);
        blendOver(outCol, pomCol, pomMask * 0.93);
    }
}

void drawSlayerCrest(vec2 p, float reveal, float t, vec3 gold, vec3 accent, float alpha) {
    vec2 q = vec2(p.x, -p.y);
    float r = length(q);
    float ang = (r > 0.0001) ? atan(q.y, q.x) : 0.0;
    float edge = quadEdgeFade(p, 1.0);
    float hEdge = haloEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);

    // Atmospheric deep slayer-tinted aura + pulsing energy halo (faded smoothly inside quad).
    float pulse = 0.5 + 0.5 * sin(t * 2.8);
    float backDark = (1.0 - smoothstep(0.28, 0.72, r)) * 0.36 * reveal;
    blendOver(outCol, mix(vec3(0.06, 0.03, 0.09), accent * 0.18, 0.55), backDark);

    float halo = exp(-pow((r - 0.54) * 4.5, 2.0)) * (0.48 + 0.14 * pulse) * reveal * hEdge;
    blendOver(outCol, accent, halo);

    // Radiant slayer energy rays peeking softly behind the crest.
    float rayWave = pow(max(0.0, cos(ang * 8.0 - t * 0.40)), 5.0);
    float rayRad = smoothstep(0.32, 0.56, r) * (1.0 - smoothstep(0.58, 0.90, r));
    blendOver(outCol, mix(accent, gold, 0.42), rayWave * rayRad * 0.45 * reveal * hEdge);

    // Spiked Slayer Boss Seal Ring (frames the item at r = 0.50..0.57).
    float crestScale = mix(0.65, 1.0, reveal);
    vec2 qc = q / max(crestScale, 0.01);
    float rc = length(qc);
    float a4 = mod(ang + PI * 0.25, PI * 0.5) - PI * 0.25;
    vec2 pCard = vec2(rc * cos(a4), abs(rc * sin(a4)));
    // 4 sleek cardinal crown spikes (N, S, E, W) interlocking with the diagonal swords.
    float spikeLen = 0.78;
    float spikeW = max(0.0, (spikeLen - pCard.x) * 0.30);
    float dCardSpike = max(max(0.50 - pCard.x, pCard.x - spikeLen), pCard.y - spikeW);
    float dCrestBand = abs(rc - 0.54) - 0.036;
    float dCrest = min(dCrestBand, dCardSpike);

    // Luminous slayer glow + delicate contrast rim under the crest.
    blendOver(outCol, accent, exp(-max(dCrest, 0.0) * 16.0) * 0.48 * reveal * hEdge);
    float crestShadow = (1.0 - smoothstep(-0.004, 0.020, dCrest)) * 0.32 * reveal;
    blendOver(outCol, mix(vec3(0.08, 0.04, 0.10), accent * 0.18, 0.5), crestShadow);

    // Crest luminous fill: glowing slayer energy channel set in warm radiant gold rims.
    float crestMask = (1.0 - smoothstep(-0.010, 0.010, dCrest)) * reveal;
    if (crestMask > 0.001) {
        float bevel = 0.5 + 0.5 * sin(ang * 4.0 + 0.8);
        vec3 goldMetal = mix(gold * 0.78, vec3(1.0, 0.97, 0.80), bevel);
        float innerChannel = 1.0 - smoothstep(0.008, 0.026, abs(rc - 0.54));
        vec3 crestCol = mix(goldMetal, mix(accent, vec3(1.0), 0.38), innerChannel * 0.92);
        if (dCardSpike < dCrestBand) {
            float ridge = 1.0 - smoothstep(0.0, 0.032, pCard.y);
            crestCol = mix(mix(gold * 0.78, accent * 0.85, 0.35), vec3(1.0, 0.98, 0.88), ridge * 0.75 + 0.15);
            crestCol = mix(crestCol, mix(accent, vec3(1.0), 0.45), smoothstep(0.56, 0.76, pCard.x) * 0.60);
        }
        blendOver(outCol, min(crestCol, vec3(1.0)), crestMask * 0.90);
    }

    // Crossed Greatswords at +-42 degrees.
    vec2 s1 = rot2(0.733) * q;
    vec2 s2 = rot2(-0.733) * q;
    drawSword(s1, reveal, t, gold, accent, outCol);
    drawSword(s2, reveal, t + 0.35, gold, accent, outCol);

    outCol.a *= alpha * edge;
    if (outCol.a <= 0.003) {
        discard;
    }
    fragColor = outCol;
}

// 12 hand-crafted clean Elder-Futhark / Catacombs arcane runes inside (-1..1) x (-1..1).
float sdRuneGlyph(vec2 u, int idx) {
    float d = 10.0;
    int k = idx % 12;
    if (k == 0) { // Fehu-like
        d = min(d, sdSegment(u, vec2(-0.25, -0.74), vec2(-0.25, 0.74)));
        d = min(d, sdSegment(u, vec2(-0.25, 0.15), vec2(0.45, 0.72)));
        d = min(d, sdSegment(u, vec2(-0.25, -0.25), vec2(0.38, 0.22)));
    } else if (k == 1) { // Ansuz-like
        d = min(d, sdSegment(u, vec2(-0.25, -0.74), vec2(-0.25, 0.74)));
        d = min(d, sdSegment(u, vec2(-0.25, 0.70), vec2(0.42, 0.22)));
        d = min(d, sdSegment(u, vec2(-0.25, 0.12), vec2(0.42, -0.34)));
    } else if (k == 2) { // Algiz-like (trident)
        d = min(d, sdSegment(u, vec2(0.0, -0.76), vec2(0.0, 0.74)));
        d = min(d, sdSegment(u, vec2(0.0, 0.10), vec2(0.48, 0.70)));
        d = min(d, sdSegment(u, vec2(0.0, 0.10), vec2(-0.48, 0.70)));
    } else if (k == 3) { // Gebo + stem
        d = min(d, sdSegment(u, vec2(-0.44, -0.68), vec2(0.44, 0.68)));
        d = min(d, sdSegment(u, vec2(0.44, -0.68), vec2(-0.44, 0.68)));
    } else if (k == 4) { // Tiwaz (spear)
        d = min(d, sdSegment(u, vec2(0.0, -0.76), vec2(0.0, 0.76)));
        d = min(d, sdSegment(u, vec2(0.0, 0.76), vec2(-0.46, 0.24)));
        d = min(d, sdSegment(u, vec2(0.0, 0.76), vec2(0.46, 0.24)));
    } else if (k == 5) { // Raido-like
        d = min(d, sdSegment(u, vec2(-0.30, -0.74), vec2(-0.30, 0.74)));
        d = min(d, sdSegment(u, vec2(-0.30, 0.72), vec2(0.36, 0.28)));
        d = min(d, sdSegment(u, vec2(0.36, 0.28), vec2(-0.30, -0.05)));
        d = min(d, sdSegment(u, vec2(-0.30, -0.05), vec2(0.40, -0.72)));
    } else if (k == 6) { // Sowilo (lightning)
        d = min(d, sdSegment(u, vec2(0.38, 0.74), vec2(-0.36, 0.10)));
        d = min(d, sdSegment(u, vec2(-0.36, 0.10), vec2(0.36, -0.10)));
        d = min(d, sdSegment(u, vec2(0.36, -0.10), vec2(-0.38, -0.74)));
    } else if (k == 7) { // Othala (diamond + legs)
        d = min(d, sdSegment(u, vec2(0.0, 0.74), vec2(0.42, 0.22)));
        d = min(d, sdSegment(u, vec2(0.0, 0.74), vec2(-0.42, 0.22)));
        d = min(d, sdSegment(u, vec2(0.42, 0.22), vec2(-0.40, -0.72)));
        d = min(d, sdSegment(u, vec2(-0.42, 0.22), vec2(0.40, -0.72)));
    } else if (k == 8) { // Hagalaz
        d = min(d, sdSegment(u, vec2(-0.38, -0.74), vec2(-0.38, 0.74)));
        d = min(d, sdSegment(u, vec2(0.38, -0.74), vec2(0.38, 0.74)));
        d = min(d, sdSegment(u, vec2(-0.38, 0.26), vec2(0.38, -0.26)));
    } else if (k == 9) { // Eihwaz
        d = min(d, sdSegment(u, vec2(0.0, -0.74), vec2(0.0, 0.74)));
        d = min(d, sdSegment(u, vec2(0.0, 0.74), vec2(0.44, 0.26)));
        d = min(d, sdSegment(u, vec2(0.0, -0.74), vec2(-0.44, -0.26)));
    } else if (k == 10) { // Dagaz (hourglass)
        d = min(d, sdSegment(u, vec2(-0.40, -0.68), vec2(-0.40, 0.68)));
        d = min(d, sdSegment(u, vec2(0.40, -0.68), vec2(0.40, 0.68)));
        d = min(d, sdSegment(u, vec2(-0.40, 0.68), vec2(0.40, -0.68)));
        d = min(d, sdSegment(u, vec2(-0.40, -0.68), vec2(0.40, 0.68)));
    } else { // Thurisaz (thorn)
        d = min(d, sdSegment(u, vec2(-0.26, -0.74), vec2(-0.26, 0.74)));
        d = min(d, sdSegment(u, vec2(-0.26, 0.36), vec2(0.42, 0.0)));
        d = min(d, sdSegment(u, vec2(0.42, 0.0), vec2(-0.26, -0.36)));
    }
    return d;
}

void drawRunicCircle(vec2 p, float reveal, float t, vec3 baseCol, vec3 accent, float alpha) {
    vec2 q = vec2(p.x, -p.y);
    float r = length(q);
    float ang = (r > 0.0001) ? atan(q.y, q.x) : 0.0;
    float edge = quadEdgeFade(p, 1.0);
    float hEdge = haloEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);

    // Symmetrical angular draw-in from top (+Y) around both sides to bottom (-Y).
    float fromTop = abs(atan(q.x, q.y)) / PI;
    float arcReveal = 1.0 - smoothstep(reveal - 0.08, reveal + 0.02, fromTop);
    float radReveal = smoothstep(0.0, 0.35, reveal);

    // Deep Catacombs obsidian-violet backing disc so runes glow brightly even in daylight.
    float disc = (1.0 - smoothstep(0.75, 0.89, r)) * (0.44 * radReveal);
    float swirl = 0.5 + 0.5 * sin(ang * 3.0 - r * 7.0 + t * 1.6);
    vec3 voidBg = mix(vec3(0.05, 0.02, 0.11), baseCol * 0.22, 0.45 + 0.25 * swirl);
    blendOver(outCol, voidBg, disc);

    // Outward energy ripple every 2.2 s lighting up the seal as it passes.
    float waveR = fract(t / 2.2) * 0.64 + 0.26;
    float wave = exp(-pow((r - waveR) * 14.0, 2.0)) * (1.0 - fract(t / 2.2));
    blendOver(outCol, mix(baseCol, accent, 0.4), wave * 0.36 * radReveal * hEdge);

    // Outer double engraved ring + compass ticks, rotating clockwise.
    float rotOut = ang + t * 0.24;
    float dOuter1 = abs(r - 0.835);
    float dOuter2 = abs(r - 0.660);
    float dInnerRing = abs(r - 0.435);

    // 36 fine radial compass ticks around the outer perimeter.
    float tickAng = mod(rotOut + TAU, TAU / 36.0) - (TAU / 72.0);
    float dTick = max(abs(tickAng) * r - 0.004, abs(r - 0.865) - 0.022);

    // 12 crisp hand-crafted arcane runes in the ring band r = 0.68..0.82.
    float runeLine = 0.0;
    if (r > 0.660 && r < 0.835 && arcReveal > 0.01) {
        float sectorSpan = TAU / 12.0;
        float aMod = mod(rotOut + TAU * 4.0, TAU);
        int sectorIdx = int(floor(aMod / sectorSpan));
        float localA = (aMod - (float(sectorIdx) + 0.5) * sectorSpan);
        vec2 u = vec2(localA * 0.748 / 0.088, (r - 0.748) / 0.066);
        if (abs(u.x) < 1.15 && abs(u.y) < 1.15) {
            float dRune = sdRuneGlyph(u, sectorIdx);
            float runePulse = 0.74 + 0.26 * sin(t * 2.6 - float(sectorIdx) * 0.52);
            runeLine = (exp(-dRune * dRune * 130.0) + exp(-dRune * dRune * 22.0) * 0.45) * runePulse;
        }
    }

    // Counter-rotating inner hexagram (two interlocking equilateral triangles).
    vec2 qi = rot2(-t * 0.30) * q;
    float dTri1 = abs(sdEquilateralTriangle(qi, 0.555));
    float dTri2 = abs(sdEquilateralTriangle(vec2(qi.x, -qi.y), 0.555));
    float dHex = min(dTri1, dTri2);

    // 6 delicate glowing 4-point diamond stars at the hexagram corners (at radius 0.642).
    float a6 = mod(atan(qi.y, qi.x) + PI / 6.0 + TAU, PI / 3.0) - PI / 6.0;
    vec2 vNode = vec2(length(qi) * cos(a6) - 0.642, length(qi) * sin(a6));
    vec2 vnAbs = abs(vNode);
    float nodeStar = max(0.0, 1.0 - (vnAbs.x * 38.0 + vnAbs.y * 12.0))
            + max(0.0, 1.0 - (vnAbs.y * 38.0 + vnAbs.x * 12.0));
    float nodeCore = exp(-dot(vNode, vNode) * 1800.0);
    float nodeGlow = exp(-dot(vNode, vNode) * 280.0) * 0.55;

    float outerRings = (exp(-pow(dOuter1 * 95.0, 2.0)) + exp(-pow(dOuter2 * 95.0, 2.0)) * 0.9) * arcReveal;
    float outerHalo = (exp(-pow(dOuter1 * 24.0, 2.0)) + exp(-pow(dOuter2 * 24.0, 2.0))) * 0.5 * arcReveal * hEdge;
    float ticks = (1.0 - smoothstep(-0.004, 0.006, dTick)) * 0.85 * arcReveal;

    float innerScale = smoothstep(0.05, 0.65, reveal);
    float hexLine = exp(-pow(dHex * 95.0, 2.0)) * innerScale;
    float hexHalo = exp(-pow(dHex * 22.0, 2.0)) * 0.48 * innerScale;
    float innerRing = exp(-pow(dInnerRing * 90.0, 2.0)) * innerScale;

    vec3 brightBase = mix(baseCol, vec3(1.0), 0.55);
    vec3 brightAccent = mix(accent, vec3(1.0), 0.45);

    blendOver(outCol, baseCol, outerHalo + hexHalo * 0.7);
    blendOver(outCol, mix(baseCol, brightBase, 0.7), (outerRings + ticks) * (0.85 + 0.35 * wave));
    blendOver(outCol, mix(baseCol, vec3(1.0), 0.65), runeLine * arcReveal * (0.95 + 0.35 * wave));
    blendOver(outCol, mix(accent, brightAccent, 0.65), (hexLine + innerRing * 0.8) * (0.85 + 0.3 * wave));
    blendOver(outCol, accent, nodeGlow * innerScale);
    blendOver(outCol, vec3(1.0, 0.98, 0.90), min(1.0, nodeStar * 0.85 + nodeCore) * innerScale);

    // Bright spark flares at the two drawing tips while the outer ring traces itself.
    if (reveal > 0.02 && reveal < 0.98) {
        float tipAng = reveal * PI;
        vec2 tipL = vec2(-sin(tipAng), cos(tipAng)) * 0.748;
        vec2 tipR = vec2(sin(tipAng), cos(tipAng)) * 0.748;
        float dTip = min(length(q - tipL), length(q - tipR));
        float tipGlow = exp(-dTip * 18.0);
        blendOver(outCol, vec3(1.0), tipGlow * 0.95);
    }

    outCol.a *= alpha * edge;
    if (outCol.a <= 0.003) {
        discard;
    }
    fragColor = outCol;
}

// One sculpted luminous feather plume from root to tip with graceful arch and pointed tip.
// Returns vec3(signedDistance, uAlong01, signedPerpToSpine).
vec3 sdPlume(vec2 p, vec2 root, vec2 tip, float arch, float maxWidth) {
    vec2 dir = tip - root;
    float len = max(length(dir), 0.001);
    vec2 ax = dir / len;
    vec2 perp = vec2(-ax.y, ax.x);
    vec2 rel = p - root;
    float u = dot(rel, ax) / len;
    float uClamped = clamp(u, 0.0, 1.0);
    // Graceful upward arch along the feather spine.
    float bend = arch * sin(uClamped * PI);
    float v = dot(rel, perp) - bend;
    // Sleek feathered body tapering to a fine luminous plume tip.
    float profile = sin(pow(max(uClamped, 0.0001), 0.64) * PI);
    float halfW = maxWidth * (0.18 * (1.0 - uClamped) + 0.88 * profile);
    float dx = max(-u, u - 1.0) * len;
    float dy = abs(v) - halfW;
    float d = (dx > 0.0) ? length(vec2(dx, max(dy, 0.0))) : dy;
    return vec3(d, uClamped, v);
}

void compositePlume(vec2 w, vec2 root, vec2 tip, float arch, float maxW, float t,
                    vec3 baseCol, vec3 tipCol, float layerShade, inout vec4 outCol) {
    vec3 res = sdPlume(w, root, tip, arch, maxW);
    float d = res.x;
    float u = res.y;
    float v = res.z;

    // Soft luminous outer feather bloom + subtle saturated separation tint (no grey rim over daylight sky).
    float bloom = exp(-max(d, 0.0) * 12.5) * 0.32;
    blendOver(outCol, mix(baseCol, tipCol, u * 0.65), bloom);
    float sepTint = (1.0 - smoothstep(-0.006, 0.014, d)) * 0.16;
    blendOver(outCol, baseCol * 0.72, sepTint);

    // Ethereal softly-feathered plume fill: slightly translucent luminous light!
    float mask = 1.0 - smoothstep(-0.020, 0.012, d);
    if (mask > 0.001) {
        // Rich base color near shoulder -> radiant ivory/tip color along the plume.
        vec3 col = mix(baseCol * layerShade, tipCol, smoothstep(0.14, 0.88, u));
        // Subtle delicate feather barb texture along the vane.
        float barb = 0.5 + 0.5 * sin((u * 26.0 - abs(v) * 18.0) * PI);
        col = mix(col, tipCol, barb * 0.09 * (1.0 - u * 0.4));
        // Luminous central rachis (glowing feather spine) running root-to-tip.
        float spine = exp(-pow(v * 38.0, 2.0)) * (1.0 - u * 0.52);
        // Gentle shimmer wave sweeping outward root-to-tip.
        float shimmer = pow(0.5 + 0.5 * sin(u * 4.5 - t * 3.0), 3.0) * 0.32;
        col = mix(col, vec3(1.0), clamp(spine * 0.58 + shimmer, 0.0, 1.0));
        // Radiant luminous rim along the upper leading edge of the feather.
        float topRim = smoothstep(0.030, 0.0, abs(d)) * smoothstep(-0.02, 0.04, v) * 0.45;
        col += vec3(1.0) * topRim;
        // Soft luminous translucency so the wings feel like ethereal living light, like the Dye rainbow!
        float featherAlpha = mask * mix(0.88, 0.74, u * u);
        blendOver(outCol, min(col, vec3(1.0)), featherAlpha);
    }
}

void drawPetWings(vec2 p, float open, float t, vec3 baseCol, vec3 tipCol, float alpha) {
    // localPos is pre-scaled in UV0 to isotropic coordinates: x in -aspect..aspect, y in -1..1.
    float aspect = 1.75;
    vec2 q = vec2(p.x, -p.y);
    float edge = quadEdgeFade(p, aspect);
    float hEdge = haloEdgeFade(p, aspect);
    vec4 outCol = vec4(0.0);

    // Warm glowing companion aura cradling the pet where the wings meet.
    float rCenter = length(q);
    float breathe = 0.5 + 0.5 * sin(t * 2.4);
    float innerHalo = exp(-pow(rCenter * 2.2, 2.0)) * (0.42 + 0.12 * breathe) * open;
    blendOver(outCol, mix(baseCol, tipCol, 0.45), innerHalo);
    float haloRing = exp(-pow((rCenter - 0.44) * 15.0, 2.0)) * (0.58 + 0.2 * breathe) * open;
    blendOver(outCol, tipCol, haloRing);

    // Mirror horizontally for symmetrical left & right wings.
    vec2 w = vec2(abs(q.x), q.y);
    float openC = clamp(open, 0.0, 1.0);
    // Unfurl smoothly from tucked-in to full wingspan, with a living gentle flap once open.
    float flap = sin(t * 2.4) * 0.055 * smoothstep(0.45, 1.0, openC);
    float foldAngle = (1.0 - openC) * 0.72 - flap;
    vec2 pivot = vec2(0.18, -0.02);
    w = rot2(foldAngle) * (w - pivot) + pivot;
    w.x = pivot.x + (w.x - pivot.x) / max(mix(0.38, 1.0, openC), 0.1);

    // Soft radiant wing aura strictly faded inside the quad boundary.
    float wingGlow = exp(-length((w - vec2(0.78, 0.08)) * vec2(1.05, 1.85)) * 2.6) * 0.34 * openC * hEdge;
    blendOver(outCol, baseCol, wingGlow);

    // Draw back-to-front: graceful angelic/dragon sweep with 7 layered translucent plumes per wing.
    compositePlume(w, vec2(0.22, -0.14), vec2(0.66, -0.60), -0.05, 0.105, t, baseCol, tipCol, 0.78, outCol);
    compositePlume(w, vec2(0.24, -0.08), vec2(0.92, -0.42), -0.02, 0.115, t, baseCol, tipCol, 0.84, outCol);
    compositePlume(w, vec2(0.26, -0.02), vec2(1.16, -0.16),  0.03, 0.125, t, baseCol, tipCol, 0.90, outCol);
    compositePlume(w, vec2(0.26,  0.04), vec2(1.36,  0.14),  0.07, 0.128, t, baseCol, tipCol, 0.95, outCol);
    compositePlume(w, vec2(0.24,  0.10), vec2(1.48,  0.44),  0.11, 0.126, t, baseCol, tipCol, 1.00, outCol);
    compositePlume(w, vec2(0.20,  0.15), vec2(1.44,  0.72),  0.16, 0.118, t, baseCol, tipCol, 1.05, outCol);
    // Upper shoulder covert plume overlapping the root for lush layered plumage.
    compositePlume(w, vec2(0.18,  0.16), vec2(0.92,  0.48),  0.11, 0.112, t, mix(baseCol, tipCol, 0.30), tipCol, 1.08, outCol);

    outCol.a *= alpha * clamp(open * 1.4, 0.0, 1.0) * edge;
    if (outCol.a <= 0.003) {
        discard;
    }
    fragColor = outCol;
}

// One beveled cut kite/lozenge gemstone centered at `center`, oriented along radial angle `ang`.
void compositeCutDiamond(vec2 q, vec2 center, float ang, float halfLen, float halfW,
                         float t, float sheen, vec3 jewelCol, vec3 goldCol, vec3 prismFire,
                         float reveal, inout vec4 outCol) {
    vec2 local = rot2(-ang) * (q - center);
    // Asymmetric kite/diamond proportion: slightly longer pointed outer tip than inner tail.
    float stretch = (local.x >= 0.0) ? halfLen : halfLen * 0.78;
    float dNorm = abs(local.x) / max(stretch, 0.001) + abs(local.y) / max(halfW, 0.001) - 1.0;
    float d = dNorm * min(halfLen, halfW) * 0.72;

    // Soft luminous jewel bloom around each cut gem.
    float bloom = exp(-max(d, 0.0) * 20.0) * 0.45 * reveal;
    blendOver(outCol, mix(jewelCol, goldCol, 0.45), bloom);

    float mask = (1.0 - smoothstep(-0.008, 0.008, d)) * reveal;
    if (mask > 0.001) {
        // 4 crisp beveled crystal facets meeting at the gem's crown ridges.
        float qx = smoothstep(-0.012, 0.012, local.x);
        float qy = smoothstep(-0.012, 0.012, local.y);
        vec3 fTL = mix(jewelCol, vec3(1.0), 0.72);
        vec3 fTR = mix(jewelCol, vec3(0.95, 0.99, 1.0), 0.42);
        vec3 fBL = mix(jewelCol * 0.62, goldCol, 0.20);
        vec3 fBR = mix(jewelCol * 0.45, jewelCol, 0.55);
        vec3 col = mix(mix(fBL, fBR, qx), mix(fTL, fTR, qx), qy);

        // Sparkling central facet ridges + golden bezel rim.
        float ridge = exp(-pow(local.y / max(halfW, 0.001) * 5.0, 2.0)) * 0.45
                + exp(-pow(local.x / max(halfLen, 0.001) * 5.5, 2.0)) * 0.35;
        float rim = exp(-pow(d * 85.0, 2.0));
        float sparkle = 0.5 + 0.5 * sin(t * 3.4 + ang * 2.0);
        col = mix(col, vec3(1.0), clamp(ridge * 0.65, 0.0, 1.0));
        col = mix(col, mix(goldCol, vec3(1.0, 0.98, 0.88), 0.55), rim * 0.92);
        col += mix(vec3(1.0), prismFire, 0.45) * (sheen * 0.70 + sparkle * 0.22);

        blendOver(outCol, min(col, vec3(1.0)), mask * 0.93);
    }
}

void drawGemCrest(vec2 p, float reveal, float t, vec3 jewelCol, vec3 goldCol, float alpha) {
    // localPos is pre-scaled in UV0 to isotropic coordinates: x in -aspect..aspect, y in -1..1.
    float aspect = 1.35;
    vec2 q = vec2(p.x, -p.y);
    float r = length(q);
    float ang = (r > 0.0001) ? atan(q.y, q.x) : 0.0;
    float edge = quadEdgeFade(p, aspect);
    float hEdge = haloEdgeFade(p, aspect);
    vec4 outCol = vec4(0.0);

    float sc = max(mix(0.42, 1.0, reveal), 0.01);
    vec2 qs = q / sc;
    float rs = length(qs);

    // Diagonal prismatic "diamond fire" sheen sweeping across the entire jewel crown every 2.0 s.
    float sweepPos = fract(t * 0.5) * 3.2 - 1.6;
    float sheenCoord = qs.x * 0.68 + qs.y * 0.73;
    float sheen = exp(-pow((sheenCoord - sweepPos) * 7.5, 2.0));
    vec3 prismFire = hue(fract(sheenCoord * 1.2 + t * 0.35));

    // 1. Rich glowing treasure aura cradling the item and illuminating the crystal frame.
    float breathe = 0.5 + 0.5 * sin(t * 2.6);
    float innerAura = exp(-pow(length(qs * vec2(0.86, 1.05)) * 1.75, 2.0)) * (0.58 + 0.10 * breathe) * reveal * hEdge;
    blendOver(outCol, mix(jewelCol, goldCol, 0.28), innerAura);
    float crownGlow = exp(-pow((rs - 0.59) * 5.2, 2.0)) * (0.42 + 0.10 * breathe) * reveal * hEdge;
    blendOver(outCol, jewelCol, crownGlow);

    // 2. Grand sweeping anamorphic treasure starburst (wide horizontal diamond flares + vertical/diagonal beams).
    vec2 aq = abs(qs);
    // Horizontal flare reaches x = +-1.24 so it shines dramatically past full-width items like Enchanted Books!
    float hTip = 1.24;
    float hU = clamp(aq.x / hTip, 0.0, 1.0);
    float hW = max(0.0, (hTip - aq.x) * 0.135 * (1.0 - 0.25 * hU));
    float dHoriz = max(aq.x - hTip, aq.y - hW);

    float vTip = 0.90;
    float vU = clamp(aq.y / vTip, 0.0, 1.0);
    float vW = max(0.0, (vTip - aq.y) * 0.155 * (1.0 - 0.25 * vU));
    float dVert = max(aq.y - vTip, aq.x - vW);

    vec2 dq = abs(rot2(PI * 0.25) * qs);
    vec2 diagP = (dq.x > dq.y) ? dq : dq.yx;
    float diagTip = 0.92;
    float diagU = clamp(diagP.x / diagTip, 0.0, 1.0);
    float diagW = max(0.0, (diagTip - diagP.x) * 0.13 * (1.0 - 0.28 * diagU));
    float dDiag = max(diagP.x - diagTip, diagP.y - diagW);

    float dStar = min(min(dHoriz, dVert), dDiag);
    float starBloom = exp(-max(dStar, 0.0) * 13.0) * 0.56 * reveal * hEdge;
    blendOver(outCol, mix(jewelCol, goldCol, 0.58), starBloom);

    float starMask = (1.0 - smoothstep(-0.012, 0.012, dStar)) * reveal;
    if (starMask > 0.001) {
        bool isH = dHoriz <= dVert && dHoriz <= dDiag;
        bool isV = !isH && dVert <= dDiag;
        float ridgeDist = isH ? aq.y : (isV ? aq.x : diagP.y);
        float alongU = isH ? hU : (isV ? vU : diagU);
        float tipFade = 1.0 - smoothstep(0.55, 0.98, alongU);
        float ridge = exp(-pow(ridgeDist * 28.0, 2.0));
        vec3 baseStar = (isH || isV) ? mix(goldCol, vec3(1.0, 0.99, 0.92), 0.42) : mix(jewelCol, goldCol, 0.58);
        vec3 starCol = mix(baseStar, vec3(1.0), ridge * 0.78);
        starCol += mix(vec3(1.0), prismFire, 0.40) * sheen * 0.72;
        blendOver(outCol, min(starCol, vec3(1.0)), starMask * (0.48 + 0.48 * tipFade));
    }

    // 3. Slowly rotating Open Faceted Octagonal Crystal Crown Ring (r = 0.51..0.65 — completely frames outside the item!).
    float crownRot = t * 0.14;
    vec2 qr = rot2(crownRot) * qs;
    float angR = atan(qr.y, qr.x);
    float dOctOut = sdOctagon(qr, 0.65);
    float dOctIn = sdOctagon(qr, 0.51);
    float dBand = max(dOctOut, -dOctIn);

    // Subtle luminous bezel bloom + whisper of deep jewel contrast so the gold-rimmed crystal pops in daylight too.
    blendOver(outCol, mix(jewelCol, goldCol, 0.35), exp(-max(dBand, 0.0) * 18.0) * 0.52 * reveal * hEdge);
    blendOver(outCol, jewelCol * 0.26, (1.0 - smoothstep(-0.004, 0.022, dBand)) * 0.28 * reveal);

    float bandMask = (1.0 - smoothstep(-0.009, 0.009, dBand)) * reveal;
    if (bandMask > 0.001) {
        // 8 octagonal sides split into beveled outer & inner facets catching orbiting light + diamond fire.
        float sectorIdx = floor((angR + PI + PI / 8.0) / (PI * 0.25));
        float sectorAngle = sectorIdx * (PI * 0.25);
        vec2 facetNorm = vec2(cos(sectorAngle), sin(sectorAngle));
        vec2 lightDir = vec2(cos(t * 1.1 + 0.5), sin(t * 1.1 + 0.5));
        float facetLight = 0.5 + 0.5 * dot(facetNorm, lightDir);
        float facetFire = pow(max(0.0, dot(facetNorm, vec2(cos(-t * 1.65 + 0.3), sin(-t * 1.65 + 0.3)))), 3.5);
        // Subtle angular sheen gradient inside each facet so bright facets never clip to flat solid white.
        float intraFacet = 0.5 + 0.5 * sin((angR - sectorAngle) * 14.0);

        float octMid = sdOctagon(qr, 0.58);
        float bevelSide = smoothstep(-0.012, 0.012, octMid);
        vec3 deepGem = jewelCol * 0.42;
        vec3 brightGem = mix(jewelCol, vec3(0.92, 0.97, 1.0), 0.36);
        vec3 gemCol = mix(deepGem, brightGem, clamp(0.18 + 0.48 * facetLight + 0.22 * bevelSide + 0.12 * intraFacet, 0.0, 1.0));
        gemCol += mix(vec3(0.95, 0.98, 1.0), prismFire, 0.55) * facetFire * (0.28 + 0.18 * intraFacet);

        // Crisp glowing crystal facet creases + warm radiant golden filigree inner/outer rims.
        float sectorDist = abs(mod(angR + PI + PI / 8.0, PI * 0.25) - PI / 8.0) * rs;
        float crease = exp(-pow(abs(octMid) * 105.0, 2.0)) * 0.72
                + exp(-pow(sectorDist * 105.0, 2.0)) * 0.85;
        float rimGlow = exp(-pow(abs(dOctOut) * 66.0, 2.0)) + exp(-pow(abs(dOctIn) * 66.0, 2.0)) * 0.92;
        vec3 warmGold = mix(goldCol, vec3(1.0, 0.96, 0.78), 0.35);
        gemCol = mix(gemCol, mix(warmGold, vec3(1.0), 0.45), clamp(crease * 0.72, 0.0, 1.0));
        gemCol = mix(gemCol, warmGold, clamp(rimGlow, 0.0, 1.0) * 0.95);
        gemCol += mix(vec3(1.0), prismFire, 0.40) * sheen * 0.42;

        float crystalAlpha = clamp(0.84 + 0.10 * facetLight + 0.16 * rimGlow, 0.0, 0.96);
        blendOver(outCol, min(gemCol, vec3(1.0)), bandMask * crystalAlpha);
    }

    // 4. Delicate fine golden filigree accent ring connecting the floating jewels (r = 0.75).
    float dFiligree = abs(rs - 0.75);
    float filLine = exp(-pow(dFiligree * 130.0, 2.0)) * (0.52 + 0.28 * cos(ang * 8.0 - t * 1.4)) * reveal;
    blendOver(outCol, mix(goldCol, vec3(1.0, 0.96, 0.80), 0.35), filLine * 0.82);

    // 5. 8 Cut Floating Faceted Diamonds framing the outside of the crown (4 large cardinal + 4 diagonal).
    // Left & right cardinal gems sit slightly wider (x = +-0.86) in harmony with the horizontal diamond flare.
    float gemPulse = 1.0 + 0.04 * sin(t * 2.8);
    compositeCutDiamond(qs, vec2( 0.86 * gemPulse,  0.0), 0.0,        0.185, 0.105, t, sheen, jewelCol, goldCol, prismFire, reveal, outCol);
    compositeCutDiamond(qs, vec2(-0.86 * gemPulse,  0.0), PI,         0.185, 0.105, t, sheen, jewelCol, goldCol, prismFire, reveal, outCol);
    compositeCutDiamond(qs, vec2( 0.0,  0.76 * gemPulse), PI * 0.5,   0.145, 0.092, t, sheen, jewelCol, goldCol, prismFire, reveal, outCol);
    compositeCutDiamond(qs, vec2( 0.0, -0.76 * gemPulse), -PI * 0.5,  0.145, 0.092, t, sheen, jewelCol, goldCol, prismFire, reveal, outCol);

    float diagR = 0.77 * gemPulse;
    float dOff = diagR * 0.70710678;
    compositeCutDiamond(qs, vec2( dOff,  dOff),  PI * 0.25, 0.115, 0.072, t, sheen, jewelCol, goldCol, prismFire, reveal, outCol);
    compositeCutDiamond(qs, vec2(-dOff,  dOff),  PI * 0.75, 0.115, 0.072, t, sheen, jewelCol, goldCol, prismFire, reveal, outCol);
    compositeCutDiamond(qs, vec2(-dOff, -dOff), -PI * 0.75, 0.115, 0.072, t, sheen, jewelCol, goldCol, prismFire, reveal, outCol);
    compositeCutDiamond(qs, vec2( dOff, -dOff), -PI * 0.25, 0.115, 0.072, t, sheen, jewelCol, goldCol, prismFire, reveal, outCol);

    outCol.a *= alpha * edge;
    if (outCol.a <= 0.003) {
        discard;
    }
    fragColor = outCol;
}

void drawHeart(vec2 p, vec3 col, float alpha) {
    // Analytical heart SDF (IQ), mapped cleanly into localPos -1..1.
    vec2 h = vec2(abs(p.x) * 0.92, (-p.y + 0.52) * 0.88);
    float d;
    if (h.y + h.x > 1.0) {
        d = length(h - vec2(0.25, 0.75)) - 0.35355339;
    } else {
        d = min(length(h - vec2(0.0, 1.0)), length(h - 0.5 * max(h.x + h.y, 0.0))) * sign(h.x - h.y);
    }
    float edge = quadEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);
    // Luminous soft rosy halo (pure light, no dark outline).
    blendOver(outCol, mix(col, vec3(1.0), 0.18), exp(-max(d, 0.0) * 5.5) * 0.58 * edge);

    float fill = 1.0 - smoothstep(-0.05, 0.04, d);
    if (fill > 0.001) {
        vec3 inner = mix(col * 0.95, mix(col, vec3(1.0), 0.55), smoothstep(0.45, -0.35, p.y));
        float spec = 1.0 - smoothstep(0.06, 0.25, length(p - vec2(-0.26, -0.22)));
        inner = mix(inner, vec3(1.0), spec * 0.80);
        blendOver(outCol, inner, fill * 0.93);
    }
    outCol.a *= alpha * edge;
    if (outCol.a <= 0.003) {
        discard;
    }
    fragColor = outCol;
}

void main() {
    vec2 p = localPos;
    float param = float(shape.y) / 1000.0;
    float t = float(extra.x) / 1000.0;
    vec4 base = vertexColor * ColorModulator;

    if (shape.x == 5) {
        drawSlayerCrest(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 6) {
        drawRunicCircle(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 7) {
        drawPetWings(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 8) {
        drawGemCrest(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 9) {
        drawHeart(p, base.rgb, base.a);
        return;
    }

    float a;
    if (shape.x == 0) {
        float k = max(0.0, 1.0 - length(p));
        a = k * k * (0.55 + 0.45 * k);
    } else if (shape.x == 1) {
        float width = max(param, 0.01);
        float d = abs(length(p) - (1.0 - width)) / width;
        float k = max(0.0, 1.0 - d);
        a = k * k;
    } else if (shape.x == 2) {
        float along = clamp(p.x, 0.0, 1.0);
        float across = 1.0 - smoothstep(0.0, 1.0, abs(p.y));
        float root = smoothstep(0.0, 0.15, along);
        a = across * root * (1.0 - along) * (1.0 - along);
    } else if (shape.x == 4) {
        float width = 0.3;
        float across = (length(p) - (1.0 - width)) / width;
        float band = smoothstep(0.0, 0.15, across) * (1.0 - smoothstep(0.85, 1.0, across));
        float along = atan(-p.y, -p.x) / 3.14159265;
        // Faded out at both feet rather than cut off where the arc meets its own middle line.
        float shown = (1.0 - smoothstep(param - 0.025, param, along)) * smoothstep(0.0, 0.1, along)
                * (1.0 - smoothstep(0.9, 1.0, along));
        vec4 color = base;
        color.rgb *= hue(0.78 * (1.0 - clamp(across, 0.0, 1.0)));
        color.a *= band * shown;
        if (color.a <= 0.003) {
            discard;
        }
        fragColor = color;
        return;
    } else {
        vec2 q = abs(p);
        float star = max(0.0, 1.0 - (q.x * 7.0 + q.y)) + max(0.0, 1.0 - (q.y * 7.0 + q.x));
        float core = max(0.0, 1.0 - length(p) * 2.6);
        a = min(1.0, star * 0.85 + core * core);
    }

    vec4 color = base;
    color.a *= a;
    if (color.a <= 0.003) {
        discard;
    }
    fragColor = color;
}
