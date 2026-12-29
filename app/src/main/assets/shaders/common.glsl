// Funciones y uniforms compartidos por todas las pasadas.
#define MAX_MASKS 8
#define MAX_STEPS 48
#define LOCALS 24

uniform sampler2D uSrc;          // foto original (sRGB codificado, con mipmaps)
uniform sampler2D uAi;           // R: cercanía (0 lejos, 1 cerca)  G: sujeto
uniform highp sampler2DArray uMaskTex; // Contorno: valor y detalle del borde. Pincel: ver MaskRaster.kt
uniform float uAspect;           // ancho / alto de la foto original
uniform int uMaskCount;
uniform int uMaskEnd[MAX_MASKS];   // paso en el que termina cada máscara; ver MaskProgram.kt
uniform vec4 uStep[MAX_STEPS];     // código, capa, b.x, b.y
uniform vec4 uStepA[MAX_STEPS];
uniform vec4 uLocal[MAX_MASKS * LOCALS / 4];

float localValue(int mask, int k) { return uLocal[mask * (LOCALS / 4) + k / 4][k % 4]; }

// Los mismos valores que en PhotoRenderer.kt, SceneAnalyzer.kt y SkyMatte.kt.
const float EDGE_MAX = 8.0;
const float MAP_SIDE = 1024.0;
const vec3 SKY_GUIDE = vec3(0.1, 0.3, 0.6);

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

vec3 toLinear(vec3 c) {
    c = max(c, 0.0);
    return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(0.04045, c));
}
vec3 toSrgb(vec3 c) {
    c = max(c, 0.0);
    return mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c));
}
float toLinear1(float c) { return toLinear(vec3(c)).x; }
float toSrgb1(float c) { return toSrgb(vec3(c)).x; }

vec3 cbrt3(vec3 v) { return sign(v) * pow(abs(v), vec3(1.0 / 3.0)); }

vec3 linToLab(vec3 c) {
    vec3 lms = vec3(
        dot(c, vec3(0.4122214708, 0.5363325363, 0.0514459929)),
        dot(c, vec3(0.2119034982, 0.6806995451, 0.1073969566)),
        dot(c, vec3(0.0883024619, 0.2817188376, 0.6299787005)));
    lms = cbrt3(lms);
    return vec3(
        dot(lms, vec3(0.2104542553, 0.7936177850, -0.0040720468)),
        dot(lms, vec3(1.9779984951, -2.4285922050, 0.4505937099)),
        dot(lms, vec3(0.0259040371, 0.7827717662, -0.8086757660)));
}
vec3 labToLin(vec3 c) {
    vec3 lms = vec3(
        c.x + 0.3963377774 * c.y + 0.2158037573 * c.z,
        c.x - 0.1055613458 * c.y - 0.0638541728 * c.z,
        c.x - 0.0894841775 * c.y - 1.2914855480 * c.z);
    lms = lms * lms * lms;
    return vec3(
        dot(lms, vec3(4.0767416621, -3.3077115913, 0.2309699292)),
        dot(lms, vec3(-1.2684380046, 2.6097574011, -0.3413193965)),
        dot(lms, vec3(-0.0041960863, -0.7034186147, 1.7076147010)));
}

// Valor 0..1 de una forma calculada en la coordenada uv de la foto original.
float shapeValue(int type, vec4 a, vec2 b, vec2 uv, vec3 srcEnc) {
    float m = 0.0;
    if (type == 1) {                       // lineal: a.xy inicio, a.zw fin
        vec2 k = vec2(uAspect, 1.0);
        vec2 d = (a.zw - a.xy) * k;
        float t = dot((uv - a.xy) * k, d) / max(dot(d, d), 1e-6);
        m = 1.0 - smoothstep(0.0, 1.0, t);
    } else if (type == 2) {                // radial: centro, radios, giro, difuminado
        vec2 p = (uv - a.xy) * vec2(uAspect, 1.0);
        float s = sin(b.x), c = cos(b.x);
        p = vec2(c * p.x + s * p.y, -s * p.x + c * p.y) / max(a.zw, vec2(1e-4));
        m = 1.0 - smoothstep(1.0 - max(b.y, 0.01), 1.0, length(p));
    } else if (type == 3) {                // luminancia: min, max, suavidad
        float l = toSrgb1(dot(toLinear(srcEnc), LUMA));
        float f = max(a.z, 0.005);
        m = smoothstep(a.x - f, a.x, l) * (1.0 - smoothstep(a.y, a.y + f, l));
        if (a.x <= 0.001) m = 1.0 - smoothstep(a.y, a.y + f, l);
        if (a.y >= 0.999) m = smoothstep(a.x - f, a.x, l);
        if (a.x <= 0.001 && a.y >= 0.999) m = 1.0;
    } else if (type == 4) {                // color: Lab de referencia y tolerancia
        vec3 d = linToLab(toLinear(srcEnc)) - a.xyz;
        float dist = length(d * vec3(0.45, 1.6, 1.6));
        m = 1.0 - smoothstep(a.w * 0.5, a.w, dist);
    }
    return m;
}

// Contorno detectado. Donde su borde sigue al brillo de la foto (G), se afina con el píxel exacto: así una rama
// más fina que un píxel de la máscara también se separa del cielo.
float outlineValue(float layer, vec2 uv, vec3 srcEnc) {
    vec2 m = textureLod(uMaskTex, vec3(uv, layer), 0.0).rg;
    if (m.g < 0.004) return m.r;
    vec2 size = vec2(textureSize(uSrc, 0));
    float lod = max(log2(max(size.x, size.y) / MAP_SIDE), 0.0);
    float detail = dot(srcEnc - textureLod(uSrc, uv, lod).rgb, SKY_GUIDE);
    return clamp(m.r + m.g * EDGE_MAX * detail, 0.0, 1.0);
}

// Valor 0..1 de la máscara i: ejecuta sus pasos sobre una pila de cuatro valores (x es el último).
float maskValue(int i, vec2 uv, vec3 srcEnc) {
    vec4 st = vec4(0.0);
    for (int k = i == 0 ? 0 : uMaskEnd[i - 1]; k < uMaskEnd[i]; k++) {
        int code = int(uStep[k].x + 0.5);
        if (code == 0) st = vec4(outlineValue(uStep[k].y, uv, srcEnc), st.xyz);
        else if (code < 10) st = vec4(shapeValue(code, uStepA[k], uStep[k].zw, uv, srcEnc), st.xyz);
        else if (code == 10) {
            vec2 r = textureLod(uMaskTex, vec3(uv, uStep[k].y), 0.0).rg;
            st.x = mix(r.r, 1.0 - r.g, st.x);
        }
        else if (code == 11) st.x = 1.0 - st.x;
        else {
            float v = code == 12 ? st.y * (1.0 - st.x) : code == 13 ? st.x + st.y - st.x * st.y : st.x * st.y;
            st = vec4(v, st.zw, 0.0);
        }
    }
    return st.x;
}
