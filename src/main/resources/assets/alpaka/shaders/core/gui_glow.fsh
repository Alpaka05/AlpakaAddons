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
//   7 pet_wings      - symmetrical layered guardian wings that unfurl and breathe in rarity color
//   8 treasure_crown - golden treasure-chest sunburst rays and a floating jeweled crown above the item
//   9 heart          - crisp glowing taming heart particle for pets
//  10 coin           - 3D-spinning gleaming gold coin particle for valuable drops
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

// Golden treasure-chest sunburst rays fanning behind the item + a sculpted luminous jeweled
// royal crown floating cleanly above it (visible even over full-size items like Enchanted Books).
void drawTreasureCrown(vec2 p, float reveal, float t, vec3 goldCol, vec3 jewelCol, float alpha) {
    // localPos is pre-scaled in UV0 to isotropic coordinates: x in -aspect..aspect, y in -1..1.
    float aspect = 1.35;
    vec2 q = vec2(p.x, -p.y);
    float r = length(q);
    float ang = (r > 0.0001) ? atan(q.y, q.x) : 0.0;
    float edge = quadEdgeFade(p, aspect);
    float hEdge = haloEdgeFade(p, aspect);
    vec4 outCol = vec4(0.0);

    float breathe = 0.5 + 0.5 * sin(t * 2.4);
    float sc = max(mix(0.45, 1.0, reveal), 0.01);

    // 1. Warm golden treasure-chest radiance cradling the item & sweeping wide behind it.
    float rEllip = length(q * vec2(0.76, 1.02));
    float warmAura = exp(-pow(rEllip * 1.85, 2.0)) * (0.58 + 0.10 * breathe) * reveal * hEdge;
    blendOver(outCol, mix(goldCol, vec3(1.0, 0.88, 0.42), 0.35), warmAura);
    // Subtle rarity-colored magic shimmer woven into the inner treasure glow.
    float rareHalo = exp(-pow((rEllip - 0.38) * 3.8, 2.0)) * 0.28 * reveal * hEdge;
    blendOver(outCol, jewelCol, rareHalo);

    // 2. Volumetric golden treasure-chest god-rays (soft rotating light fan spreading wide past the item).
    float ray1 = pow(0.5 + 0.5 * cos(ang * 10.0 - t * 0.28), 3.2);
    float ray2 = pow(0.5 + 0.5 * cos(ang * 6.0 + t * 0.19 + 0.7), 2.5);
    float rays = (ray1 * 0.72 + ray2 * 0.42);
    float rayReach = smoothstep(0.16, 0.42, rEllip) * (1.0 - smoothstep(0.48, 0.94, rEllip));
    float rayBright = rays * rayReach * (0.52 + 0.10 * breathe) * reveal * hEdge;
    blendOver(outCol, mix(goldCol, vec3(1.0, 0.97, 0.80), 0.50), rayBright);

    // Wide horizontal sunlit flare peeking warmly past the left and right sides of the item.
    float hFlare = exp(-abs(q.y) * 9.5) * exp(-abs(q.x) * 1.45) * (0.52 + 0.10 * breathe) * reveal * hEdge;
    blendOver(outCol, mix(goldCol, vec3(1.0, 0.98, 0.88), 0.55), hFlare);

    // 3. Sculpted Luminous Royal Treasure Crown floating cleanly ABOVE the item (y in ~0.46..0.87).
    // Positioned high enough that the entire circlet and all 3 rarity jewels clear tall items like
    // Enchanted Books, while staying strictly inside quadEdgeFade (< 0.89).
    float bob = sin(t * 2.4) * 0.015 * reveal;
    float rise = (1.0 - reveal) * 0.14;
    vec2 cp = (q - vec2(0.0, 0.50 + bob - rise)) / sc;
    // Crown spans local y in [-0.02 .. +0.34], gracefully flaring wider from base (0.36) to tips (0.49).
    float hNorm = clamp((cp.y + 0.02) / 0.32, 0.0, 1.0);
    float crownHalfW = mix(0.36, 0.49, pow(hNorm, 0.85));
    float u = cp.x / max(crownHalfW, 0.001);
    float au = abs(u);

    // Curved base circlet hugging the top of the item gently downward toward the sides.
    float yBot = -0.02 - 0.032 * u * u;

    // 5 regal gracefully-curved spires with smooth scalloped concave arches between them:
    // tall center spire (u=0), two mid spires (|u|=0.50), two outer swept spires (|u|=0.93).
    float sCenter = 0.255 * pow(max(0.0, 1.0 - au / 0.36), 1.65);
    float sMid = 0.198 * pow(max(0.0, 1.0 - abs(au - 0.50) / 0.31), 1.65);
    float sOuter = 0.160 * pow(max(0.0, 1.0 - abs(au - 0.93) / 0.24), 1.55);
    float yTop = yBot + 0.095 + max(sCenter, max(sMid, sOuter));

    // Signed distance to the sculpted crown body.
    float dSide = (au - 1.0) * crownHalfW;
    float dVert = max(yBot - cp.y, cp.y - yTop);
    float dCrown = max(dSide, dVert);

    // 5 luminous golden crown orbs perched atop the 5 spire tips.
    vec2 tipC = vec2(0.0,   -0.02 + 0.095 + 0.255 + 0.019);
    vec2 tipM = vec2(0.50 * mix(0.36, 0.49, pow(0.84, 0.85)), -0.02 - 0.032 * 0.25 + 0.095 + 0.198 + 0.016);
    vec2 tipO = vec2(0.93 * mix(0.36, 0.49, pow(0.68, 0.85)), -0.02 - 0.032 * 0.86 + 0.095 + 0.160 + 0.014);
    float dOrbC = length(cp - tipC) - 0.029;
    float dOrbM = length(vec2(abs(cp.x), cp.y) - tipM) - 0.024;
    float dOrbO = length(vec2(abs(cp.x), cp.y) - tipO) - 0.021;
    float dOrbs = min(dOrbC, min(dOrbM, dOrbO));

    float dWholeCrown = min(dCrown, dOrbs);

    // Radiant golden bloom around the crown + subtle warm bronze depth rim so it reads crisply on bright sky.
    float crownBloom = exp(-max(dWholeCrown, 0.0) * 14.0) * (0.55 + 0.12 * breathe) * reveal * hEdge;
    blendOver(outCol, mix(goldCol, vec3(1.0, 0.90, 0.50), 0.35), crownBloom);
    float crownRim = (1.0 - smoothstep(-0.004, 0.019, dWholeCrown)) * 0.36 * reveal;
    blendOver(outCol, vec3(0.30, 0.15, 0.02), crownRim);

    // Sweeping metallic glint gliding across the gold crown every 2.2 s.
    float sweepX = fract(t * 0.45) * 2.2 - 1.1;
    float crownGlint = exp(-pow((cp.x * 1.15 - cp.y * 0.65 - sweepX) * 6.5, 2.0));

    // Fill the sculpted golden crown body with rich 3D cylindrical gold shading + filigree bands.
    float crownMask = (1.0 - smoothstep(-0.009, 0.009, dCrown)) * reveal;
    if (crownMask > 0.001) {
        // Cylindrical highlight: brightest slightly left-of-center, rich burnished amber toward edges.
        float cyl = 0.55 + 0.45 * cos((u + 0.18) * 2.1);
        float bandH = cp.y - yBot;
        vec3 deepGold = vec3(0.76, 0.44, 0.07);
        vec3 midGold = goldCol;
        vec3 brightGold = vec3(1.0, 0.97, 0.76);
        vec3 col = mix(deepGold, midGold, clamp(cyl * 0.85 + 0.15, 0.0, 1.0));
        col = mix(col, brightGold, pow(clamp(cyl, 0.0, 1.0), 2.5) * 0.55);

        // Embossed lower circlet trim + raised upper band molding line.
        float botTrim = 1.0 - smoothstep(0.010, 0.024, abs(bandH - 0.014));
        float midTrim = 1.0 - smoothstep(0.007, 0.020, abs(bandH - 0.094));
        float topRim = smoothstep(0.024, 0.0, abs(cp.y - yTop));
        col = mix(col, brightGold, clamp(botTrim * 0.55 + midTrim * 0.65 + topRim * 0.75, 0.0, 1.0));

        // Subtle vertical sculpted flute highlight running up each spire ridge.
        float ridgeC = exp(-pow(u * 14.0, 2.0));
        float ridgeM = exp(-pow((au - 0.50) * 14.0, 2.0));
        float ridgeO = exp(-pow((au - 0.93) * 14.0, 2.0));
        float spireRidge = max(ridgeC, max(ridgeM, ridgeO)) * smoothstep(0.08, 0.21, bandH);
        col = mix(col, brightGold, spireRidge * 0.48);

        // Specular glint sweep across the gold.
        col += vec3(1.0, 0.99, 0.90) * crownGlint * 0.65;
        blendOver(outCol, min(col, vec3(1.0)), crownMask * 0.95);
    }

    // Fill the 5 glowing golden tip orbs with bright specular dots.
    float orbMask = (1.0 - smoothstep(-0.008, 0.008, dOrbs)) * reveal;
    if (orbMask > 0.001) {
        vec3 orbCol = mix(goldCol, vec3(1.0, 0.99, 0.90), 0.72) + vec3(1.0) * crownGlint * 0.4;
        blendOver(outCol, min(orbCol, vec3(1.0)), orbMask * 0.96);
    }

    // Embedded Glowing Rarity Jewels set into the crown's front circlet!
    // Center faceted diamond jewel (colored in the drop's rarity color) with burnished gold bezel.
    vec2 jCenter = cp - vec2(0.0, 0.028);
    float dJewelC = (abs(jCenter.x) / 0.052 + abs(jCenter.y) / 0.058 - 1.0) * 0.039;
    blendOver(outCol, vec3(0.45, 0.24, 0.04), (1.0 - smoothstep(-0.002, 0.012, dJewelC)) * 0.55 * reveal);
    blendOver(outCol, jewelCol, exp(-max(dJewelC, 0.0) * 28.0) * 0.68 * reveal);
    float jMaskC = (1.0 - smoothstep(-0.006, 0.006, dJewelC)) * reveal;
    if (jMaskC > 0.001) {
        float fac = smoothstep(-0.01, 0.01, jCenter.y - jCenter.x * 0.4);
        vec3 jCol = mix(jewelCol * 0.55, mix(jewelCol, vec3(1.0), 0.65), 0.35 + 0.65 * fac);
        float spec = 1.0 - smoothstep(0.007, 0.022, length(jCenter - vec2(-0.014, 0.016)));
        jCol = mix(jCol, vec3(1.0), spec * 0.85) + vec3(1.0) * crownGlint * 0.45;
        blendOver(outCol, min(jCol, vec3(1.0)), jMaskC * 0.98);
    }

    // Two flanking oval rarity jewels on left and right of the circlet.
    vec2 jSide = vec2(abs(cp.x) - 0.195, cp.y - 0.018);
    float dJewelS = length(jSide * vec2(1.0, 1.18)) - 0.033;
    blendOver(outCol, vec3(0.45, 0.24, 0.04), (1.0 - smoothstep(-0.002, 0.010, dJewelS)) * 0.50 * reveal);
    blendOver(outCol, jewelCol, exp(-max(dJewelS, 0.0) * 32.0) * 0.58 * reveal);
    float jMaskS = (1.0 - smoothstep(-0.006, 0.006, dJewelS)) * reveal;
    if (jMaskS > 0.001) {
        vec3 jCol = mix(jewelCol * 0.60, mix(jewelCol, vec3(1.0), 0.60), smoothstep(-0.022, 0.022, jSide.y));
        float spec = 1.0 - smoothstep(0.005, 0.015, length(jSide - vec2(-0.009, 0.011)));
        jCol = mix(jCol, vec3(1.0), spec * 0.85) + vec3(1.0) * crownGlint * 0.40;
        blendOver(outCol, min(jCol, vec3(1.0)), jMaskS * 0.96);
    }

    outCol.a *= alpha * edge;
    if (outCol.a <= 0.003) {
        discard;
    }
    fragColor = outCol;
}

// 3D-spinning gleaming SkyBlock Gold Coin particle (param 0..1000 -> spin angle 0..TAU).
void drawCoin(vec2 p, float spin01, vec3 goldCol, float alpha) {
    float spin = spin01 * TAU;
    float c = cos(spin);
    float w = max(0.15, abs(c));
    float sgn = (c >= 0.0) ? 1.0 : -1.0;
    float edge = quadEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);

    // Subtle 3D coin rim thickness offset when viewed at an angle.
    float rimShift = 0.13 * (1.0 - w) * sgn;
    vec2 pFront = vec2(p.x / w, p.y);
    vec2 pSide = vec2((p.x - rimShift) / w, p.y);
    float dFront = length(pFront) - 0.72;
    float dSide = length(pSide) - 0.72;

    // Warm golden glow halo + subtle warm bronze outer rim so coins stay crisp on bright sky.
    float glow = exp(-max(min(dFront, dSide), 0.0) * 5.0) * 0.48 * edge;
    blendOver(outCol, mix(goldCol, vec3(1.0, 0.90, 0.45), 0.35), glow);
    float coinBorder = (1.0 - smoothstep(-0.02, 0.09, min(dFront, dSide))) * 0.42;
    blendOver(outCol, vec3(0.42, 0.22, 0.03), coinBorder);

    // 3D coin edge thickness in rich burnished gold.
    float sideMask = 1.0 - smoothstep(-0.06, 0.06, dSide);
    if (sideMask > 0.001) {
        vec3 sideCol = mix(vec3(0.58, 0.30, 0.03), goldCol * 0.85, 0.5 + 0.5 * (-p.y));
        blendOver(outCol, sideCol, sideMask * 0.94);
    }

    // Gleaming front face of the coin.
    float frontMask = 1.0 - smoothstep(-0.06, 0.06, dFront);
    if (frontMask > 0.001) {
        float rf = length(pFront);
        // Specular flash strongest as the coin turns toward the camera.
        float flash = pow(abs(c), 2.5);
        float grad = 0.5 + 0.5 * (-pFront.y * 0.7 - pFront.x * 0.5);
        vec3 face = mix(vec3(0.84, 0.50, 0.06), vec3(1.0, 0.94, 0.58), clamp(grad * 0.75 + flash * 0.30, 0.0, 1.0));

        // Embossed inner mint ring + tiny bright 4-point diamond stamp in the center.
        float innerRim = 1.0 - smoothstep(0.03, 0.09, abs(rf - 0.52));
        float stamp = 1.0 - smoothstep(0.0, 0.07, (abs(pFront.x) + abs(pFront.y)) - 0.24);
        face = mix(face, vec3(1.0, 0.98, 0.82), clamp(innerRim * 0.55 + stamp * 0.50, 0.0, 1.0));

        // Diagonal glint highlight across the spinning face.
        float glint = exp(-pow((pFront.x + pFront.y - (c * 0.6)) * 4.5, 2.0)) * (0.45 + 0.55 * flash);
        face += vec3(1.0, 0.99, 0.92) * glint * 0.75;

        blendOver(outCol, min(face, vec3(1.0)), frontMask * 0.96);
    }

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
        drawTreasureCrown(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 9) {
        drawHeart(p, base.rgb, base.a);
        return;
    } else if (shape.x == 10) {
        drawCoin(p, param, base.rgb, base.a);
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
