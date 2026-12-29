// Revelado completo en una sola pasada.
in vec2 vOut;
out vec4 frag;

uniform sampler2D uAnalysis; // R,G: coeficientes del filtro guiado  B: velo  A: luminancia suavizada
uniform sampler2D uSoft;     // versión muy suavizada (sRGB)
uniform sampler2D uBlur;     // desenfoque de fondo; A: peso
uniform sampler2D uCurve;    // 256x1, curva compuesta por canal
uniform float uBlurOn;
uniform float uCurveOn;

uniform mat3 uGeo;           // salida -> foto original
uniform vec2 uSrcSize;
uniform vec2 uOutSize;       // tamaño completo de la imagen de salida, en píxeles
uniform float uPx;           // píxeles de la foto por píxel de salida
uniform float uDetail;       // escala del detalle respecto a la vista previa
uniform vec3 uAir;           // color del velo (lineal)
uniform vec4 uGlobal[12];     // empaquetados: OpenGL ES 3.0 solo garantiza 224 vectores
uniform vec4 uMix[8];        // por familia de color: tono, saturación, luminancia, -
uniform vec4 uGrade[4];      // sombras, medios, luces, global: a, b, luminancia, -
uniform int uShowMask;       // -1: ninguna
uniform int uMaskOnly;       // 1: solo la máscara, en blanco y negro
uniform int uSplit;          // 1: original (comparar)
uniform vec3 uBackdrop;

// Índices de los ajustes. Los primeros LOCALS existen también por máscara; deben coincidir con Params.kt.
const int EXPOSURE = 0, CONTRAST = 1, HIGHLIGHTS = 2, SHADOWS = 3, WHITES = 4, BLACKS = 5,
    TEMP = 6, TINT = 7, SATURATION = 8, TEXTURE = 9, CLARITY = 10, DEHAZE = 11,
    SHARPEN = 12, NOISE = 13, LBLUR = 14, GLOW = 15,
    VIBRANCE = 16, NOISE_COLOR = 17, FRINGE = 18, HUE = 19, TINT_A = 20, TINT_B = 21,
    SHARP_RADIUS = 24, SHARP_MASK = 25,
    VIGNETTE = 26, VIG_MID = 27, VIG_ROUND = 28, VIG_FEATHER = 29,
    GRAIN = 30, GRAIN_SIZE = 31, GRAIN_ROUGH = 32,
    NEAR = 33, FAR = 34, DEPTH_SPLIT = 35,
    DISTORT = 36, LENS_VIG = 37, MONO = 38, BALANCE = 39, BLENDING = 40;

float G(int k) { return uGlobal[k / 4][k % 4]; }

float hash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x),
               mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}
float lumaEnc(vec3 enc) { return toSrgb1(dot(toLinear(enc), LUMA)); }

vec2 lensWarp(vec2 uv, float k) {
    vec2 c = (uv - 0.5) * vec2(uAspect, 1.0);
    float r2 = dot(c, c) / (0.25 * (uAspect * uAspect + 1.0));
    float fit = k > 0.0 ? 1.0 / (1.0 + k) : 1.0;
    return 0.5 + (uv - 0.5) * (1.0 + k * r2) * fit;
}

vec3 fetchSrc(vec2 uv, float lod, float fringe) {
    float f = fringe * 0.004;
    if (f == 0.0) return textureLod(uSrc, uv, lod).rgb;
    vec2 c = uv - 0.5;
    return vec3(textureLod(uSrc, 0.5 + c * (1.0 + f), lod).r,
                textureLod(uSrc, uv, lod).g,
                textureLod(uSrc, 0.5 + c * (1.0 - f), lod).b);
}

vec3 denoise(vec2 uv, vec3 c, float lod, vec2 step1, float luma, float chroma) {
    vec3 sum = c;
    float wsum = 1.0;
    float y0 = dot(c, LUMA);
    float sigma = 0.02 + 0.10 * luma;
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
        if (x == 0 && y == 0) continue;
        vec2 o = vec2(float(x), float(y));
        vec3 s = textureLod(uSrc, uv + o * step1 * 1.4, lod).rgb;
        float d = (dot(s, LUMA) - y0) / sigma;
        float w = exp(-dot(o, o) * 0.18 - d * d);
        sum += s * w;
        wsum += w;
    }
    vec3 smoothC = sum / wsum;
    float y1 = mix(y0, dot(smoothC, LUMA), min(luma * 1.4, 1.0));
    vec3 ch = c - y0;
    if (chroma > 0.0) {
        vec3 cs = vec3(0.0);
        float cw = 0.0;
        for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
            vec2 o = vec2(float(x), float(y));
            vec3 s = textureLod(uSrc, uv + o * step1 * 3.0, lod + 1.5).rgb;
            float sy = dot(s, LUMA);
            vec3 sc = s - sy;
            float d = (sy - y0) / 0.12;
            float e = length(sc - ch) / 0.25;
            float w = exp(-dot(o, o) * 0.12 - d * d - e * e);
            cs += sc * w;
            cw += w;
        }
        ch = mix(ch, cs / max(cw, 1e-4), chroma);
    }
    return y1 + ch;
}

float bandWeight(float hue, int band) {
    // Centros de cada familia de color en el ángulo de Oklab (radianes).
    const float C[9] = float[9](0.45, 1.00, 1.80, 2.48, 3.40, 4.55, 5.30, 6.05, 6.7332);
    float h = hue < C[0] ? hue + 6.2831853 : hue;
    if (band == 0) {
        return h < C[1] ? 1.0 - smoothstep(C[0], C[1], h) : smoothstep(C[7], C[8], h);
    }
    return smoothstep(C[band - 1], C[band], h) * (1.0 - smoothstep(C[band], C[band + 1], h));
}

void main() {
    vec3 g = uGeo * vec3(vOut, 1.0);
    vec2 uv = lensWarp(g.xy / g.z, G(DISTORT) * 0.25);
    // La holgura cubre los encuadres guardados que se salían un 0,1 %: se repite el borde en vez de verse el fondo.
    if (g.z <= 0.0 || any(lessThan(uv, vec2(-0.0011))) || any(greaterThan(uv, vec2(1.0011)))
        || any(lessThan(vOut, vec2(0.0))) || any(greaterThan(vOut, vec2(1.0)))) {
        frag = vec4(uBackdrop, 1.0);
        return;
    }
    float lod = max(log2(max(uPx, 1e-3)), 0.0);
    vec3 src = textureLod(uSrc, uv, lod).rgb;
    if (uSplit == 1) { frag = vec4(src, 1.0); return; }

    // Ajustes efectivos de este píxel: globales más la suma de las máscaras.
    float p[LOCALS];
    for (int k = 0; k < LOCALS; k++) p[k] = G(k);
    float shown = 0.0;
    for (int i = 0; i < uMaskCount; i++) {
        float m = maskValue(i, uv, src);
        if (i == uShowMask) shown = m;
        if (m > 0.0) for (int k = 0; k < LOCALS; k++) p[k] += m * localValue(i, k);
    }

    if (uMaskOnly == 1) { frag = vec4(vec3(shown), 1.0); return; }

    // --- Detalle ---
    float reach = max(uPx, uDetail);
    vec2 step1 = reach / uSrcSize;
    float dlod = max(log2(reach), 0.0);
    vec3 enc = fetchSrc(uv, lod, p[FRINGE]);
    float vis = uDetail / reach;      // el ruido fino casi no se ve al alejar
    if (p[NOISE] > 0.0 || p[NOISE_COLOR] > 0.0)
        enc = denoise(uv, enc, dlod, step1, clamp(p[NOISE], 0.0, 1.0), clamp(p[NOISE_COLOR], 0.0, 1.0));
    float detail = 0.0;
    if (p[SHARPEN] != 0.0) {
        float r = G(SHARP_RADIUS);
        float l0 = dot(enc, LUMA), acc = 0.0, grad = 0.0;
        for (int i = 0; i < 8; i++) {
            float t = float(i) * 0.7853982;
            float d = dot(textureLod(uSrc, uv + vec2(cos(t), sin(t)) * step1 * r, dlod).rgb, LUMA);
            acc += d;
            grad = max(grad, abs(d - l0));
        }
        float hp = l0 - acc / 8.0;
        float edge = smoothstep(G(SHARP_MASK) * 0.02, G(SHARP_MASK) * 0.12 + 1e-4, grad);
        hp = hp / (1.0 + abs(hp) * 6.0);  // evita halos en bordes fuertes
        detail = hp * p[SHARPEN] * 2.2 * mix(edge, 1.0, 1.0 - step(0.001, G(SHARP_MASK))) * mix(vis, 1.0, 0.4);
    }

    vec4 an = texture(uAnalysis, uv);
    float lSrc = lumaEnc(enc);
    float base = clamp(an.r * lSrc + an.g, 0.0, 1.0);
    float soft1 = an.a;

    if (uBlurOn > 0.5) {
        vec4 b = texture(uBlur, uv);
        float w = smoothstep(0.0, 0.12, b.a);
        enc = mix(enc, b.rgb, w);
        detail *= 1.0 - w;
        float lb = lumaEnc(enc);
        soft1 = mix(soft1, lb, w);
        lSrc = lb;
        // El tono base de la foto nítida arrastra el borde del sujeto; aquí basta el desenfocado.
        base = mix(base, lb, w);
    }

    // --- Luz, en lineal ---
    vec3 lin = toLinear(enc);
    float y0 = max(dot(lin, LUMA), 1e-5);

    if (G(LENS_VIG) != 0.0) {
        vec2 c = (uv - 0.5) * 2.0;
        lin *= exp2(G(LENS_VIG) * 1.6 * dot(c, c) * 0.5);
    }
    if (p[DEHAZE] != 0.0) {
        float d = clamp(p[DEHAZE], -1.0, 1.0);
        if (d > 0.0) {
            float t = max(1.0 - 0.92 * d * an.b, 0.12);
            vec3 j = (lin - uAir * (1.0 - t)) / t;
            float jy = max(dot(j, LUMA), 0.0);
            // compensa parte del oscurecimiento
            lin = max(mix(vec3(jy), j, 1.0 + 0.1 * d), 0.0) * (1.0 + 0.35 * d * an.b);
        } else {
            lin = mix(lin, uAir * 0.85, -d * (0.25 + 0.5 * an.b));
        }
    }
    vec3 wb = vec3(1.0 + 0.42 * p[TEMP] + 0.12 * p[TINT],
                   1.0 + 0.04 * p[TEMP] - 0.26 * p[TINT],
                   1.0 - 0.48 * p[TEMP] + 0.12 * p[TINT]);
    wb = max(wb, 0.05);
    lin *= wb / dot(wb, LUMA);
    lin *= exp2(p[EXPOSURE]);

    float gain = dot(lin, LUMA) / y0;
    float x = toSrgb1(toLinear1(base) * gain);
    float hi = clamp(p[HIGHLIGHTS], -1.2, 1.2), sh = clamp(p[SHADOWS], -1.2, 1.2);
    float stops = hi * (hi < 0.0 ? 1.35 : 0.9) * smoothstep(0.42, 1.0, x);
    stops += sh * (sh > 0.0 ? 1.9 : 1.6) * (1.0 - smoothstep(0.02, 0.62, x)) * mix(0.55, 1.0, smoothstep(0.0, 0.14, x));
    if (G(NEAR) != 0.0 || G(FAR) != 0.0) {
        float d = texture(uAi, uv).r;
        float w = smoothstep(G(DEPTH_SPLIT) - 0.28, G(DEPTH_SPLIT) + 0.28, d);
        stops += 1.6 * (G(NEAR) * w + G(FAR) * (1.0 - w));
    }
    lin *= exp2(stops);

    // Hombro suave para que las luces altas no se quemen de golpe.
    float peak = max(exp2(max(p[EXPOSURE], 0.0) + max(stops, 0.0)) * max(wb.r, max(wb.g, wb.b)) / dot(wb, LUMA), 1.0);
    if (peak > 1.001) {
        float t = mix(1.0, 0.62, smoothstep(1.0, 2.0, peak)) - 1e-3;
        vec3 u = max(lin - t, 0.0) / (1.0 - t);
        float U = (peak - t) / (1.0 - t);
        lin = min(lin, vec3(t)) + (1.0 - t) * (1.0 - exp(-1.6 * u / sqrt(U))) / (1.0 - exp(-1.6 * sqrt(U)));
    }

    // --- Tono, en espacio perceptual ---
    vec3 e = min(toSrgb(lin), 1.25);
    float l = dot(e, LUMA);
    float mid = clamp(4.0 * l * (1.0 - l), 0.0, 1.0);
    if (p[CLARITY] != 0.0) {
        float d = lSrc - base;
        e += p[CLARITY] * (p[CLARITY] > 0.0 ? 1.1 : 0.75) * d / (1.0 + 1.5 * abs(d)) * mix(0.35, 1.0, mid);
    }
    if (p[TEXTURE] != 0.0) {
        float d = lSrc - soft1;
        e += p[TEXTURE] * 0.9 * d / (1.0 + 5.0 * abs(d)) * mix(0.4, 1.0, mid);
    }
    e += detail;
    if (p[GLOW] != 0.0) {
        vec3 s = texture(uSoft, uv).rgb * toSrgb1(min(exp2(p[EXPOSURE]), 1.0));
        vec3 sc = 1.0 - (1.0 - min(e, 1.0)) * (1.0 - s * 0.55);
        e = mix(e, mix(sc, sc * sc * (3.0 - 2.0 * sc), 0.55), p[GLOW]);
    }
    e = max(e, 0.0);
    vec3 inv = 1.0 - min(e, 1.0);
    e += p[WHITES] * 0.24 * e * e * e;
    e += p[BLACKS] * 0.17 * inv * inv * inv * inv;
    e = clamp(e, 0.0, 1.0);
    float ct = clamp(p[CONTRAST], -1.0, 1.0);
    e += ct * e * (1.0 - e) * (2.0 * e - 1.0) * (ct > 0.0 ? 1.15 : 0.95);
    e = clamp(e, 0.0, 1.0);
    if (uCurveOn > 0.5) {
        vec3 q = (e * 255.0 + 0.5) / 256.0;
        e = vec3(texture(uCurve, vec2(q.r, 0.5)).r, texture(uCurve, vec2(q.g, 0.5)).g, texture(uCurve, vec2(q.b, 0.5)).b);
    }

    // --- Color, en Oklab ---
    vec3 lab = linToLab(toLinear(e));
    float ch = length(lab.yz);
    float hue = ch > 1e-5 ? atan(lab.z, lab.y) : 0.0;
    if (hue < 0.0) hue += 6.2831853;
    float cw = smoothstep(0.012, 0.07, ch);
    float dh = 0.0, ds = 0.0, dl = 0.0;
    for (int b = 0; b < 8; b++) {
        float w = bandWeight(hue, b);
        dh += w * uMix[b].x;
        ds += w * uMix[b].y;
        dl += w * uMix[b].z;
    }
    hue += dh * 0.6 * cw + p[HUE] * 3.14159265;
    ch *= 1.0 + ds * (ds > 0.0 ? 0.9 : 1.0) * cw;
    lab.x *= 1.0 + dl * 0.38 * cw;
    float skin = bandWeight(mod(hue + 6.2831853, 6.2831853), 1);
    float v = clamp(p[VIBRANCE], -1.0, 1.5);
    ch *= 1.0 + v * (v > 0.0 ? (1.0 - smoothstep(0.05, 0.26, ch)) * (1.0 - 0.55 * skin) * 1.1 : 0.75 * (1.0 - 0.4 * smoothstep(0.1, 0.3, ch)));
    float s = clamp(p[SATURATION], -1.0, 1.5);
    ch *= 1.0 + s * (s > 0.0 ? 0.85 : 1.0);
    if (G(MONO) > 0.5) ch = 0.0;
    lab.yz = vec2(cos(hue), sin(hue)) * max(ch, 0.0);

    float bal = G(BALANCE) * 0.22, bw = 0.10 + 0.25 * G(BLENDING);
    float ws = 1.0 - smoothstep(0.38 - bal - bw, 0.38 - bal + bw, lab.x);
    float wh = smoothstep(0.70 - bal - bw, 0.70 - bal + bw, lab.x);
    float wm = clamp(1.0 - ws - wh, 0.0, 1.0);
    vec4 gr = uGrade[0] * ws + uGrade[1] * wm + uGrade[2] * wh + uGrade[3];
    float room = smoothstep(0.0, 0.15, lab.x) * (1.0 - 0.6 * smoothstep(0.9, 1.0, lab.x));
    lab.yz += (gr.xy + vec2(p[TINT_A], p[TINT_B])) * mix(0.35, 1.0, room);
    lab.x += gr.z * room;

    vec3 rgb = labToLin(lab);
    // Fuera de gama: se reduce el croma conservando la luminosidad.
    float mx = max(rgb.r, max(rgb.g, rgb.b)), mn = min(rgb.r, min(rgb.g, rgb.b));
    if (mx > 1.0 || mn < 0.0) {
        float gy = clamp(dot(rgb, LUMA), 0.0, 1.0);
        float k = 1.0;
        if (mx > 1.0) k = min(k, (1.0 - gy) / max(mx - gy, 1e-5));
        if (mn < 0.0) k = min(k, gy / max(gy - mn, 1e-5));
        rgb = mix(clamp(rgb, 0.0, 1.0), gy + (rgb - gy) * k, 0.7);
    }
    vec3 o = toSrgb(clamp(rgb, 0.0, 1.0));

    // --- Efectos sobre el encuadre final ---
    if (G(VIGNETTE) != 0.0) {
        vec2 c = abs(vOut - 0.5) * 2.0;
        float ar = uOutSize.x / uOutSize.y;
        vec2 ci = c * (ar > 1.0 ? vec2(ar, 1.0) : vec2(1.0, 1.0 / ar)) / sqrt(max(ar, 1.0 / ar));
        c = mix(c, ci, clamp(G(VIG_ROUND), 0.0, 1.0));
        float n = 2.0 + 5.0 * clamp(-G(VIG_ROUND), 0.0, 1.0);
        float r = pow(pow(c.x, n) + pow(c.y, n), 1.0 / n) / 1.35;
        float m0 = 0.25 + 0.65 * G(VIG_MID), fw = 0.04 + 0.6 * G(VIG_FEATHER);
        float vg = smoothstep(m0 - fw * 0.5, m0 + fw * 0.6, r);
        float a = G(VIGNETTE);
        if (a < 0.0) o = toSrgb(toLinear(o) * exp2(3.2 * a * vg));
        else o = mix(o, vec3(1.0), a * vg * 0.85);
    }
    if (G(GRAIN) > 0.0) {
        float cell = max(max(uOutSize.x, uOutSize.y) / 2600.0 * (0.7 + 2.4 * G(GRAIN_SIZE)), 0.8);
        vec2 q = vOut * uOutSize / cell;
        float n = noise(q) + noise(q * 1.9 + 17.0) * 0.6 - 0.8;
        n += (noise(q * 0.32 + 5.0) - 0.5) * G(GRAIN_ROUGH) * 1.1;
        float lo = dot(o, LUMA);
        o += n * G(GRAIN) * 0.15 * (0.25 + 0.75 * clamp(4.0 * lo * (1.0 - lo), 0.0, 1.0));
    }
    o += (hash(gl_FragCoord.xy) - 0.5) / 255.0;
    if (uShowMask >= 0) o = mix(o, vec3(0.98, 0.33, 0.30), shown * 0.55);
    frag = vec4(clamp(o, 0.0, 1.0), 1.0);
}
