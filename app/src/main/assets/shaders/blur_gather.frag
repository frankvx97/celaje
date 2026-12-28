// Desenfoque, paso 2: disco de muestras. Lo nítido nunca se mezcla con el fondo.
in vec2 vOut;
out vec4 frag;
uniform sampler2D uPre;
uniform float uRadius;    // radio máximo, fracción del lado largo
const int TAPS = 96;

void main() {
    vec2 k = uAspect > 1.0 ? vec2(1.0, uAspect) : vec2(1.0 / uAspect, 1.0);
    float self = textureLod(uPre, vOut, 0.0).a;
    float side = float(max(textureSize(uPre, 0).x, textureSize(uPre, 0).y));
    float spacing = uRadius * side * sqrt(3.14159 / float(TAPS));
    vec4 sum = vec4(0.0);
    float wsum = 0.0;
    // Junto al sujeto manda el desenfoque del entorno, para que no quede un filo casi nítido.
    float around = textureLod(uPre, vOut, log2(max(side * 0.012, 1.0))).a;
    float reach = max(max(self, around * smoothstep(0.0, 0.25, self)), 0.05);
    for (int i = 0; i < TAPS; i++) {
        float r = sqrt((float(i) + 0.5) / float(TAPS));
        float t = float(i) * 2.39996323;
        vec4 s = textureLod(uPre, vOut + vec2(cos(t), sin(t)) * r * uRadius * reach * k,
                            max(log2(max(spacing * reach, 1.0)), 0.0));
        float w = smoothstep(r * reach - 0.12, r * reach + 0.02, s.a + 0.02);
        sum += s * w;
        wsum += w;
    }
    vec3 lin = sum.rgb / max(sum.a, 1e-4);
    lin = lin / (1.0 + max(max(lin.r, max(lin.g, lin.b)) - 1.0, 0.0));
    frag = vec4(toSrgb(lin), sum.a > 1e-3 ? self : 0.0);
}
