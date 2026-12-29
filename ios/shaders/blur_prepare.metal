// Generado por tools/metal_shaders.py. No editar. Origen: 30ec72cf47ad8037633be28fbeb1c14e6934ff60ef1cb95b7f3aebbbc381bd92
#pragma clang diagnostic ignored "-Wmissing-prototypes"

#include <metal_stdlib>
#include <simd/simd.h>

using namespace metal;

struct _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock
{
    float uAspect;
    int uMaskCount;
    int uMaskEnd[8];
    float4 uStep[48];
    float4 uStepA[48];
    float4 uLocal[48];
};

struct blur_prepare_main_out
{
    float4 frag [[color(0)]];
};

struct blur_prepare_main_in
{
    float2 vOut [[user(locn0)]];
};

static inline __attribute__((always_inline))
float3 toLinear(thread float3& c)
{
    c = fast::max(c, float3(0.0));
    return mix(c / float3(12.9200000762939453125), pow((c + float3(0.054999999701976776123046875)) / float3(1.05499994754791259765625), float3(2.400000095367431640625)), step(float3(0.040449999272823333740234375), c));
}

fragment blur_prepare_main_out blur_prepare_main(blur_prepare_main_in in [[stage_in]], texture2d<float> uCoc [[texture(0)]], texture2d<float> uSrc [[texture(1)]], sampler uCocSmplr [[sampler(0)]], sampler uSrcSmplr [[sampler(1)]])
{
    blur_prepare_main_out out = {};
    float4 c = uCoc.sample(uCocSmplr, in.vOut);
    float3 param = uSrc.sample(uSrcSmplr, in.vOut).xyz;
    float3 _58 = toLinear(param);
    float3 lin = _58;
    float side = float(max(int2(uSrc.get_width(), uSrc.get_height()).x, int2(uSrc.get_width(), uSrc.get_height()).y));
    float3 param_1 = uSrc.sample(uSrcSmplr, in.vOut, level(log2(fast::max(side * 0.0199999995529651641845703125, 1.0)))).xyz;
    float3 _89 = toLinear(param_1);
    float around = dot(_89, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875));
    float light = dot(lin, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875));
    lin *= (1.0 + ((5.0 * smoothstep(0.4000000059604644775390625, 0.89999997615814208984375, light)) * smoothstep(3.0, 8.0, light / fast::max(around, 0.0199999995529651641845703125))));
    float a = fast::max(c.z, step(0.02999999932944774627685546875, c.y));
    out.frag = float4(lin, 1.0) * a;
    return out;
}

