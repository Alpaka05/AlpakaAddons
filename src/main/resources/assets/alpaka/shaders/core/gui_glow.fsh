#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 localPos;
layout(location = 2) flat in ivec2 shape;
layout(location = 3) flat in ivec2 extra;
layout(location = 4) flat in vec3 accentColor;

layout(location = 0) out vec4 fragColor;

const float PI = 3.14159265;
const float TAU = 6.28318530;

// Soft and sculpted shapes of light for the GUI, each from one quad (see GlowRenderState):
//   0  glow            - a disc fading from the middle out, localPos in -1..1
//   1  ring            - a soft ring at the edge of that disc, the parameter its width
//   2  ray             - a spoke, localPos.x 0 at its root to 1 at its tip, localPos.y -1..1 across
//   3  sparkle         - a four-pointed star with a bright core, localPos in -1..1
//   4  rainbow         - an arc of rainbow bands over the top of a disc (Dyes)
//   6  runic_circle    - rotating arcane dungeon magic circle with crisp runes and hexagram
//   7  pet_wings       - sculpted ethereal seraphic wings that unfurl and breathe in rarity color
//   8  comet           - curved luminous shooting star / comet tail for valuable drops
//   9  heart           - crisp glowing taming heart particle for pets
//  10  slayer_orrery   - Enderman: 3D tilted astral gyroscope rings with comets (far + near halves)
//  11  slayer_claw     - Wolf: three jagged glowing claw tears raked diagonally behind the item
//  12  slayer_inferno  - Blaze: sculpted luminous swirling hellfire plumes & molten ember halo
//  13  slayer_web      - Spider: shimmering crimson-silver catenary spiderweb with venom dewdrops
//  14  slayer_bloodmoon- Vampire: textured crimson blood moon with craters, corona & gothic mist
//  15  slayer_necrotic - Zombie: haunted emerald crypt mist & rising spectral ectoplasm aura
//  16  bat             - Vampire: animated flapping gothic bat silhouette with scarlet rim glow
//  17  ghoul           - Zombie: rising undulating green spectral ghoul/wraith spirit
vec3 hue(float h) {
    vec3 k = clamp(abs(fract(h + vec3(1.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
    return mix(vec3(1.0), k, 0.85);
}

mat2 rot2(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat2(c, -s, s, c);
}

float wrapAngle(float a) {
    return mod(a + PI + TAU * 8.0, TAU) - PI;
}

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(vec2 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * vnoise(p);
        p = p * 2.03 + vec2(1.7, 9.2);
        a *= 0.5;
    }
    return s / 0.9375;
}

float gauss(float d, float w) {
    float k = d / max(w, 0.0001);
    return exp(-k * k);
}

// Deep saturated shadow shade of a slayer color so bright light stays crisp against a noon sky.
vec3 deepOf(vec3 c) {
    return c * 0.20 + vec3(0.025, 0.015, 0.035);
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

// Luminous additive-feel light lift that stays clean against both bright sky and dark night.
void blendGlow(inout vec4 dst, vec3 srcRgb, float srcA) {
    float a = clamp(srcA, 0.0, 1.0);
    if (a <= 0.0001) {
        return;
    }
    float outA = 1.0 - (1.0 - dst.a) * (1.0 - a);
    vec3 mixed = dst.rgb * dst.a * (1.0 - a * 0.55) + srcRgb * a;
    dst.rgb = clamp(mixed / max(outA, 0.0001), 0.0, 1.0);
    dst.a = outA;
}

void finish(vec4 outCol, float alpha) {
    outCol.a *= alpha;
    if (outCol.a <= 0.003) {
        discard;
    }
    fragColor = outCol;
}

float sdSegment(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a;
    vec2 ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 0.00001), 0.0, 1.0);
    return length(pa - ba * h);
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

float ellipseDist(vec2 e, float a, float b) {
    vec2 k = vec2(e.x / max(a, 0.001), e.y / max(b, 0.001));
    float lk = max(length(k), 0.0001);
    vec2 g = vec2(e.x / max(a * a, 0.0001), e.y / max(b * b, 0.0001)) / lk;
    return (lk - 1.0) / max(length(g), 0.0001);
}

// Smoothly fades any fragment to 0 before the quad edge so no rectangular clipping ever shows.
float quadEdgeFade(vec2 p, float aspect) {
    float ex = abs(p.x) / max(aspect, 0.001);
    float ey = abs(p.y);
    return (1.0 - smoothstep(0.88, 0.99, ex)) * (1.0 - smoothstep(0.88, 0.99, ey));
}

// Earlier smooth falloff for wide ambient halos so glow never hints at the quad box at night.
float haloEdgeFade(vec2 p, float aspect) {
    float ex = abs(p.x) / max(aspect, 0.001);
    float ey = abs(p.y);
    return (1.0 - smoothstep(0.68, 0.95, ex)) * (1.0 - smoothstep(0.68, 0.95, ey));
}

// ============================================================================
// 10. ENDERMAN SLAYER: ASTRAL ORRERY
// Three tilted 3D gyroscope rings of void-violet & orchid light turning around
// the Judgement Core with racing comets. front=0 draws behind the item,
// front=1 draws the near halves genuinely over the 3D item.
// ============================================================================
void drawSlayerOrrery(vec2 p, float reveal, float t, int front, vec3 accent, vec3 hot, float alpha) {
    vec2 q = vec2(p.x, -p.y);
    float edge = quadEdgeFade(p, 1.0);
    float hEdge = haloEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);
    vec3 deep = deepOf(accent);
    vec3 white = vec3(1.0);
    float r = length(q);
    bool isFront = (front == 1);
    float rv = clamp(reveal, 0.0, 1.0);

    if (!isFront) {
        // Deep void nebula behind the item flecked with swirling violet-pink stardust.
        float neb = fbm(rot2(t * 0.12) * q * 3.8 + 2.0);
        blendOver(outCol, deep, (1.0 - smoothstep(0.24, 0.68, r)) * 0.54 * rv * hEdge);
        blendOver(outCol, accent, exp(-r * r * 6.5) * (0.30 + 0.36 * neb) * rv * hEdge);
        // Astral 8-point star behind the item core.
        vec2 aq = abs(rot2(0.785) * q);
        float rays = max(0.0, 1.0 - (aq.x * 1.40 + aq.y * 52.0)) + max(0.0, 1.0 - (aq.y * 1.40 + aq.x * 52.0));
        vec2 bq = abs(q);
        float crossRays = max(0.0, 1.0 - (bq.x * 1.10 + bq.y * 38.0)) + max(0.0, 1.0 - (bq.y * 1.10 + bq.x * 38.0));
        float twinkle = 0.85 + 0.15 * sin(t * 2.3);
        blendGlow(outCol, mix(hot, white, 0.52), clamp(rays * 0.58 + crossRays * 0.92, 0.0, 1.0) * twinkle * rv);
        blendGlow(outCol, mix(hot, white, 0.62), exp(-r * r * 36.0) * 0.85 * rv);
    }

    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float grow = clamp(reveal * 1.25 - fi * 0.12, 0.0, 1.0);
        grow = 1.0 - pow(max(1.0 - grow, 0.0001), 3.0);
        if (grow <= 0.001) {
            continue;
        }
        float R = (i == 0 ? 0.61 : (i == 1 ? 0.70 : 0.54)) * mix(0.30, 1.0, grow);
        float m = (i == 0 ? 0.31 : (i == 1 ? 0.23 : 0.43)) + 0.05 * sin(t * 0.6 + fi * 2.0);
        float phi = (i == 0 ? 0.36 : (i == 1 ? -0.74 : 1.44)) + t * (i == 1 ? -0.22 : 0.16 + 0.05 * fi);
        float cp = cos(phi);
        float sp = sin(phi);
        vec2 e = vec2(cp * q.x + sp * q.y, -sp * q.x + cp * q.y);
        float a = R;
        float b = R * m;
        float d = ellipseDist(e, a, b);
        float th = atan(e.y / max(b, 0.001), e.x / max(a, 0.001));
        float nearW = smoothstep(0.15, -0.15, sin(th));
        float sideW = isFront ? nearW : 1.0 - nearW;
        float speed = (i == 1) ? -1.28 : 1.05 + 0.30 * fi;
        float thb = fi * 2.1 + t * speed;
        if (sideW > 0.002) {
            float dth = speed > 0.0 ? mod(thb - th, TAU) : mod(th - thb, TAU);
            float tail = exp(-dth * 0.85);
            float depthShade = mix(0.62, 1.0, nearW);
            blendOver(outCol, deep, gauss(d, 0.036) * 0.42 * sideW * grow);
            blendGlow(outCol, accent, gauss(d, 0.032) * (0.48 + 0.45 * tail) * depthShade * sideW * grow);
            float line = gauss(d, 0.009);
            vec3 lc = mix(mix(accent, white, 0.42), mix(hot, white, 0.62), tail);
            blendGlow(outCol, lc, clamp(line * (0.78 + 0.62 * tail), 0.0, 1.0) * depthShade * sideW * grow);
        }
        vec2 bp = vec2(a * cos(thb), b * sin(thb));
        vec2 bw = vec2(cp * bp.x - sp * bp.y, sp * bp.x + cp * bp.y);
        float bNear = smoothstep(0.15, -0.15, sin(thb));
        float bSide = isFront ? bNear : 1.0 - bNear;
        if (bSide > 0.002) {
            vec2 dv = q - bw;
            vec2 av = abs(dv);
            float bead = exp(-dot(dv, dv) * 850.0) + exp(-dot(dv, dv) * 105.0) * 0.65;
            float spark = max(0.0, 1.0 - (av.x * 15.0 + av.y * 75.0)) + max(0.0, 1.0 - (av.y * 15.0 + av.x * 75.0));
            blendGlow(outCol, mix(hot, white, 0.65), clamp(bead + spark * 0.78, 0.0, 1.0) * mix(0.65, 1.0, bNear) * bSide * grow);
        }
    }

    finish(outCol, alpha * edge);
}

// ============================================================================
// 11. WOLF SLAYER: PACKMASTER CLAW (BEAST REND)
// Three curved, ragged glowing werewolf claw tears raked diagonally across
// behind the Overflux Capacitor in icy wolf cyan & white-hot cores.
// ============================================================================
vec3 clawTear(vec2 s, float off, float shift, float L, float wMax, float curve, float seed) {
    s -= vec2(shift, off);
    float u = clamp(s.x / L, -1.0, 1.0);
    float yc = curve * (1.0 - u * u);
    float w = wMax * pow(max(1.0 - u * u, 0.0001), 0.65) * (1.0 - 0.36 * u);
    float side = (s.y - yc < 0.0) ? 1.0 : 0.0;
    w *= 0.78 + 0.44 * vnoise(vec2(s.x * 26.0 + seed * 13.0, side * 5.0 + seed));
    return vec3(max(abs(s.y - yc) - w, abs(s.x) - L), s.x / L, w);
}

vec3 clawLayout(int i) {
    if (i == 0) return vec3(-0.30, 0.05, 0.76);
    if (i == 1) return vec3( 0.00,-0.05, 0.90);
    return vec3(0.30, 0.06, 0.74);
}

void drawSlayerClaw(vec2 p, float rake, float t, vec3 accent, vec3 hot, float alpha) {
    vec2 q = vec2(p.x, -p.y);
    float edge = quadEdgeFade(p, 1.0);
    float hEdge = haloEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);
    vec3 deep = deepOf(accent);
    vec3 white = vec3(1.0);
    // Raked from upper right down to lower left like a wolf paw strike.
    vec2 dirS = normalize(vec2(-0.62, -0.78));
    vec2 perS = vec2(-dirS.y, dirS.x);
    vec2 s = vec2(dot(q, dirS), dot(q, perS));
    float throb = 0.84 + 0.16 * sin(t * 3.2);

    float dMin = 10.0;
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        vec3 lay = clawLayout(i);
        vec3 c = clawTear(s, lay.x, lay.y, lay.z, 0.104, 0.13, fi);
        float pr = clamp((rake - fi * 0.10) / 0.70, 0.0, 1.0);
        pr = 1.0 - pow(max(1.0 - pr, 0.0001), 3.0);
        float head = -1.0 + 2.0 * pr;
        dMin = min(dMin, max(c.x, (c.y - head) * lay.z));
    }
    float outside = max(dMin, 0.0);
    // Crisp arctic shadow cushion behind the tears so bright frost cyan pops on blue sky!
    blendOver(outCol, deep * 0.95, exp(-outside * 9.5) * 0.56 * hEdge * smoothstep(0.0, 0.2, rake));
    blendGlow(outCol, accent, (exp(-outside * 19.0) * 0.78 + exp(-outside * 6.0) * 0.24) * throb * hEdge);

    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        vec3 lay = clawLayout(i);
        vec3 c = clawTear(s, lay.x, lay.y, lay.z, 0.104, 0.13, fi);
        float pr = clamp((rake - fi * 0.10) / 0.70, 0.0, 1.0);
        pr = 1.0 - pow(max(1.0 - pr, 0.0001), 3.0);
        float head = -1.0 + 2.0 * pr;
        float d = max(c.x, (c.y - head) * lay.z);
        float body = 1.0 - smoothstep(-0.006, 0.004, d);
        if (body > 0.001) {
            float k = clamp(-d / max(c.z, 0.004), 0.0, 1.0);
            float flow = fbm(vec2(c.y * 6.0 - t * 2.2, k * 2.5 + fi * 3.0));
            vec3 col = mix(mix(hot, white, 0.42), accent, smoothstep(0.0, 0.35, k));
            col = mix(col, deep * 1.45 + accent * 0.32, smoothstep(0.45, 0.85, flow) * smoothstep(0.2, 0.5, k) * 0.65);
            col = mix(col, white, smoothstep(0.76, 0.96, k) * 0.90);
            blendOver(outCol, col, body * 0.97);
        }
        if (pr > 0.0 && pr < 1.0) {
            vec2 tipS = vec2(head * lay.z + lay.y, lay.x + 0.13 * (1.0 - head * head));
            float dt = length(s - tipS);
            blendGlow(outCol, white, exp(-dt * dt * 380.0) * (1.0 - pr * 0.5));
        }
    }

    finish(outCol, alpha * edge);
}

// ============================================================================
// 12, 18, 19. BLAZE SLAYER: THREE DEMONFIRE (DÄMONENFEUER) CONCEPTS
// Shared rotated 5-octave fluid FBM + charred-obsidian-to-blood-crimson-to-molten-gold
// demonic hellfire palette & volcanic magma-fissure helper.
// ============================================================================
float fbmFire(vec2 p) {
    float s = 0.0;
    float a = 0.52;
    const mat2 m = mat2(0.80, -0.60, 0.60, 0.80);
    for (int i = 0; i < 5; i++) {
        s += a * vnoise(p);
        p = m * p * 2.04 + vec2(1.73, 9.17);
        a *= 0.50;
    }
    return s / 1.0075;
}

// Ridged turbulence for jagged licking flame tongues and volcanic obsidian lava fissures.
float fbmRidged(vec2 p) {
    float s = 0.0;
    float a = 0.55;
    const mat2 m = mat2(0.80, -0.60, 0.60, 0.80);
    for (int i = 0; i < 4; i++) {
        float n = 1.0 - abs(vnoise(p) * 2.0 - 1.0);
        s += a * n * n;
        p = m * p * 2.12 + vec2(4.13, 2.71);
        a *= 0.48;
    }
    return s / 1.04;
}

// Rich Demonic Hellfire ramp: charred obsidian smoke -> dark blood crimson -> blazing scarlet
// -> molten volcanic orange -> incandescent gold core (only at the very hottest veins!).
vec3 demonFireRamp(float T) {
    vec3 c0 = vec3(0.06, 0.008, 0.014); // charred abyssal smoke
    vec3 c1 = vec3(0.45, 0.012, 0.024); // deep blood-crimson demonfire
    vec3 c2 = vec3(0.92, 0.09,  0.015); // raging hellfire scarlet
    vec3 c3 = vec3(1.00, 0.42,  0.03);  // molten volcanic orange
    vec3 c4 = vec3(1.00, 0.86,  0.34);  // blazing molten gold core
    vec3 c5 = vec3(1.00, 0.98,  0.84);  // white-hot spark heart
    vec3 col = mix(c0, c1, smoothstep(0.04, 0.24, T));
    col = mix(col, c2, smoothstep(0.24, 0.50, T));
    col = mix(col, c3, smoothstep(0.50, 0.78, T));
    col = mix(col, c4, smoothstep(0.78, 1.04, T));
    col = mix(col, c5, smoothstep(1.04, 1.32, T));
    return col;
}

// Draws an organic cracked volcanic obsidian magma ring in 3D perspective (no geometric pinwheel!).
void blendMagmaCrater(inout vec4 outCol, vec2 q, vec2 center, vec2 radii, float t, float rs, float hEdge) {
    vec2 pitP = (q - center) / max(radii, vec2(0.02));
    float pitR = length(pitP);
    if (pitR > 1.75) {
        return;
    }
    // Organic volcanic fracture veins using ridged FBM (no pinwheel singularity at center!).
    float crackA = fbmRidged(pitP * 2.6 + vec2(t * 0.35, -t * 0.28));
    float crackB = fbmRidged(pitP * 5.2 - vec2(t * 0.45, t * 0.30) + crackA * 1.4);
    float fissure = smoothstep(0.52, 0.86, crackA * 0.55 + crackB * 0.55);
    float innerMask = 1.0 - smoothstep(0.55, 1.02, pitR);
    float rimRing = gauss(pitR - 0.84, 0.11) * (0.65 + 0.45 * crackA);

    // Charred obsidian crater disc + glowing red rim + molten lava veins cracking across it.
    blendOver(outCol, vec3(0.05, 0.008, 0.014), exp(-pitR * pitR * 1.65) * 0.72 * rs * hEdge);
    blendGlow(outCol, vec3(0.86, 0.08, 0.015), (exp(-pitR * pitR * 2.1) * 0.58 + rimRing * 0.65) * rs * hEdge);
    blendGlow(outCol, vec3(1.0, 0.46, 0.04), (fissure * innerMask * 0.88 + rimRing * 0.48) * rs * hEdge);
    blendGlow(outCol, vec3(1.0, 0.88, 0.40), pow(max(fissure, 0.0001), 2.2) * innerMask * 0.72 * rs);
}

// 12. BLAZE SLAYER: ABYSSAL HELLFIRE CYCLONE
// Wide 3D swirling fire-tornado of charred obsidian smoke & roaring jagged scarlet-gold demonfire
// erupting upward from a cracked volcanic crater. front=0 behind dice, front=1 raging whips in front!
void drawSlayerDemonCyclone(vec2 p, float rise, float t, int front, vec3 accent, vec3 hot, float alpha) {
    float aspect = 1.15;
    vec2 q = vec2(p.x, -p.y);
    float edge = quadEdgeFade(p, aspect);
    float hEdge = haloEdgeFade(p, aspect);
    vec4 outCol = vec4(0.0);
    bool isFront = (front == 1);
    float rs = clamp(rise, 0.0, 1.0);

    float yBot = -0.62;
    float yTop = mix(-0.10, 0.90, rs);
    float uY = (q.y - yBot) / max(yTop - yBot, 0.05);
    float uC = clamp(uY, 0.0, 1.0);

    // Multi-scale upward-ripping fluid turbulence for realistic jagged demonfire tongues.
    vec2 wUv = vec2(q.x * 3.1, q.y * 2.4 - t * 4.4);
    float f1 = fbmFire(wUv);
    float f2 = fbmFire(wUv * 2.1 + vec2((f1 - 0.5) * 2.2, -t * 3.0));
    float ridge = fbmRidged(vec2(q.x * 4.2 + (f1 - 0.5) * 1.4, q.y * 2.8 - t * 5.2));
    float flameTurb = f1 * 0.35 + f2 * 0.35 + ridge * 0.45;

    if (!isFront) {
        // 1. Cracked volcanic obsidian magma crater beneath the cyclone.
        blendMagmaCrater(outCol, q, vec2(0.0, -0.58), vec2(0.76 * mix(0.4, 1.0, rs), 0.21), t, rs, hEdge);

        // 2. Dark smoky-crimson hellfire core funnel rising behind the dice with licking tendrils!
        float funnelW = mix(0.46, 0.80, pow(max(uC, 0.0001), 0.72)) * rs;
        float nx = (q.x - (f1 - 0.5) * 0.34 * (0.3 + 0.7 * uC)) / max(funnelW, 0.04);
        float yEnv = smoothstep(-0.04, 0.14, uY) * (1.0 - smoothstep(0.32, 0.98, uY));
        float body = max(0.0, 1.0 - nx * nx) * yEnv;
        float smokeDens = smoothstep(0.06, 0.50, body * (0.45 + 1.05 * f1));
        blendOver(outCol, vec3(0.05, 0.008, 0.014), smokeDens * 0.64 * rs * hEdge);
        float innerFire = body * (0.28 + 1.15 * flameTurb) - 0.34 * uC * (1.0 - ridge);
        if (innerFire > 0.05) {
            blendGlow(outCol, demonFireRamp(innerFire * 0.92), smoothstep(0.05, 0.42, innerFire) * 0.80 * rs * hEdge);
        }
    }

    // 3. Two raging 3D helical demonfire vortex whips tearing UPWARD around the Archfiend Dice!
    float ribbonEnv = smoothstep(-0.04, 0.12, uY) * (1.0 - smoothstep(0.60, 1.00, uY));
    if (ribbonEnv > 0.001) {
        for (int arm = 0; arm < 2; arm++) {
            float armPhase = float(arm) * PI;
            float rad = mix(0.48, 0.86, pow(max(uC, 0.0001), 0.70)) * mix(0.45, 1.0, rs);
            float theta = armPhase + uC * 5.4 - t * 4.6;
            // Strong jagged turbulence warps the helix path so it reads as wild fire, not a smooth wire!
            float hx = cos(theta) * rad + (f1 - 0.5) * 0.24 * (0.45 + 0.65 * uC) + (ridge - 0.5) * 0.10;
            float zDepth = sin(theta);
            float nearW = smoothstep(-0.16, 0.16, zDepth);
            float sideW = isFront ? nearW : (1.0 - nearW);
            if (sideW <= 0.002) {
                continue;
            }
            // Ragged flickering ribbon thickness + upward flame tongues peeling off the top edge!
            float ribHalfW = mix(0.16, 0.095, uC) * (0.55 + 0.85 * flameTurb);
            float dx = abs(q.x - hx);
            // Flame tongues lick upward off the swirling whip (vertical flame shear).
            float tongue = exp(-pow(dx / max(ribHalfW * 1.35, 0.01), 2.0)) * smoothstep(0.32, 0.85, ridge) * ribbonEnv;
            float fireT = (exp(-pow(dx / max(ribHalfW, 0.01), 2.0)) * (0.42 + 0.92 * flameTurb) + tongue * 0.55) * ribbonEnv;
            // Charred dark crimson smoke halo wrapping around the raging fire whip!
            float smokeEdge = exp(-dx / max(ribHalfW * 1.9, 0.02)) * (0.45 + 0.55 * f1) * ribbonEnv * sideW * hEdge;
            if (!isFront) {
                blendOver(outCol, vec3(0.06, 0.008, 0.014), smokeEdge * 0.60 * rs);
            }
            float a = smoothstep(0.10, 0.42, fireT) * sideW * (isFront ? 0.84 : 0.94) * rs;
            if (a > 0.002) {
                vec3 col = demonFireRamp(fireT * 0.96);
                blendOver(outCol, col, a);
                // Incandescent molten-gold filaments rippling inside the core of the fire whip.
                float spine = exp(-pow(dx / max(ribHalfW * 0.28, 0.005), 2.0)) * ribbonEnv * smoothstep(0.30, 0.85, ridge) * sideW;
                blendGlow(outCol, vec3(1.0, 0.86, 0.36), spine * (isFront ? 0.68 : 0.80) * rs);
            }
        }
    }

    finish(outCol, alpha * edge);
}

// ============================================================================
// 13. SPIDER SLAYER: ARACHNID SILK WEB
// Shimmering crimson-and-silver spiderweb weaving itself radially behind the
// Primordial Eye with 8 organic anchor spokes, 5 scalloped catenary silk
// rings, and glistening venom dewdrops sparkling at the web intersections.
// ============================================================================
void drawSlayerWeb(vec2 p, float reveal, float t, vec3 accent, vec3 hot, float alpha) {
    vec2 q = vec2(p.x, -p.y);
    float r = length(q);
    float ang = (r > 0.0001) ? atan(q.y, q.x) : 0.0;
    float edge = quadEdgeFade(p, 1.0);
    float hEdge = haloEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);
    vec3 deep = deepOf(accent);
    vec3 silk = vec3(1.0, 0.93, 0.94);
    vec3 white = vec3(1.0);

    float rv = clamp(reveal, 0.0, 1.0);
    float spokeReveal = smoothstep(0.0, 0.48, rv);
    float breath = 1.0 + 0.015 * sin(t * 1.8);
    vec2 qw = rot2(sin(t * 0.55) * 0.03) * (q / breath);
    float rw = length(qw);
    float aw = (rw > 0.0001) ? atan(qw.y, qw.x) : 0.0;

    // 1. Deep arachnid crimson twilight cushion behind the web so silver silk reads crisply at noon.
    float backHaze = exp(-rw * rw * 2.5) * 0.46 * spokeReveal * hEdge;
    blendOver(outCol, deep, backHaze);
    float crimsonGlow = exp(-pow((rw - 0.52) * 3.0, 2.0)) * 0.34 * spokeReveal * hEdge;
    blendOver(outCol, accent, crimsonGlow);

    // 2. 8 radial anchor silk strands (slightly tilted for natural web geometry).
    const float N_SPOKES = 8.0;
    float sector = TAU / N_SPOKES;
    float aShift = aw + 0.19; // slightly off-axis so it looks organic, not mechanical
    float aMod = mod(aShift + TAU * 4.0, sector);
    float uSec = (aMod / sector) * 2.0 - 1.0; // -1..1 between adjacent spokes (0 = mid-sector)
    float dSpokeAng = min(aMod, sector - aMod);
    // Gentle organic bend along each spoke.
    float dSpoke = rw * dSpokeAng;
    float spokeLen = mix(0.20, 0.91, spokeReveal);
    float spokeSpan = smoothstep(0.16, 0.28, rw) * (1.0 - smoothstep(spokeLen - 0.05, spokeLen + 0.01, rw));

    float silkWave = 0.78 + 0.22 * sin(rw * 14.0 - t * 3.2 + aw * 2.0);
    float spokeCrimson = exp(-pow(dSpoke * 36.0, 2.0)) * spokeSpan * 0.68;
    float spokeSilver = exp(-pow(dSpoke * 115.0, 2.0)) * spokeSpan * 0.95 * silkWave;

    blendGlow(outCol, accent, spokeCrimson * hEdge);
    blendGlow(outCol, mix(silk, hot, 0.22), spokeSilver);

    // 3. 5 scalloped concentric catenary web rings weaving outward from center!
    float dRingsMin = 10.0;
    float ringVisBest = 0.0;
    float ringGlintBest = 0.0;
    for (int k = 0; k < 5; k++) {
        float fk = float(k);
        float baseR = 0.36 + fk * 0.122; // 0.36, 0.482, 0.604, 0.726, 0.848
        float ringRev = smoothstep(0.18 + fk * 0.13, 0.46 + fk * 0.13, rv);
        if (ringRev <= 0.001) {
            continue;
        }
        // Scalloped catenary sag inward between spokes (deepest at uSec=0, anchored at uSec=+-1).
        float sag = (0.11 + 0.015 * fk) * (1.0 - uSec * uSec);
        float targetR = baseR * (1.0 - sag);
        float dr = abs(rw - targetR);
        // Animated dew shimmer gliding around the web rings.
        float glint = 0.72 + 0.28 * sin(aw * 3.0 - t * 2.4 + fk * 1.3);
        if (dr < dRingsMin) {
            dRingsMin = dr;
            ringVisBest = ringRev;
            ringGlintBest = glint;
        }
    }

    float ringShadow = exp(-pow(dRingsMin * 32.0, 2.0)) * 0.35 * ringVisBest;
    float ringGlow = exp(-pow(dRingsMin * 40.0, 2.0)) * 0.72 * ringVisBest;
    float ringSilk = exp(-pow(dRingsMin * 125.0, 2.0)) * 0.96 * ringVisBest * ringGlintBest;
    blendOver(outCol, deep, ringShadow * hEdge);
    blendGlow(outCol, accent, ringGlow * hEdge);
    blendGlow(outCol, mix(silk, white, 0.45), ringSilk);

    // 4. Glistening glowing venom dewdrops sparkling at web intersections!
    float secIdx = floor(mod(aShift + TAU * 4.0 + sector * 0.5, TAU) / sector);
    for (int k = 1; k <= 4; k++) {
        float fk = float(k);
        float ringRev = smoothstep(0.22 + fk * 0.13, 0.52 + fk * 0.13, rv);
        float nodeR = 0.36 + fk * 0.122;
        // Place dewdrops on alternating spoke intersections for an organic jewelled look.
        float keep = step(0.42, hash12(vec2(secIdx + 3.0, fk * 7.0 + 1.0)));
        if (keep > 0.5 && ringRev > 0.01) {
            float nodeAng = secIdx * sector - 0.19;
            vec2 np = vec2(cos(nodeAng), sin(nodeAng)) * nodeR;
            vec2 dv = qw - np;
            float dist2 = dot(dv, dv);
            float tw = 0.65 + 0.35 * sin(t * 4.2 + secIdx * 1.9 + fk * 2.3);
            float dropGlow = exp(-dist2 * 340.0) * 0.72 * tw * ringRev;
            float dropCore = exp(-dist2 * 2200.0) * 0.98 * tw * ringRev;
            vec2 av = abs(dv);
            float star = max(0.0, 1.0 - (av.x * 26.0 + av.y * 95.0)) + max(0.0, 1.0 - (av.y * 26.0 + av.x * 95.0));
            blendGlow(outCol, accent, dropGlow);
            blendGlow(outCol, mix(hot, white, 0.75), min(1.0, dropCore + star * 0.65 * tw) * ringRev);
        }
    }

    finish(outCol, alpha * edge);
}

// ============================================================================
// 14. VAMPIRE SLAYER: BLOOD MOON (paired with flapping BAT particles, shape 16)
// Haunting crimson Blood Moon with textured dark lunar maria/craters, glowing
// scarlet corona, crescent moonlight highlight, and drifting gothic blood-mist.
// ============================================================================
void drawSlayerBloodMoon(vec2 p, float reveal, float t, vec3 accent, vec3 hot, float alpha) {
    vec2 q = vec2(p.x, -p.y);
    float r = length(q);
    float edge = quadEdgeFade(p, 1.0);
    float hEdge = haloEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);
    vec3 deep = vec3(0.14, 0.01, 0.03);
    vec3 white = vec3(1.0, 0.94, 0.96);

    float rv = clamp(reveal, 0.0, 1.0);
    // Moon rises slightly into place as it reveals.
    vec2 mq = q - vec2(0.0, (1.0 - rv) * -0.18);
    float mr = length(mq);
    float M = 0.60 * mix(0.65, 1.0, rv);
    float outside = max(mr - M, 0.0);
    float pulse = 0.5 + 0.5 * sin(t * 2.2);

    // 1. Wide gothic scarlet lunar halo + deep blood-night veil around the moon.
    blendOver(outCol, deep, exp(-outside * 4.5) * 0.44 * rv * hEdge);
    float corona = exp(-outside * 7.0) * (0.68 + 0.14 * pulse) + exp(-outside * 18.0) * 0.52;
    blendGlow(outCol, accent, corona * rv * hEdge);

    // Subtle thin crimson halo ring outside the Blood Moon (lunar corona ring).
    float haloRing = gauss(mr - (M + 0.16), 0.014) * 0.48 * rv * hEdge;
    blendGlow(outCol, mix(accent, hot, 0.5), haloRing);

    // 2. The Blood Moon disc with rich textured crimson craters & lunar maria!
    float dm = mr - M;
    float moonMask = (1.0 - smoothstep(-0.010, 0.008, dm)) * rv;
    if (moonMask > 0.001) {
        vec2 uv = mq / max(M, 0.01);
        float maria = fbm(uv * 2.8 + vec2(3.1, 1.7));
        float detail = fbm(uv * 7.5 + vec2(-2.4, 5.3));
        // Subtle spherical limb shading: bright crimson-rose center fading to deeper velvet blood rim,
        // with a radiant upper-left moonlight rim highlight.
        float sphere = sqrt(max(1.0 - dot(uv, uv), 0.0));
        float limb = 1.0 - sphere;
        vec3 baseMoon = mix(vec3(0.42, 0.03, 0.08), accent * 1.08, 0.45 + 0.55 * sphere);
        // Darkened lunar maria patches for unmistakable moon texture.
        baseMoon = mix(baseMoon, vec3(0.24, 0.015, 0.05), smoothstep(0.46, 0.78, maria) * 0.62);
        baseMoon = mix(baseMoon, mix(accent, hot, 0.55), smoothstep(0.55, 0.85, detail) * 0.28);
        // Glowing scarlet-rose rim along the circumference + upper-left crescent glow.
        float rimLight = smoothstep(0.55, 0.96, limb);
        float crescent = clamp(dot(normalize(uv + vec2(0.001)), normalize(vec2(-0.6, 0.8))) * 0.5 + 0.5, 0.0, 1.0);
        baseMoon = mix(baseMoon, mix(hot, white, 0.40), rimLight * (0.45 + 0.45 * crescent));
        blendOver(outCol, min(baseMoon, vec3(1.0)), moonMask * 0.94);
    }

    // Blazing scarlet limb edge hugging the moon.
    blendGlow(outCol, mix(hot, white, 0.45), gauss(dm, 0.014) * 0.88 * rv);

    // 3. Drifting gothic crimson mist tendrils passing gently across the lower half of the moon!
    float mistY = smoothstep(0.25, -0.35, q.y) * (1.0 - smoothstep(-0.55, -0.88, q.y));
    float mistX = exp(-pow(q.x * 1.45, 2.0));
    float mistNoise = fbm(vec2(q.x * 3.0 - t * 0.42, q.y * 4.5 + 2.0));
    float mist = smoothstep(0.38, 0.82, mistNoise) * mistY * mistX * 0.48 * rv * hEdge;
    blendOver(outCol, mix(deep, accent * 0.65, 0.45), mist);

    finish(outCol, alpha * edge);
}

// ============================================================================
// 16. VAMPIRE AMBIENT PARTICLE: ANIMATED FLAPPING GOTHIC BAT
// Crisp symmetrical bat silhouette with actively flapping scalloped wings,
// obsidian-crimson body, luminous scarlet rim glow, and tiny glowing ruby eyes.
// ============================================================================
void drawBat(vec2 p, float t, float phase, vec3 rimCol, float alpha) {
    vec2 q = vec2(p.x, -p.y);
    float edge = quadEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);

    // Smooth active wing flap cycle (~2.2 flaps/sec, unique phase per bat).
    float flap = sin(t * 13.0 + phase);
    float ax = abs(q.x);

    // Small head + pointed bat ears + sleek tapered body at center.
    float dHead = length(vec2(ax, q.y - 0.08)) - 0.12;
    float dEar = sdSegment(vec2(ax, q.y), vec2(0.06, 0.14), vec2(0.11, 0.28)) - 0.028;
    float dBody = length(vec2(ax * 1.45, q.y + 0.06)) - 0.13;
    float dTorso = min(min(dHead, dEar), dBody);

    // Sweeping scalloped bat wing stretching from x=0.08 out to x=0.88, bent by flap!
    float u = clamp((ax - 0.08) / 0.78, 0.0, 1.0);
    // Wing arches up then sweeps out, flapping strongly toward the tips.
    float wingMidY = 0.06 + 0.16 * sin(u * PI * 0.85) + flap * (0.28 * u + 0.12 * u * u);
    // Scalloped gothic trailing edge with 2 classic bat-wing arches!
    float topEdge = wingMidY + 0.13 * (1.0 - 0.65 * u) + 0.05 * sin(u * PI);
    float scallop = 0.065 * abs(sin(u * PI * 2.5));
    float botEdge = wingMidY - 0.16 * (1.0 - 0.55 * u) + scallop * (1.0 - 0.35 * u);
    float dyWing = max(q.y - topEdge, botEdge - q.y);
    float dxWing = max(0.06 - ax, ax - 0.88);
    float dWing = (dxWing > 0.0) ? length(vec2(dxWing, max(dyWing, 0.0))) : dyWing;

    float dBat = min(dTorso, dWing);

    // Luminous scarlet gothic rim glow so bats pop on BOTH black night sky AND bright daylight sky!
    float rimHalo = exp(-max(dBat, 0.0) * 9.5) * 0.78;
    blendGlow(outCol, rimCol, rimHalo);

    // Crisp deep obsidian-blood bat fill + thin scarlet edge highlight.
    float fill = 1.0 - smoothstep(-0.018, 0.015, dBat);
    if (fill > 0.001) {
        float rim = smoothstep(0.045, 0.0, abs(dBat));
        vec3 batCol = mix(vec3(0.10, 0.015, 0.04), rimCol * 1.1, rim * 0.78);
        blendOver(outCol, batCol, fill * 0.96);
    }

    // Two tiny glowing ruby-white eyes on the bat's head!
    float dEye = length(vec2(ax - 0.048, q.y - 0.10));
    blendGlow(outCol, vec3(1.0, 0.35, 0.50), exp(-dEye * dEye * 1800.0) * 0.95);

    finish(outCol, alpha * edge);
}

// ============================================================================
// 15. ZOMBIE SLAYER: HAUNTED CRYPT MIST & SPECTRAL VORTEX (paired with GHOUL, shape 17)
// Swirling haunted emerald crypt mist and rising spectral soul-haze framing
// the Warden Heart, with a ghostly ectoplasm portal pool below out of which
// green ghouls and spirits ascend.
// ============================================================================
void drawSlayerNecrotic(vec2 p, float reveal, float t, vec3 accent, vec3 hot, float alpha) {
    vec2 q = vec2(p.x, -p.y);
    float r = length(q);
    float ang = (r > 0.0001) ? atan(q.y, q.x) : 0.0;
    float edge = quadEdgeFade(p, 1.0);
    float hEdge = haloEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);
    vec3 deep = vec3(0.02, 0.11, 0.05);
    vec3 white = vec3(0.92, 1.0, 0.94);

    float rv = clamp(reveal, 0.0, 1.0);
    float breathe = 0.5 + 0.5 * sin(t * 2.2);

    // 1. Deep haunted crypt shadow-emerald mist cushion so green ghouls pop vividly in daylight.
    float mist1 = fbm(vec2(q.x * 2.8 + sin(q.y * 2.4 - t * 1.1) * 0.35, q.y * 2.4 - t * 1.15));
    float mist2 = fbm(vec2(q.x * 5.0 - t * 0.3, q.y * 3.8 - t * 1.8) + 4.2);
    float cloudEnv = exp(-dot(q * vec2(1.18, 1.05), q * vec2(1.18, 1.05)) * 2.2);
    blendOver(outCol, deep, cloudEnv * (0.48 + 0.28 * mist1) * rv * hEdge);

    // 2. Swirling rising emerald ectoplasm smoke tendrils drifting up past the Warden Heart.
    float tendril = smoothstep(0.36, 0.82, mist1 * 0.65 + mist2 * 0.45) * cloudEnv;
    blendGlow(outCol, mix(accent, hot, 0.28), tendril * 0.68 * rv * hEdge);

    // 3. Eerie ghostly crypt portal pool glowing softly beneath the heart (where ghouls emerge).
    vec2 poolP = (q - vec2(0.0, -0.44)) / vec2(0.68 * mix(0.5, 1.0, rv), 0.20);
    float poolR = length(poolP);
    float poolSwirl = 0.5 + 0.5 * sin(atan(poolP.y, poolP.x) * 3.0 - t * 2.6 + poolR * 4.0);
    blendGlow(outCol, accent, exp(-poolR * poolR * 1.8) * (0.54 + 0.18 * poolSwirl) * rv * hEdge);
    float dPoolRim = abs(poolR - 0.82);
    blendGlow(outCol, mix(hot, white, 0.40), gauss(dPoolRim, 0.12) * 0.55 * rv * hEdge);

    // 4. Soft spectral spirit halo hugging the Warden Heart.
    float dHalo = abs(r - 0.46);
    float haloRipple = 0.76 + 0.24 * sin(ang * 3.0 - t * 2.2);
    blendGlow(outCol, accent, gauss(dHalo, 0.045) * (0.46 + 0.12 * breathe) * haloRipple * rv * hEdge);
    blendGlow(outCol, mix(hot, white, 0.45), gauss(dHalo, 0.013) * 0.68 * haloRipple * rv);

    finish(outCol, alpha * edge);
}

// ============================================================================
// 17. ZOMBIE AMBIENT PARTICLE: RISING GREEN SPECTRAL GHOUL / WRAITH SPIRIT
// Unmistakable haunting phantom silhouette with a hooded spirit head, two
// eerie hollow eye sockets with piercing glowing pupils, a wailing spectral
// mouth, wispy outstretched cloak-arms, and an undulating ghost tail swimming
// upward through the air.
// ============================================================================
void drawGhoul(vec2 p, float t, float phase, vec3 accent, vec3 hot, float alpha) {
    vec2 q = vec2(p.x, -p.y);
    float edge = quadEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);
    vec3 deep = vec3(0.015, 0.10, 0.045);
    vec3 white = vec3(0.94, 1.0, 0.95);

    // Smooth swimming undulation along the ghost's body & trailing tail (head stays steady!).
    float tailFactor = smoothstep(0.38, -0.88, q.y);
    float sway = sin(q.y * 5.2 - t * 6.4 + phase) * 0.16 * tailFactor;
    vec2 g = vec2(q.x - sway, q.y);
    float ax = abs(g.x);

    // 1. Sculpted phantom head / skull-hood centered around y = +0.36.
    vec2 headRel = vec2(g.x / 0.30, (g.y - 0.36) / 0.32);
    float dHead = (length(headRel) - 1.0) * 0.30;

    // 2. Flowing tapered ghostly shroud & undulating tail from y = +0.36 down to y = -0.88.
    float uTail = clamp((0.36 - g.y) / 1.24, 0.0, 1.0);
    // Slight tattered cloak-flare at the shoulders/arms, then sleek rippling ghost tail.
    float cloakFlare = 0.10 * exp(-pow((uTail - 0.30) * 5.5, 2.0));
    float bodyHalfW = mix(0.28, 0.015, pow(max(uTail, 0.0001), 0.78)) + cloakFlare;
    // Tattered wisp waves along the cloak edge.
    bodyHalfW += 0.028 * sin(uTail * 16.0 - t * 7.0 + phase) * sin(uTail * PI);
    float dxBody = ax - max(bodyHalfW, 0.008);
    float dyBody = max(g.y - 0.36, -0.88 - g.y);
    float dBody = (dyBody > 0.0) ? length(vec2(max(dxBody, 0.0), dyBody)) : dxBody;

    // 3. Delicate wispy spectral arms / tattered shroud ribbons trailing out from shoulders.
    float armSway = 0.04 * sin(t * 5.5 + phase);
    float dArm = sdSegment(vec2(ax, g.y), vec2(0.18, 0.14), vec2(0.46, -0.14 + armSway))
            - mix(0.075, 0.015, clamp((ax - 0.18) / 0.28, 0.0, 1.0));

    float dGhoul = min(min(dHead, dBody), dArm);

    // Subtle deep crypt-green shadow cushion behind the ghoul so it reads crisply on bright blue sky!
    blendOver(outCol, deep, exp(-max(dGhoul, 0.0) * 7.5) * 0.44 * (1.0 - 0.45 * uTail));
    // Luminous phantom emerald ectoplasm outer aura.
    blendGlow(outCol, accent, exp(-max(dGhoul, 0.0) * 10.5) * 0.74 * (1.0 - 0.35 * uTail));

    // Translucent ectoplasm ghost fill (brightest & crisper at the head, fading ethereally along the tail).
    float bodyMask = 1.0 - smoothstep(-0.022, 0.018, dGhoul);
    if (bodyMask > 0.001) {
        float rim = smoothstep(0.065, 0.0, abs(dGhoul));
        float coreHead = exp(-dot(headRel, headRel) * 1.4);
        vec3 ectoCol = mix(accent, hot, smoothstep(0.85, 0.15, uTail) * 0.70);
        ectoCol = mix(ectoCol, white, clamp(coreHead * 0.58 + rim * 0.48, 0.0, 1.0));
        float tailFade = smoothstep(1.0, 0.18, uTail);
        blendOver(outCol, ectoCol, bodyMask * mix(0.28, 0.90, tailFade));
    }

    // 4. Haunting ghoul face: slanted dark hollow eye sockets + piercing glowing pupils + spectral mouth!
    // Slightly tilted menacing phantom eyes at (+-0.105, 0.39).
    vec2 eyeP = vec2(ax - 0.105, g.y - 0.39);
    vec2 eyeRot = rot2(0.24) * eyeP;
    float dEyeSocket = length(vec2(eyeRot.x / 0.072, eyeRot.y / 0.052)) - 1.0;
    float eyeHollow = 1.0 - smoothstep(-0.18, 0.18, dEyeSocket);
    blendOver(outCol, vec3(0.01, 0.07, 0.03), eyeHollow * 0.94);
    // Tiny piercing glowing spirit pupil inside each hollow socket!
    float dPupil = length(eyeP);
    blendGlow(outCol, white, exp(-dPupil * dPupil * 2400.0) * 0.95);

    // Eerie hollow wailing spectral mouth at (0.0, 0.21).
    vec2 mouthP = vec2(g.x / 0.062, (g.y - 0.21) / 0.088);
    float dMouth = length(mouthP) - 1.0;
    float mouthHollow = 1.0 - smoothstep(-0.22, 0.20, dMouth);
    blendOver(outCol, vec3(0.01, 0.07, 0.03), mouthHollow * 0.90);

    finish(outCol, alpha * edge);
}

// ============================================================================
// DUNGEON: REFINED CATACOMBS RUNIC CIRCLE (shape 6)
// ============================================================================
float sdRuneGlyph(vec2 u, int idx) {
    float d = 10.0;
    int k = idx % 12;
    if (k == 0) {
        d = min(d, sdSegment(u, vec2(-0.25, -0.74), vec2(-0.25, 0.74)));
        d = min(d, sdSegment(u, vec2(-0.25, 0.15), vec2(0.45, 0.72)));
        d = min(d, sdSegment(u, vec2(-0.25, -0.25), vec2(0.38, 0.22)));
    } else if (k == 1) {
        d = min(d, sdSegment(u, vec2(-0.25, -0.74), vec2(-0.25, 0.74)));
        d = min(d, sdSegment(u, vec2(-0.25, 0.70), vec2(0.42, 0.22)));
        d = min(d, sdSegment(u, vec2(-0.25, 0.12), vec2(0.42, -0.34)));
    } else if (k == 2) {
        d = min(d, sdSegment(u, vec2(0.0, -0.76), vec2(0.0, 0.74)));
        d = min(d, sdSegment(u, vec2(0.0, 0.10), vec2(0.48, 0.70)));
        d = min(d, sdSegment(u, vec2(0.0, 0.10), vec2(-0.48, 0.70)));
    } else if (k == 3) {
        d = min(d, sdSegment(u, vec2(-0.44, -0.68), vec2(0.44, 0.68)));
        d = min(d, sdSegment(u, vec2(0.44, -0.68), vec2(-0.44, 0.68)));
    } else if (k == 4) {
        d = min(d, sdSegment(u, vec2(0.0, -0.76), vec2(0.0, 0.76)));
        d = min(d, sdSegment(u, vec2(0.0, 0.76), vec2(-0.46, 0.24)));
        d = min(d, sdSegment(u, vec2(0.0, 0.76), vec2(0.46, 0.24)));
    } else if (k == 5) {
        d = min(d, sdSegment(u, vec2(-0.30, -0.74), vec2(-0.30, 0.74)));
        d = min(d, sdSegment(u, vec2(-0.30, 0.72), vec2(0.36, 0.28)));
        d = min(d, sdSegment(u, vec2(0.36, 0.28), vec2(-0.30, -0.05)));
        d = min(d, sdSegment(u, vec2(-0.30, -0.05), vec2(0.40, -0.72)));
    } else if (k == 6) {
        d = min(d, sdSegment(u, vec2(0.38, 0.74), vec2(-0.36, 0.10)));
        d = min(d, sdSegment(u, vec2(-0.36, 0.10), vec2(0.36, -0.10)));
        d = min(d, sdSegment(u, vec2(0.36, -0.10), vec2(-0.38, -0.74)));
    } else if (k == 7) {
        d = min(d, sdSegment(u, vec2(0.0, 0.74), vec2(0.42, 0.22)));
        d = min(d, sdSegment(u, vec2(0.0, 0.74), vec2(-0.42, 0.22)));
        d = min(d, sdSegment(u, vec2(0.42, 0.22), vec2(-0.40, -0.72)));
        d = min(d, sdSegment(u, vec2(-0.42, 0.22), vec2(0.40, -0.72)));
    } else if (k == 8) {
        d = min(d, sdSegment(u, vec2(-0.38, -0.74), vec2(-0.38, 0.74)));
        d = min(d, sdSegment(u, vec2(0.38, -0.74), vec2(0.38, 0.74)));
        d = min(d, sdSegment(u, vec2(-0.38, 0.26), vec2(0.38, -0.26)));
    } else if (k == 9) {
        d = min(d, sdSegment(u, vec2(0.0, -0.74), vec2(0.0, 0.74)));
        d = min(d, sdSegment(u, vec2(0.0, 0.74), vec2(0.44, 0.26)));
        d = min(d, sdSegment(u, vec2(0.0, -0.74), vec2(-0.44, -0.26)));
    } else if (k == 10) {
        d = min(d, sdSegment(u, vec2(-0.40, -0.68), vec2(-0.40, 0.68)));
        d = min(d, sdSegment(u, vec2(0.40, -0.68), vec2(0.40, 0.68)));
        d = min(d, sdSegment(u, vec2(-0.40, 0.68), vec2(0.40, -0.68)));
        d = min(d, sdSegment(u, vec2(-0.40, -0.68), vec2(0.40, 0.68)));
    } else {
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

    float fromTop = abs(atan(q.x, q.y)) / PI;
    float arcReveal = 1.0 - smoothstep(reveal - 0.08, reveal + 0.02, fromTop);
    float radReveal = smoothstep(0.0, 0.35, reveal);

    float swirl = 0.5 + 0.5 * sin(ang * 3.0 - r * 7.0 + t * 1.6);
    float bandEther = exp(-pow((r - 0.73) * 6.5, 2.0)) * 0.34 * arcReveal * hEdge;
    float centerEther = exp(-pow(r * 2.2, 2.0)) * (0.28 + 0.08 * swirl) * radReveal * hEdge;
    blendOver(outCol, mix(baseCol, baseCol * 0.45, 0.35), bandEther + centerEther);

    float waveR = fract(t / 2.2) * 0.64 + 0.26;
    float wave = exp(-pow((r - waveR) * 14.0, 2.0)) * (1.0 - fract(t / 2.2));
    blendGlow(outCol, mix(baseCol, accent, 0.45), wave * 0.40 * radReveal * hEdge);

    float rotOut = ang + t * 0.22;
    float dOuter1 = abs(r - 0.835);
    float dOuter2 = abs(r - 0.655);
    float dInnerRing = abs(r - 0.435);

    float tickAng = mod(rotOut + TAU, TAU / 36.0) - (TAU / 72.0);
    float dTick = max(abs(tickAng) * r - 0.004, abs(r - 0.865) - 0.020);

    float runeCore = 0.0;
    float runeBloom = 0.0;
    if (r > 0.655 && r < 0.835 && arcReveal > 0.01) {
        float sectorSpan = TAU / 12.0;
        float aMod = mod(rotOut + TAU * 4.0, TAU);
        int sectorIdx = int(floor(aMod / sectorSpan));
        float localA = (aMod - (float(sectorIdx) + 0.5) * sectorSpan);
        vec2 u = vec2(localA * 0.745 / 0.086, (r - 0.745) / 0.064);
        if (abs(u.x) < 1.15 && abs(u.y) < 1.15) {
            float dRune = sdRuneGlyph(u, sectorIdx);
            float runePulse = 0.76 + 0.24 * sin(t * 2.6 - float(sectorIdx) * 0.52);
            runeCore = exp(-dRune * dRune * 95.0) * runePulse;
            runeBloom = exp(-dRune * dRune * 16.0) * 0.58 * runePulse;
        }
    }

    vec2 qi = rot2(-t * 0.28) * q;
    float dTri1 = abs(sdEquilateralTriangle(qi, 0.555));
    float dTri2 = abs(sdEquilateralTriangle(vec2(qi.x, -qi.y), 0.555));
    float dHex = min(dTri1, dTri2);

    float a6 = mod(atan(qi.y, qi.x) + PI / 6.0 + TAU, PI / 3.0) - PI / 6.0;
    vec2 vNode = vec2(length(qi) * cos(a6) - 0.642, length(qi) * sin(a6));
    vec2 vnAbs = abs(vNode);
    float nodeStar = max(0.0, 1.0 - (vnAbs.x * 34.0 + vnAbs.y * 10.5))
            + max(0.0, 1.0 - (vnAbs.y * 34.0 + vnAbs.x * 10.5));
    float nodeCore = exp(-dot(vNode, vNode) * 1600.0);
    float nodeGlow = exp(-dot(vNode, vNode) * 220.0) * 0.62;

    float outerRings = (exp(-pow(dOuter1 * 88.0, 2.0)) + exp(-pow(dOuter2 * 88.0, 2.0)) * 0.92) * arcReveal;
    float outerHalo = (exp(-pow(dOuter1 * 20.0, 2.0)) + exp(-pow(dOuter2 * 20.0, 2.0))) * 0.58 * arcReveal * hEdge;
    float ticks = (1.0 - smoothstep(-0.004, 0.006, dTick)) * 0.85 * arcReveal;

    float innerScale = smoothstep(0.05, 0.65, reveal);
    float hexLine = exp(-pow(dHex * 88.0, 2.0)) * innerScale;
    float hexHalo = exp(-pow(dHex * 18.0, 2.0)) * 0.52 * innerScale;
    float innerRing = exp(-pow(dInnerRing * 82.0, 2.0)) * innerScale;

    vec3 brightBase = mix(baseCol, vec3(1.0), 0.60);
    vec3 brightAccent = mix(accent, vec3(1.0), 0.50);

    blendGlow(outCol, baseCol, outerHalo + runeBloom * arcReveal + hexHalo * 0.65);
    blendGlow(outCol, mix(baseCol, brightBase, 0.72), (outerRings + ticks) * (0.88 + 0.32 * wave));
    blendGlow(outCol, mix(baseCol, vec3(1.0), 0.72), runeCore * arcReveal * (0.95 + 0.35 * wave));
    blendGlow(outCol, mix(accent, brightAccent, 0.68), (hexLine + innerRing * 0.82) * (0.88 + 0.30 * wave));
    blendGlow(outCol, accent, nodeGlow * innerScale);
    blendGlow(outCol, vec3(1.0, 0.98, 0.92), min(1.0, nodeStar * 0.90 + nodeCore) * innerScale);

    if (reveal > 0.02 && reveal < 0.98) {
        float tipAng = reveal * PI;
        vec2 tipL = vec2(-sin(tipAng), cos(tipAng)) * 0.745;
        vec2 tipR = vec2(sin(tipAng), cos(tipAng)) * 0.745;
        float dTip = min(length(q - tipL), length(q - tipR));
        float tipGlow = exp(-dTip * 18.0);
        blendGlow(outCol, vec3(1.0), tipGlow * 0.95);
    }

    finish(outCol, alpha * edge);
}

// ============================================================================
// PET: REFINED ETHEREAL SERAPHIC WINGS (shape 7)
// ============================================================================
vec3 sdPlume(vec2 p, vec2 root, vec2 tip, float arch, float maxWidth) {
    vec2 dir = tip - root;
    float len = max(length(dir), 0.001);
    vec2 ax = dir / len;
    vec2 perp = vec2(-ax.y, ax.x);
    vec2 rel = p - root;
    float u = dot(rel, ax) / len;
    float uClamped = clamp(u, 0.0, 1.0);
    float bend = arch * sin(uClamped * PI) * (1.0 - 0.18 * uClamped);
    float v = dot(rel, perp) - bend;
    float profile = sin(pow(max(uClamped, 0.0001), 0.56) * PI) * (1.0 - 0.25 * uClamped * uClamped);
    float halfW = maxWidth * (0.14 * (1.0 - uClamped) + 0.92 * profile);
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

    float bloom = exp(-max(d, 0.0) * 14.0) * 0.34;
    blendGlow(outCol, mix(baseCol, tipCol, u * 0.72), bloom);

    float mask = 1.0 - smoothstep(-0.016, 0.012, d);
    if (mask > 0.001) {
        vec3 col = mix(baseCol * layerShade, tipCol, smoothstep(0.10, 0.84, u));
        float spine = exp(-pow(v * 48.0, 2.0)) * (1.0 - u * 0.45);
        float topRim = smoothstep(0.024, 0.0, abs(d)) * smoothstep(-0.015, 0.035, v) * 0.55;
        float shimmer = pow(max(0.0, 0.5 + 0.5 * sin(u * 4.2 - t * 2.8)), 3.0) * 0.30;
        col = mix(col, vec3(1.0), clamp(spine * 0.65 + topRim + shimmer, 0.0, 1.0));
        float featherAlpha = mask * mix(0.82, 0.66, u * u);
        blendOver(outCol, min(col, vec3(1.0)), featherAlpha);
    }
}

void drawPetWings(vec2 p, float open, float t, vec3 baseCol, vec3 tipCol, float alpha) {
    float aspect = 1.75;
    vec2 q = vec2(p.x, -p.y);
    float edge = quadEdgeFade(p, aspect);
    float hEdge = haloEdgeFade(p, aspect);
    vec4 outCol = vec4(0.0);

    float rCenter = length(q);
    float breathe = 0.5 + 0.5 * sin(t * 2.4);
    float innerHalo = exp(-pow(rCenter * 2.1, 2.0)) * (0.44 + 0.12 * breathe) * open;
    blendOver(outCol, mix(baseCol, tipCol, 0.50), innerHalo);
    float haloRing = exp(-pow((rCenter - 0.44) * 16.0, 2.0)) * (0.62 + 0.18 * breathe) * open;
    blendGlow(outCol, mix(tipCol, vec3(1.0), 0.35), haloRing);

    vec2 w = vec2(abs(q.x), q.y);
    float openC = clamp(open, 0.0, 1.0);
    float flap = sin(t * 2.4) * 0.055 * smoothstep(0.45, 1.0, openC);
    float foldAngle = (1.0 - openC) * 0.72 - flap;
    vec2 pivot = vec2(0.18, -0.02);
    w = rot2(foldAngle) * (w - pivot) + pivot;
    w.x = pivot.x + (w.x - pivot.x) / max(mix(0.38, 1.0, openC), 0.1);

    float wingGlow = exp(-length((w - vec2(0.82, 0.10)) * vec2(1.0, 1.8)) * 2.5) * 0.34 * openC * hEdge;
    blendOver(outCol, baseCol, wingGlow);

    compositePlume(w, vec2(0.22, -0.18), vec2(0.62, -0.64), -0.04, 0.078, t, baseCol, tipCol, 0.76, outCol);
    compositePlume(w, vec2(0.24, -0.11), vec2(0.88, -0.46), -0.01, 0.084, t, baseCol, tipCol, 0.82, outCol);
    compositePlume(w, vec2(0.25, -0.04), vec2(1.14, -0.22),  0.03, 0.090, t, baseCol, tipCol, 0.88, outCol);
    compositePlume(w, vec2(0.26,  0.02), vec2(1.36,  0.05),  0.07, 0.094, t, baseCol, tipCol, 0.94, outCol);
    compositePlume(w, vec2(0.24,  0.08), vec2(1.50,  0.34),  0.11, 0.094, t, baseCol, tipCol, 1.00, outCol);
    compositePlume(w, vec2(0.21,  0.13), vec2(1.54,  0.64),  0.16, 0.090, t, baseCol, tipCol, 1.04, outCol);
    compositePlume(w, vec2(0.18,  0.16), vec2(1.42,  0.82),  0.18, 0.080, t, mix(baseCol, tipCol, 0.25), tipCol, 1.08, outCol);
    compositePlume(w, vec2(0.18,  0.15), vec2(0.92,  0.50),  0.12, 0.082, t, mix(baseCol, tipCol, 0.38), vec3(1.0, 0.99, 0.94), 1.10, outCol);

    finish(outCol, alpha * clamp(open * 1.4, 0.0, 1.0) * edge);
}

// ============================================================================
// VALUABLE: SHOOTING STAR / COMET TAIL (shape 8)
// ============================================================================
void drawComet(vec2 p, float curveParam, float t, vec3 headCol, vec3 tailCol, float alpha) {
    float u = p.x;
    float v = p.y;
    float uClamped = clamp(u, 0.0, 1.0);
    float curve = (curveParam - 0.5) * 0.72;
    float yCenter = curve * uClamped * uClamped;
    float dv = abs(v - yCenter);

    float edgeV = 1.0 - smoothstep(0.76, 0.99, abs(v));
    float edgeU = smoothstep(-0.14, -0.02, u) * (1.0 - smoothstep(0.86, 1.0, u));
    float edge = edgeV * edgeU;
    if (edge <= 0.001) {
        discard;
    }

    float frontFade = smoothstep(-0.12, 0.015, u);
    float lenFade = pow(max(1.0 - uClamped, 0.0001), 0.95);
    float along = frontFade * lenFade;
    float w = mix(0.35, 0.060, pow(max(uClamped, 0.0001), 0.60));
    float shimmer = 0.88 + 0.12 * sin(uClamped * 22.0 - t * 14.0);

    vec4 outCol = vec4(0.0);

    blendOver(outCol, tailCol * 0.52, exp(-dv / (w * 1.25)) * along * 0.28);
    float bloom = exp(-dv / (w * 1.75)) * along * 0.68;
    vec3 bloomCol = mix(headCol, tailCol, smoothstep(0.0, 0.42, uClamped));
    blendOver(outCol, bloomCol, bloom);

    float wisp = exp(-pow((dv - w * 0.52) / (w * 0.28), 2.0))
            * smoothstep(0.05, 0.26, uClamped) * (1.0 - uClamped) * 0.36;
    blendOver(outCol, mix(tailCol, vec3(1.0), 0.24), wisp);

    float body = exp(-pow(dv / (w * 0.70), 2.0)) * along * shimmer * 0.96;
    vec3 bodyCol = mix(mix(headCol, vec3(1.0), 0.28), tailCol, smoothstep(0.04, 0.62, uClamped));
    blendOver(outCol, bodyCol, body);

    float core = exp(-pow(dv / (w * 0.30), 2.0)) * frontFade * pow(max(1.0 - uClamped, 0.0001), 1.35) * 0.99;
    blendOver(outCol, mix(vec3(1.0), headCol, 0.16), core);

    finish(outCol, alpha * edge);
}

void drawHeart(vec2 p, vec3 col, float alpha) {
    vec2 h = vec2(abs(p.x) * 0.92, (-p.y + 0.52) * 0.88);
    float d;
    if (h.y + h.x > 1.0) {
        d = length(h - vec2(0.25, 0.75)) - 0.35355339;
    } else {
        d = min(length(h - vec2(0.0, 1.0)), length(h - 0.5 * max(h.x + h.y, 0.0))) * sign(h.x - h.y);
    }
    float edge = quadEdgeFade(p, 1.0);
    vec4 outCol = vec4(0.0);
    blendOver(outCol, mix(col, vec3(1.0), 0.18), exp(-max(d, 0.0) * 5.5) * 0.58 * edge);

    float fill = 1.0 - smoothstep(-0.05, 0.04, d);
    if (fill > 0.001) {
        vec3 inner = mix(col * 0.95, mix(col, vec3(1.0), 0.55), smoothstep(0.45, -0.35, p.y));
        float spec = 1.0 - smoothstep(0.06, 0.25, length(p - vec2(-0.26, -0.22)));
        inner = mix(inner, vec3(1.0), spec * 0.80);
        blendOver(outCol, inner, fill * 0.93);
    }
    finish(outCol, alpha * edge);
}

void main() {
    vec2 p = localPos;
    float param = float(shape.y) / 1000.0;
    float t = float(extra.x) / 1000.0;
    vec4 base = vertexColor * ColorModulator;

    if (shape.x == 6) {
        drawRunicCircle(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 7) {
        drawPetWings(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 8) {
        drawComet(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 9) {
        drawHeart(p, base.rgb, base.a);
        return;
    } else if (shape.x == 10) {
        drawSlayerOrrery(p, param, t, extra.y, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 11) {
        drawSlayerClaw(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 12) {
        drawSlayerDemonCyclone(p, param, t, extra.y, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 13) {
        drawSlayerWeb(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 14) {
        drawSlayerBloodMoon(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 15) {
        drawSlayerNecrotic(p, param, t, base.rgb, accentColor, base.a);
        return;
    } else if (shape.x == 16) {
        drawBat(p, t, float(extra.y) / 1000.0, base.rgb, base.a);
        return;
    } else if (shape.x == 17) {
        drawGhoul(p, t, float(extra.y) / 1000.0, base.rgb, accentColor, base.a);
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
