// Desenfoque, paso 1: cuánto se desenfoca cada punto según su distancia a la zona nítida.
// R: raíz del desenfoque de lo que está detrás, por B    G: raíz del de lo que está delante
// B: cuánto aporta el punto al fondo desenfocado         A: cuánto se ve desenfocado
in vec2 vOut;
out vec4 frag;
uniform vec4 uFocus;     // cantidad, límite lejano y cercano de la zona nítida, proteger sujeto
uniform float uReach;    // radio máximo en píxeles de esta pasada
const int L_BLUR = 14;
const int NEAR_TAPS = 28;

// Cercanía y sujeto con el borde llevado al de la foto: cada punto del contorno se queda con el lado al que se
// parece por color. Sin esto, un cable o una baranda salen a trozos.
vec2 snapped(vec3 enc) {
    vec2 here = texture(uAi, vOut).rg, lo = here, hi = here;
    vec2 k = uAspect > 1.0 ? vec2(1.0, uAspect) : vec2(1.0 / uAspect, 1.0);
    vec2 size = vec2(textureSize(uAi, 0));
    float step1 = 4.5 / max(size.x, size.y);
    vec3 sum = vec3(here, 1.0) * 0.6;
    for (int i = 0; i < NEAR_TAPS; i++) {
        float r = sqrt((float(i) + 0.5) / float(NEAR_TAPS));
        float t = float(i) * 2.39996323;
        vec2 at = vOut + vec2(cos(t), sin(t)) * r * step1 * k;
        vec2 s = texture(uAi, at).rg;
        vec3 d = texture(uSrc, at).rgb - enc;
        lo = min(lo, s);
        hi = max(hi, s);
        sum += vec3(s, 1.0) * exp(-dot(d, d) * 70.0 - r * r);
    }
    vec2 span = hi - lo;
    vec2 side = smoothstep(0.1, 0.9, (sum.xy / sum.z - lo) / max(span, 1e-3));
    return mix(here, lo + span * side, smoothstep(0.04, 0.1, span));
}

void main() {
    vec3 enc = texture(uSrc, vOut).rgb;
    vec2 ai = snapped(enc);
    // La escala mínima evita que un resto pequeño fuera de la zona nítida salte al desenfoque máximo.
    float far = max(uFocus.y - ai.r, 0.0) / max(uFocus.y, 0.3) * uFocus.x;
    float near = max(ai.r - uFocus.z, 0.0) / max(1.0 - uFocus.z, 0.3) * uFocus.x;
    float keep = 1.0 - ai.g * uFocus.w;
    near *= keep;
    float local = 0.0;
    for (int i = 0; i < uMaskCount; i++)
        local += maskValue(i, vOut, enc) * max(localValue(i, L_BLUR), 0.0);
    far = clamp(far * step(0.02, keep) + local, 0.0, 1.0);
    near = clamp(near, 0.0, 1.0);
    float open = max(keep, min(local * 8.0, 1.0));       // una máscara también desenfoca al sujeto
    float behind = smoothstep(0.0, 0.004, far) * open * open;
    float seen = max(smoothstep(0.15, 1.3, far * uReach) * open, smoothstep(0.15, 1.3, near * uReach));
    frag = vec4(sqrt(far) * behind, sqrt(near), behind, seen);
}
