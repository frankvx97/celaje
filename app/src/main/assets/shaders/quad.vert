#version 300 es
// Triángulo que cubre toda la pantalla. uView: desplazamiento y escala en coordenadas de salida.
uniform vec4 uView;
out highp vec2 vOut;
void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    vOut = uView.xy + p * uView.zw;
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}
