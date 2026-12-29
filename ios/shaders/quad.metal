// Generado por tools/metal_shaders.py. No editar. Origen: f80a47c0552f3edcc6ebd4aa12fd595b1c56114948f3436e17651a4c072d54ae
#include <metal_stdlib>
#include <simd/simd.h>

using namespace metal;

struct _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock
{
    float4 uView;
};

struct quad_main_out
{
    float2 vOut [[user(locn0)]];
    float4 gl_Position [[position]];
};

vertex quad_main_out quad_main(constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& _28 [[buffer(0)]], uint gl_VertexIndex [[vertex_id]])
{
    quad_main_out out = {};
    float2 p = float2(float((int(gl_VertexIndex) << 1) & 2), float(int(gl_VertexIndex) & 2));
    out.vOut = _28.uView.xy + (p * _28.uView.zw);
    out.gl_Position = float4((p * 2.0) - float2(1.0), 0.0, 1.0);
    out.gl_Position.y = -(out.gl_Position.y);    // Invert Y-axis for Metal
    return out;
}

