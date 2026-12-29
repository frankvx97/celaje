// Desenfoque, paso 3: cada punto reúne la luz de los que se reparten hasta él, con la forma del lente.
in vec2 vOut;
out vec4 frag;
uniform sampler2D uPre;
uniform sampler2D uCoc;
uniform float uRadius;    // radio máximo, fracción del lado largo
uniform int uLens;        // 0 círculo, 1 burbuja, 2 cinco hojas, 3 aro, 4 óvalo
const int TAPS = 96;
const float GOLDEN = 2.39996323;

// Punto i del disco, ya con la silueta del diafragma. z: distancia al centro, de 0 a 1.
vec3 tap(int i, int n) {
    float r = sqrt((float(i) + 0.5) / float(n));
    float t = float(i) * GOLDEN;
    vec2 o = vec2(cos(t), sin(t)) * r;
    if (uLens == 2) {
        float s = mod(t + 1.5707963, 1.2566371) - 0.6283185;
        o *= 0.809017 / cos(s) * 1.12;
    } else if (uLens == 4) {
        o *= vec2(0.6, 1.15);
    }
    return vec3(o, r);
}

// Luz que llega a la distancia t del centro del disco.
float lens(float t) {
    float v = 1.0 - smoothstep(0.92, 1.08, t);
    if (uLens == 1) v *= 0.35 + 1.5 * smoothstep(0.6, 0.95, t);
    else if (uLens == 3) v *= 0.04 + smoothstep(0.42, 0.62, t);
    return v;
}

vec3 settle(vec4 sum) {
    vec3 c = sum.rgb / max(sum.a, 1e-5);
    return c / (1.0 + max(max(c.r, max(c.g, c.b)) - 1.0, 0.0));
}

void main() {
    vec2 k = uAspect > 1.0 ? vec2(1.0, uAspect) : vec2(1.0 / uAspect, 1.0);
    float side = float(max(textureSize(uPre, 0).x, textureSize(uPre, 0).y));
    float px = uRadius * side;
    vec4 self = textureLod(uCoc, vOut, 0.0);
    float own = self.b > 0.02 ? self.r / self.b : 0.0;
    own *= own;

    // En el contorno de lo nítido manda el desenfoque de lo que hay detrás, para que no quede un filo.
    vec4 wide = textureLod(uCoc, vOut, log2(max(px * 0.5, 2.0)));
    float back = wide.b > 0.004 ? wide.r / wide.b : 0.0;
    back *= back;
    // Desenfoque más fuerte de lo que tiene cerca y está delante de la zona nítida.
    float ahead = self.g;
    for (int i = 0; i < 16; i++) {
        vec3 o = tap(i, 16);
        ahead = max(ahead, textureLod(uCoc, vOut + o.xy * uRadius * k, log2(max(px * 0.25, 1.0))).g);
    }
    // Dentro de lo nítido no llega luz de nada: es buena parte de la foto y no hace falta calcularla.
    if (self.a <= 0.0 && back <= 0.0 && ahead <= 0.02) {
        frag = vec4(texture(uSrc, vOut).rgb, 0.0);
        return;
    }

    float reach = max(mix(back, own, smoothstep(0.0, 0.08, own / max(back, 1e-4))), 1.0 / px);

    float lod = max(log2(max(reach * px * sqrt(3.14159 / float(TAPS)), 1.0)), 0.0);
    vec4 sum = vec4(0.0);
    for (int i = 0; i < TAPS; i++) {
        vec3 o = tap(i, TAPS);
        vec2 at = vOut + o.xy * reach * uRadius * k;
        vec4 c = textureLod(uCoc, at, lod);
        float q = c.r / max(c.b, 1e-3);
        // Lo más lejano no se derrama sobre lo que tiene delante; lo más cercano solo llega hasta su propio radio.
        sum += textureLod(uPre, at, lod) * c.b * lens(o.z * reach / max(min(q * q, reach), 1e-4));
    }
    vec3 color = sum.a > 1e-4 ? settle(sum) : toLinear(texture(uSrc, vOut).rgb);
    float seen = self.a;

    // Lo que está delante de la zona nítida sí se derrama por encima.
    if (ahead > 0.02) {
        float wideN = max(ahead * ahead, 1.0 / px);
        float lodN = max(log2(max(wideN * px * sqrt(3.14159 / float(TAPS)), 1.0)), 0.0);
        vec4 near = vec4(0.0);
        float cover = 0.0;
        for (int i = 0; i < TAPS; i++) {
            vec3 o = tap(i, TAPS);
            vec2 at = vOut + o.xy * wideN * uRadius * k;
            float q = textureLod(uCoc, at, lodN).g;
            q *= q;
            if (q < 0.001) continue;
            float w = lens(o.z * wideN / q);
            near += textureLod(uPre, at, lodN) * w;
            cover += (1.0 - smoothstep(0.92, 1.08, o.z * wideN / q)) * min(wideN * wideN / (q * q), 16.0);
        }
        float over = clamp(cover / float(TAPS), 0.0, 1.0);
        if (self.g > 0.02) over = max(over, seen);
        if (near.a > 1e-4) {
            float total = 1.0 - (1.0 - seen) * (1.0 - over);
            color = mix(color, settle(near), over / max(total, 1e-4));
            seen = total;
        }
    }
    frag = vec4(toSrgb(color), seen);
}
