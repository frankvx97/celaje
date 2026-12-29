// Generado por tools/metal_shaders.py. No editar. Origen: 98bce12e399bd75a85434ae2b1572e93167b132c89893933c07557bbb812491e
#pragma clang diagnostic ignored "-Wmissing-prototypes"

#include <metal_stdlib>
#include <simd/simd.h>

using namespace metal;

// Implementation of the GLSL mod() function, which is slightly different than Metal fmod()
template<typename Tx, typename Ty>
inline Tx mod(Tx x, Ty y)
{
    return x - y * floor(x / y);
}

struct _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock
{
    float uAspect;
    int uMaskCount;
    int4 uMaskEnd[8];
    float4 uStep[48];
    float4 uStepA[48];
    float4 uLocal[48];
    float uRadius;
    int uLens;
};

struct blur_gather_main_out
{
    float4 frag [[color(0)]];
};

struct blur_gather_main_in
{
    float2 vOut [[user(locn0)]];
};

static inline __attribute__((always_inline))
float3 tap(thread const int& i, thread const int& n, constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_111)
{
    float r = sqrt((float(i) + 0.5) / float(n));
    float t = float(i) * 2.3999631404876708984375;
    float2 o = float2(cos(t), sin(t)) * r;
    if (v_111.uLens == 2)
    {
        float s = mod(t + 1.5707962512969970703125, 1.256637096405029296875) - 0.628318488597869873046875;
        o *= ((0.809017002582550048828125 / cos(s)) * 1.12000000476837158203125);
    }
    else
    {
        if (v_111.uLens == 4)
        {
            o *= float2(0.60000002384185791015625, 1.14999997615814208984375);
        }
    }
    return float3(o, r);
}

static inline __attribute__((always_inline))
float lens(thread const float& t, constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_111)
{
    float v = 1.0 - smoothstep(0.920000016689300537109375, 1.08000004291534423828125, t);
    if (v_111.uLens == 1)
    {
        v *= (0.3499999940395355224609375 + (1.5 * smoothstep(0.60000002384185791015625, 0.949999988079071044921875, t)));
    }
    else
    {
        if (v_111.uLens == 3)
        {
            v *= (0.039999999105930328369140625 + smoothstep(0.4199999868869781494140625, 0.62000000476837158203125, t));
        }
    }
    return v;
}

static inline __attribute__((always_inline))
float3 settle(thread const float4& sum)
{
    float3 c = sum.xyz / float3(fast::max(sum.w, 9.9999997473787516355514526367188e-06));
    return c / float3(1.0 + fast::max(fast::max(c.x, fast::max(c.y, c.z)) - 1.0, 0.0));
}

static inline __attribute__((always_inline))
float3 toLinear(thread float3& c)
{
    c = fast::max(c, float3(0.0));
    return mix(c / float3(12.9200000762939453125), pow((c + float3(0.054999999701976776123046875)) / float3(1.05499994754791259765625), float3(2.400000095367431640625)), step(float3(0.040449999272823333740234375), c));
}

static inline __attribute__((always_inline))
float3 toSrgb(thread float3& c)
{
    c = fast::max(c, float3(0.0));
    return mix(c * 12.9200000762939453125, (pow(c, float3(0.4166666567325592041015625)) * 1.05499994754791259765625) - float3(0.054999999701976776123046875), step(float3(0.003130800090730190277099609375), c));
}

fragment blur_gather_main_out blur_gather_main(blur_gather_main_in in [[stage_in]], constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_111 [[buffer(0)]], texture2d<float> uPre [[texture(0)]], texture2d<float> uCoc [[texture(1)]], texture2d<float> uSrc [[texture(2)]], sampler uPreSmplr [[sampler(0)]], sampler uCocSmplr [[sampler(1)]], sampler uSrcSmplr [[sampler(2)]])
{
    blur_gather_main_out out = {};
    float2 _231;
    if (v_111.uAspect > 1.0)
    {
        _231 = float2(1.0, v_111.uAspect);
    }
    else
    {
        _231 = float2(1.0 / v_111.uAspect, 1.0);
    }
    float2 k = _231;
    float side = float(max(int2(uPre.get_width(), uPre.get_height()).x, int2(uPre.get_width(), uPre.get_height()).y));
    float px = v_111.uRadius * side;
    float4 self = uCoc.sample(uCocSmplr, in.vOut, level(0.0));
    float _277;
    if (self.z > 0.0199999995529651641845703125)
    {
        _277 = self.x / self.z;
    }
    else
    {
        _277 = 0.0;
    }
    float own = _277;
    own *= own;
    float4 wide = uCoc.sample(uCocSmplr, in.vOut, level(log2(fast::max(px * 0.5, 2.0))));
    float _304;
    if (wide.z > 0.0040000001899898052215576171875)
    {
        _304 = wide.x / wide.z;
    }
    else
    {
        _304 = 0.0;
    }
    float back = _304;
    back *= back;
    float ahead = self.y;
    for (int i = 0; i < 16; i++)
    {
        int param = i;
        int param_1 = 16;
        float3 o = tap(param, param_1, v_111);
        ahead = fast::max(ahead, uCoc.sample(uCocSmplr, (in.vOut + ((o.xy * v_111.uRadius) * k)), level(log2(fast::max(px * 0.25, 1.0)))).y);
    }
    if (((self.w <= 0.0) && (back <= 0.0)) && (ahead <= 0.0199999995529651641845703125))
    {
        out.frag = float4(uSrc.sample(uSrcSmplr, in.vOut).xyz, 0.0);
        return out;
    }
    float reach = fast::max(mix(back, own, smoothstep(0.0, 0.07999999821186065673828125, own / fast::max(back, 9.9999997473787516355514526367188e-05))), 1.0 / px);
    float lod = fast::max(log2(fast::max((reach * px) * 0.18090023100376129150390625, 1.0)), 0.0);
    float4 sum = float4(0.0);
    for (int i_1 = 0; i_1 < 96; i_1++)
    {
        int param_2 = i_1;
        int param_3 = 96;
        float3 o_1 = tap(param_2, param_3, v_111);
        float2 at = in.vOut + (((o_1.xy * reach) * v_111.uRadius) * k);
        float4 c = uCoc.sample(uCocSmplr, at, level(lod));
        float q = c.x / fast::max(c.z, 0.001000000047497451305389404296875);
        float param_4 = (o_1.z * reach) / fast::max(fast::min(q * q, reach), 9.9999997473787516355514526367188e-05);
        sum += ((uPre.sample(uPreSmplr, at, level(lod)) * c.z) * lens(param_4, v_111));
    }
    float3 _471;
    if (sum.w > 9.9999997473787516355514526367188e-05)
    {
        float4 param_5 = sum;
        _471 = settle(param_5);
    }
    else
    {
        float3 param_6 = uSrc.sample(uSrcSmplr, in.vOut).xyz;
        float3 _483 = toLinear(param_6);
        _471 = _483;
    }
    float3 color = _471;
    float seen = self.w;
    if (ahead > 0.0199999995529651641845703125)
    {
        float wideN = fast::max(ahead * ahead, 1.0 / px);
        float lodN = fast::max(log2(fast::max((wideN * px) * 0.18090023100376129150390625, 1.0)), 0.0);
        float4 near = float4(0.0);
        float cover = 0.0;
        for (int i_2 = 0; i_2 < 96; i_2++)
        {
            int param_7 = i_2;
            int param_8 = 96;
            float3 o_2 = tap(param_7, param_8, v_111);
            float2 at_1 = in.vOut + (((o_2.xy * wideN) * v_111.uRadius) * k);
            float q_1 = uCoc.sample(uCocSmplr, at_1, level(lodN)).y;
            q_1 *= q_1;
            if (q_1 < 0.001000000047497451305389404296875)
            {
                continue;
            }
            float param_9 = (o_2.z * wideN) / q_1;
            float w = lens(param_9, v_111);
            near += (uPre.sample(uPreSmplr, at_1, level(lodN)) * w);
            cover += ((1.0 - smoothstep(0.920000016689300537109375, 1.08000004291534423828125, (o_2.z * wideN) / q_1)) * fast::min((wideN * wideN) / (q_1 * q_1), 16.0));
        }
        float over = fast::clamp(cover / 96.0, 0.0, 1.0);
        if (self.y > 0.0199999995529651641845703125)
        {
            over = fast::max(over, seen);
        }
        if (near.w > 9.9999997473787516355514526367188e-05)
        {
            float total = 1.0 - ((1.0 - seen) * (1.0 - over));
            float4 param_10 = near;
            color = mix(color, settle(param_10), float3(over / fast::max(total, 9.9999997473787516355514526367188e-05)));
            seen = total;
        }
    }
    float3 param_11 = color;
    float3 _625 = toSrgb(param_11);
    out.frag = float4(_625, seen);
    return out;
}

