// Desenfoque, paso 1: color premultiplicado por el tamaño del círculo de confusión.
in vec2 vOut;
out vec4 frag;
uniform vec4 uLens;      // cantidad, enfoque, rango, proteger sujeto
const int L_BLUR = 14;

float coc(vec2 uv, vec3 enc) {
    vec2 ai = texture(uAi, uv).rg;
    float c = smoothstep(uLens.z, uLens.z + 0.3, abs(ai.r - uLens.y));
    c *= 1.0 - ai.g * uLens.w;
    c *= uLens.x;
    for (int i = 0; i < uMaskCount; i++)
        c += maskValue(i, uv, enc) * max(uLocal[i * LOCALS + L_BLUR], 0.0);
    return clamp(c, 0.0, 1.0);
}

void main() {
    vec3 enc = texture(uSrc, vOut).rgb;
    float c = coc(vOut, enc);
    vec3 lin = toLinear(enc);
    float peak = max(lin.r, max(lin.g, lin.b));
    lin *= 1.0 + 3.0 * smoothstep(0.7, 1.0, peak);   // luces con más cuerpo
    frag = vec4(lin * c, c);
}
