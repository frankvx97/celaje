// Generado por tools/metal_shaders.py. No editar. Origen: b5518c41a763743789f0c236d0e87f4a9e1335409d730fe0e28554032f2a82a8
#pragma clang diagnostic ignored "-Wmissing-prototypes"

#include <metal_stdlib>
#include <simd/simd.h>

using namespace metal;

struct _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock
{
    float uAspect;
    int uMaskCount;
    int4 uMaskEnd[8];
    float4 uStep[48];
    float4 uStepA[48];
    float4 uLocal[48];
    float4 uFocus;
    float uReach;
};

struct blur_coc_main_out
{
    float4 frag [[color(0)]];
};

struct blur_coc_main_in
{
    float2 vOut [[user(locn0)]];
};

static inline __attribute__((always_inline))
float2 snapped(thread const float3& enc, constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_71, texture2d<float> uSrc, sampler uSrcSmplr, texture2d<float> uAi, sampler uAiSmplr, thread float2& vOut)
{
    float2 here = uAi.sample(uAiSmplr, vOut).xy;
    float2 lo = here;
    float2 hi = here;
    float2 _655;
    if (v_71.uAspect > 1.0)
    {
        _655 = float2(1.0, v_71.uAspect);
    }
    else
    {
        _655 = float2(1.0 / v_71.uAspect, 1.0);
    }
    float2 k = _655;
    float2 size = float2(int2(uAi.get_width(), uAi.get_height()));
    float step1 = 4.5 / fast::max(size.x, size.y);
    float3 sum = float3(here, 1.0) * 0.60000002384185791015625;
    for (int i = 0; i < 28; i++)
    {
        float r = sqrt((float(i) + 0.5) / 28.0);
        float t = float(i) * 2.3999631404876708984375;
        float2 at = vOut + (((float2(cos(t), sin(t)) * r) * step1) * k);
        float2 s = uAi.sample(uAiSmplr, at).xy;
        float3 d = uSrc.sample(uSrcSmplr, at).xyz - enc;
        lo = fast::min(lo, s);
        hi = fast::max(hi, s);
        sum += (float3(s, 1.0) * exp(((-dot(d, d)) * 70.0) - (r * r)));
    }
    float2 span = hi - lo;
    float2 side = smoothstep(float2(0.100000001490116119384765625), float2(0.89999997615814208984375), ((sum.xy / float2(sum.z)) - lo) / fast::max(span, float2(0.001000000047497451305389404296875)));
    return mix(here, lo + (span * side), smoothstep(float2(0.039999999105930328369140625), float2(0.100000001490116119384765625), span));
}

static inline __attribute__((always_inline))
float outlineValue(thread const float& layer, thread const float2& uv, thread const float3& srcEnc, texture2d_array<float> uMaskTex, sampler uMaskTexSmplr, texture2d<float> uSrc, sampler uSrcSmplr)
{
    float3 _416 = float3(uv, layer);
    float2 m = uMaskTex.sample(uMaskTexSmplr, _416.xy, uint(round(_416.z)), level(0.0)).xy;
    if (m.y < 0.0040000001899898052215576171875)
    {
        return m.x;
    }
    float2 size = float2(int2(uSrc.get_width(), uSrc.get_height()));
    float lod = fast::max(log2(fast::max(size.x, size.y) / 1024.0), 0.0);
    float detail = dot(srcEnc - uSrc.sample(uSrcSmplr, uv, level(lod)).xyz, float3(0.100000001490116119384765625, 0.300000011920928955078125, 0.60000002384185791015625));
    return fast::clamp(m.x + ((m.y * 8.0) * detail), 0.0, 1.0);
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

static inline __attribute__((always_inline))
float toSrgb1(thread const float& c)
{
    float3 param = float3(c);
    float3 _134 = toSrgb(param);
    return _134.x;
}

static inline __attribute__((always_inline))
float3 cbrt3(thread const float3& v)
{
    return sign(v) * pow(abs(v), float3(0.3333333432674407958984375));
}

static inline __attribute__((always_inline))
float3 linToLab(thread const float3& c)
{
    float3 lms = float3(dot(c, float3(0.4122214615345001220703125, 0.536332547664642333984375, 0.0514459945261478424072265625)), dot(c, float3(0.21190349757671356201171875, 0.680699527263641357421875, 0.10739696025848388671875)), dot(c, float3(0.0883024632930755615234375, 0.28171885013580322265625, 0.629978716373443603515625)));
    float3 param = lms;
    lms = cbrt3(param);
    return float3(dot(lms, float3(0.2104542553424835205078125, 0.793617784976959228515625, -0.004072046838700771331787109375)), dot(lms, float3(1.9779984951019287109375, -2.428592205047607421875, 0.4505937099456787109375)), dot(lms, float3(0.025904037058353424072265625, 0.782771766185760498046875, -0.8086757659912109375)));
}

static inline __attribute__((always_inline))
float shapeValue(thread const int& type, thread const float4& a, thread const float2& b, thread const float2& uv, thread const float3& srcEnc, constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_71)
{
    float m = 0.0;
    if (type == 1)
    {
        float2 k = float2(v_71.uAspect, 1.0);
        float2 d = (a.zw - a.xy) * k;
        float t = dot((uv - a.xy) * k, d) / fast::max(dot(d, d), 9.9999999747524270787835121154785e-07);
        m = 1.0 - smoothstep(0.0, 1.0, t);
    }
    else
    {
        if (type == 2)
        {
            float2 p = (uv - a.xy) * float2(v_71.uAspect, 1.0);
            float s = sin(b.x);
            float c = cos(b.x);
            p = float2((c * p.x) + (s * p.y), ((-s) * p.x) + (c * p.y)) / fast::max(a.zw, float2(9.9999997473787516355514526367188e-05));
            m = 1.0 - smoothstep(1.0 - fast::max(b.y, 0.00999999977648258209228515625), 1.0, length(p));
        }
        else
        {
            if (type == 3)
            {
                float3 param = srcEnc;
                float3 _300 = toLinear(param);
                float param_1 = dot(_300, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875));
                float l = toSrgb1(param_1);
                float f = fast::max(a.z, 0.004999999888241291046142578125);
                m = smoothstep(a.x - f, a.x, l) * (1.0 - smoothstep(a.y, a.y + f, l));
                if (a.x <= 0.001000000047497451305389404296875)
                {
                    m = 1.0 - smoothstep(a.y, a.y + f, l);
                }
                if (a.y >= 0.999000012874603271484375)
                {
                    m = smoothstep(a.x - f, a.x, l);
                }
                bool _363 = a.x <= 0.001000000047497451305389404296875;
                bool _369;
                if (_363)
                {
                    _369 = a.y >= 0.999000012874603271484375;
                }
                else
                {
                    _369 = _363;
                }
                if (_369)
                {
                    m = 1.0;
                }
            }
            else
            {
                if (type == 4)
                {
                    float3 param_2 = srcEnc;
                    float3 _380 = toLinear(param_2);
                    float3 param_3 = _380;
                    float3 d_1 = linToLab(param_3) - a.xyz;
                    float dist = length(d_1 * float3(0.449999988079071044921875, 1.60000002384185791015625, 1.60000002384185791015625));
                    m = 1.0 - smoothstep(a.w * 0.5, a.w, dist);
                }
            }
        }
    }
    return m;
}

static inline __attribute__((always_inline))
float maskValue(thread const int& i, thread const float2& uv, thread const float3& srcEnc, constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_71, texture2d_array<float> uMaskTex, sampler uMaskTexSmplr, texture2d<float> uSrc, sampler uSrcSmplr)
{
    float4 st = float4(0.0);
    int _478;
    if (i == 0)
    {
        _478 = 0;
    }
    else
    {
        _478 = v_71.uMaskEnd[i - 1].x;
    }
    float _592;
    float _605;
    for (int k = _478; k < v_71.uMaskEnd[i].x; k++)
    {
        int code = int(v_71.uStep[k].x + 0.5);
        if (code == 0)
        {
            float param = v_71.uStep[k].y;
            float2 param_1 = uv;
            float3 param_2 = srcEnc;
            st = float4(outlineValue(param, param_1, param_2, uMaskTex, uMaskTexSmplr, uSrc, uSrcSmplr), st.xyz);
        }
        else
        {
            if (code < 10)
            {
                int param_3 = code;
                float4 param_4 = v_71.uStepA[k];
                float2 param_5 = v_71.uStep[k].zw;
                float2 param_6 = uv;
                float3 param_7 = srcEnc;
                st = float4(shapeValue(param_3, param_4, param_5, param_6, param_7, v_71), st.xyz);
            }
            else
            {
                if (code == 10)
                {
                    float3 _565 = float3(uv, v_71.uStep[k].y);
                    float2 r = uMaskTex.sample(uMaskTexSmplr, _565.xy, uint(round(_565.z)), level(0.0)).xy;
                    st.x = mix(r.x, 1.0 - r.y, st.x);
                }
                else
                {
                    if (code == 11)
                    {
                        st.x = 1.0 - st.x;
                    }
                    else
                    {
                        if (code == 12)
                        {
                            _592 = st.y * (1.0 - st.x);
                        }
                        else
                        {
                            if (code == 13)
                            {
                                _605 = (st.x + st.y) - (st.x * st.y);
                            }
                            else
                            {
                                _605 = st.x * st.y;
                            }
                            _592 = _605;
                        }
                        float v = _592;
                        st = float4(v, st.zw, 0.0);
                    }
                }
            }
        }
    }
    return st.x;
}

static inline __attribute__((always_inline))
float localValue(thread const int& mask, thread const int& k, constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_71)
{
    return v_71.uLocal[(mask * 6) + (k / 4)][k % 4];
}

fragment blur_coc_main_out blur_coc_main(blur_coc_main_in in [[stage_in]], constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_71 [[buffer(0)]], texture2d_array<float> uMaskTex [[texture(0)]], texture2d<float> uSrc [[texture(1)]], texture2d<float> uAi [[texture(2)]], sampler uMaskTexSmplr [[sampler(0)]], sampler uSrcSmplr [[sampler(1)]], sampler uAiSmplr [[sampler(2)]])
{
    blur_coc_main_out out = {};
    float3 enc = uSrc.sample(uSrcSmplr, in.vOut).xyz;
    float3 param = enc;
    float2 ai = snapped(param, v_71, uSrc, uSrcSmplr, uAi, uAiSmplr, in.vOut);
    float far = (fast::max(v_71.uFocus.y - ai.x, 0.0) / fast::max(v_71.uFocus.y, 0.300000011920928955078125)) * v_71.uFocus.x;
    float near = (fast::max(ai.x - v_71.uFocus.z, 0.0) / fast::max(1.0 - v_71.uFocus.z, 0.300000011920928955078125)) * v_71.uFocus.x;
    float keep = 1.0 - (ai.y * v_71.uFocus.w);
    near *= keep;
    float local = 0.0;
    for (int i = 0; i < v_71.uMaskCount; i++)
    {
        int param_1 = i;
        float2 param_2 = in.vOut;
        float3 param_3 = enc;
        int param_4 = i;
        int param_5 = 14;
        local += (maskValue(param_1, param_2, param_3, v_71, uMaskTex, uMaskTexSmplr, uSrc, uSrcSmplr) * fast::max(localValue(param_4, param_5, v_71), 0.0));
    }
    far = fast::clamp((far * step(0.0199999995529651641845703125, keep)) + local, 0.0, 1.0);
    near = fast::clamp(near, 0.0, 1.0);
    float open = fast::max(keep, fast::min(local * 8.0, 1.0));
    float behind = (smoothstep(0.0, 0.0040000001899898052215576171875, far) * open) * open;
    float seen = fast::max(smoothstep(0.1500000059604644775390625, 1.2999999523162841796875, far * v_71.uReach) * open, smoothstep(0.1500000059604644775390625, 1.2999999523162841796875, near * v_71.uReach));
    out.frag = float4(sqrt(far) * behind, sqrt(near), behind, seen);
    return out;
}

