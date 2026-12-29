// Desenfoque, paso 2: color en lineal, solo de lo que está fuera de la zona nítida. Así lo nítido no mancha el fondo.
in vec2 vOut;
out vec4 frag;
uniform sampler2D uCoc;

void main() {
    vec4 c = texture(uCoc, vOut);
    vec3 lin = toLinear(texture(uSrc, vOut).rgb);
    // La foto recorta las luces. Solo los puntos que brillan sobre su entorno recuperan fuerza: son los que
    // forman discos en un lente real. Una pared al sol se queda como está.
    float side = float(max(textureSize(uSrc, 0).x, textureSize(uSrc, 0).y));
    float around = dot(toLinear(textureLod(uSrc, vOut, log2(max(side * 0.02, 1.0))).rgb), LUMA);
    float light = dot(lin, LUMA);
    lin *= 1.0 + 5.0 * smoothstep(0.4, 0.9, light) * smoothstep(3.0, 8.0, light / max(around, 0.02));
    float a = max(c.b, step(0.03, c.g));
    frag = vec4(lin, 1.0) * a;
}
