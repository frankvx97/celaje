// Generado por tools/metal_shaders.py. No editar. Origen: f92e74b1679eb2bcb9675a4d7eaca83659ea627707b19a44ffbb0642f0f2bb0a
#pragma clang diagnostic ignored "-Wmissing-prototypes"
#pragma clang diagnostic ignored "-Wmissing-braces"

#include <metal_stdlib>
#include <simd/simd.h>

using namespace metal;

template<typename T, size_t Num>
struct spvUnsafeArray
{
    T elements[Num ? Num : 1];
    
    thread T& operator [] (size_t pos) thread
    {
        return elements[pos];
    }
    constexpr const thread T& operator [] (size_t pos) const thread
    {
        return elements[pos];
    }
    
    device T& operator [] (size_t pos) device
    {
        return elements[pos];
    }
    constexpr const device T& operator [] (size_t pos) const device
    {
        return elements[pos];
    }
    
    constexpr const constant T& operator [] (size_t pos) const constant
    {
        return elements[pos];
    }
    
    threadgroup T& operator [] (size_t pos) threadgroup
    {
        return elements[pos];
    }
    constexpr const threadgroup T& operator [] (size_t pos) const threadgroup
    {
        return elements[pos];
    }
};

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
    float uBlurOn;
    float uCurveOn;
    float3x3 uGeo;
    float2 uSrcSize;
    float2 uOutSize;
    float uPx;
    float uDetail;
    float3 uAir;
    float4 uGlobal[12];
    float4 uMix[8];
    float4 uGrade[4];
    int uShowMask;
    int uMaskOnly;
    int uSplit;
    float3 uBackdrop;
};

constant spvUnsafeArray<float, 9> _1183 = spvUnsafeArray<float, 9>({ 0.449999988079071044921875, 1.0, 1.7999999523162841796875, 2.480000019073486328125, 3.400000095367431640625, 4.55000019073486328125, 5.30000019073486328125, 6.05000019073486328125, 6.7332000732421875 });

struct develop_main_out
{
    float4 frag [[color(0)]];
};

struct develop_main_in
{
    float2 vOut [[user(locn0)]];
};

static inline __attribute__((always_inline))
float G(thread const int& k, constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_119)
{
    return v_119.uGlobal[k / 4][k % 4];
}

static inline __attribute__((always_inline))
float2 lensWarp(thread const float2& uv, thread const float& k, constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_119)
{
    float2 c = (uv - float2(0.5)) * float2(v_119.uAspect, 1.0);
    float r2 = dot(c, c) / (0.25 * ((v_119.uAspect * v_119.uAspect) + 1.0));
    float _871;
    if (k > 0.0)
    {
        _871 = 1.0 / (1.0 + k);
    }
    else
    {
        _871 = 1.0;
    }
    float fit = _871;
    return float2(0.5) + (((uv - float2(0.5)) * (1.0 + (k * r2))) * fit);
}

static inline __attribute__((always_inline))
float outlineValue(thread const float& layer, thread const float2& uv, thread const float3& srcEnc, texture2d_array<float> uMaskTex, sampler uMaskTexSmplr, texture2d<float> uSrc, sampler uSrcSmplr)
{
    float3 _535 = float3(uv, layer);
    float2 m = uMaskTex.sample(uMaskTexSmplr, _535.xy, uint(round(_535.z)), level(0.0)).xy;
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
    float3 _190 = toSrgb(param);
    return _190.x;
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
float shapeValue(thread const int& type, thread const float4& a, thread const float2& b, thread const float2& uv, thread const float3& srcEnc, constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_119)
{
    float m = 0.0;
    if (type == 1)
    {
        float2 k = float2(v_119.uAspect, 1.0);
        float2 d = (a.zw - a.xy) * k;
        float t = dot((uv - a.xy) * k, d) / fast::max(dot(d, d), 9.9999999747524270787835121154785e-07);
        m = 1.0 - smoothstep(0.0, 1.0, t);
    }
    else
    {
        if (type == 2)
        {
            float2 p = (uv - a.xy) * float2(v_119.uAspect, 1.0);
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
                float3 _420 = toLinear(param);
                float param_1 = dot(_420, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875));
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
                bool _482 = a.x <= 0.001000000047497451305389404296875;
                bool _488;
                if (_482)
                {
                    _488 = a.y >= 0.999000012874603271484375;
                }
                else
                {
                    _488 = _482;
                }
                if (_488)
                {
                    m = 1.0;
                }
            }
            else
            {
                if (type == 4)
                {
                    float3 param_2 = srcEnc;
                    float3 _499 = toLinear(param_2);
                    float3 param_3 = _499;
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
float maskValue(thread const int& i, thread const float2& uv, thread const float3& srcEnc, constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_119, texture2d_array<float> uMaskTex, sampler uMaskTexSmplr, texture2d<float> uSrc, sampler uSrcSmplr)
{
    float4 st = float4(0.0);
    int _597;
    if (i == 0)
    {
        _597 = 0;
    }
    else
    {
        _597 = v_119.uMaskEnd[i - 1].x;
    }
    float _711;
    float _724;
    for (int k = _597; k < v_119.uMaskEnd[i].x; k++)
    {
        int code = int(v_119.uStep[k].x + 0.5);
        if (code == 0)
        {
            float param = v_119.uStep[k].y;
            float2 param_1 = uv;
            float3 param_2 = srcEnc;
            st = float4(outlineValue(param, param_1, param_2, uMaskTex, uMaskTexSmplr, uSrc, uSrcSmplr), st.xyz);
        }
        else
        {
            if (code < 10)
            {
                int param_3 = code;
                float4 param_4 = v_119.uStepA[k];
                float2 param_5 = v_119.uStep[k].zw;
                float2 param_6 = uv;
                float3 param_7 = srcEnc;
                st = float4(shapeValue(param_3, param_4, param_5, param_6, param_7, v_119), st.xyz);
            }
            else
            {
                if (code == 10)
                {
                    float3 _684 = float3(uv, v_119.uStep[k].y);
                    float2 r = uMaskTex.sample(uMaskTexSmplr, _684.xy, uint(round(_684.z)), level(0.0)).xy;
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
                            _711 = st.y * (1.0 - st.x);
                        }
                        else
                        {
                            if (code == 13)
                            {
                                _724 = (st.x + st.y) - (st.x * st.y);
                            }
                            else
                            {
                                _724 = st.x * st.y;
                            }
                            _711 = _724;
                        }
                        float v = _711;
                        st = float4(v, st.zw, 0.0);
                    }
                }
            }
        }
    }
    return st.x;
}

static inline __attribute__((always_inline))
float localValue(thread const int& mask, thread const int& k, constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_119)
{
    return v_119.uLocal[(mask * 6) + (k / 4)][k % 4];
}

static inline __attribute__((always_inline))
float3 fetchSrc(thread const float2& uv, thread const float& lod, thread const float& fringe, texture2d<float> uSrc, sampler uSrcSmplr)
{
    float f = fringe * 0.0040000001899898052215576171875;
    if (f == 0.0)
    {
        return uSrc.sample(uSrcSmplr, uv, level(lod)).xyz;
    }
    float2 c = uv - float2(0.5);
    return float3(uSrc.sample(uSrcSmplr, (float2(0.5) + (c * (1.0 + f))), level(lod)).x, uSrc.sample(uSrcSmplr, uv, level(lod)).y, uSrc.sample(uSrcSmplr, (float2(0.5) + (c * (1.0 - f))), level(lod)).z);
}

static inline __attribute__((always_inline))
float3 denoise(thread const float2& uv, thread const float3& c, thread const float& lod, thread const float2& step1, thread const float& luma, thread const float& chroma, texture2d<float> uSrc, sampler uSrcSmplr)
{
    float3 sum = c;
    float wsum = 1.0;
    float y0 = dot(c, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875));
    float sigma = 0.0199999995529651641845703125 + (0.100000001490116119384765625 * luma);
    for (int y = -2; y <= 2; y++)
    {
        for (int x = -2; x <= 2; x++)
        {
            if ((x == 0) && (y == 0))
            {
                continue;
            }
            float2 o = float2(float(x), float(y));
            float3 s = uSrc.sample(uSrcSmplr, (uv + ((o * step1) * 1.39999997615814208984375)), level(lod)).xyz;
            float d = (dot(s, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875)) - y0) / sigma;
            float w = exp(((-dot(o, o)) * 0.180000007152557373046875) - (d * d));
            sum += (s * w);
            wsum += w;
        }
    }
    float3 smoothC = sum / float3(wsum);
    float y1 = mix(y0, dot(smoothC, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875)), fast::min(luma * 1.39999997615814208984375, 1.0));
    float3 ch = c - float3(y0);
    if (chroma > 0.0)
    {
        float3 cs = float3(0.0);
        float cw = 0.0;
        for (int y_1 = -2; y_1 <= 2; y_1++)
        {
            for (int x_1 = -2; x_1 <= 2; x_1++)
            {
                float2 o_1 = float2(float(x_1), float(y_1));
                float3 s_1 = uSrc.sample(uSrcSmplr, (uv + ((o_1 * step1) * 3.0)), level(lod + 1.5)).xyz;
                float sy = dot(s_1, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875));
                float3 sc = s_1 - float3(sy);
                float d_1 = (sy - y0) / 0.119999997317790985107421875;
                float e = length(sc - ch) / 0.25;
                float w_1 = exp((((-dot(o_1, o_1)) * 0.119999997317790985107421875) - (d_1 * d_1)) - (e * e));
                cs += (sc * w_1);
                cw += w_1;
            }
        }
        ch = mix(ch, cs / float3(fast::max(cw, 9.9999997473787516355514526367188e-05)), float3(chroma));
    }
    return float3(y1) + ch;
}

static inline __attribute__((always_inline))
float lumaEnc(thread const float3& enc)
{
    float3 param = enc;
    float3 _841 = toLinear(param);
    float param_1 = dot(_841, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875));
    return toSrgb1(param_1);
}

static inline __attribute__((always_inline))
float toLinear1(thread const float& c)
{
    float3 param = float3(c);
    float3 _182 = toLinear(param);
    return _182.x;
}

static inline __attribute__((always_inline))
float bandWeight(thread const float& hue, thread const int& band)
{
    float _1148;
    if (hue < 0.449999988079071044921875)
    {
        _1148 = hue + 6.283185482025146484375;
    }
    else
    {
        _1148 = hue;
    }
    float h = _1148;
    if (band == 0)
    {
        float _1163;
        if (h < 1.0)
        {
            _1163 = 1.0 - smoothstep(0.449999988079071044921875, 1.0, h);
        }
        else
        {
            _1163 = smoothstep(6.05000019073486328125, 6.7332000732421875, h);
        }
        return _1163;
    }
    return smoothstep(_1183[band - 1], _1183[band], h) * (1.0 - smoothstep(_1183[band], _1183[band + 1], h));
}

static inline __attribute__((always_inline))
float3 labToLin(thread const float3& c)
{
    float3 lms = float3((c.x + (0.3963377773761749267578125 * c.y)) + (0.21580375730991363525390625 * c.z), (c.x - (0.1055613458156585693359375 * c.y)) - (0.06385417282581329345703125 * c.z), (c.x - (0.089484177529811859130859375 * c.y)) - (1.2914855480194091796875 * c.z));
    lms = (lms * lms) * lms;
    return float3(dot(lms, float3(4.076741695404052734375, -3.30771160125732421875, 0.2309699356555938720703125)), dot(lms, float3(-1.26843798160552978515625, 2.60975742340087890625, -0.341319382190704345703125)), dot(lms, float3(-0.0041960864327847957611083984375, -0.70341861248016357421875, 1.7076146602630615234375)));
}

static inline __attribute__((always_inline))
float hash(thread const float2& p)
{
    float3 p3 = fract(p.xyx * 0.103100001811981201171875);
    p3 += float3(dot(p3, p3.yzx + float3(33.3300018310546875)));
    return fract((p3.x + p3.y) * p3.z);
}

static inline __attribute__((always_inline))
float _noise(thread const float2& p)
{
    float2 i = floor(p);
    float2 f = fract(p);
    f = (f * f) * (float2(3.0) - (f * 2.0));
    float2 param = i;
    float2 param_1 = i + float2(1.0, 0.0);
    float2 param_2 = i + float2(0.0, 1.0);
    float2 param_3 = i + float2(1.0);
    return mix(mix(hash(param), hash(param_1), f.x), mix(hash(param_2), hash(param_3), f.x), f.y);
}

fragment develop_main_out develop_main(develop_main_in in [[stage_in]], constant _RESERVED_IDENTIFIER_FIXUP_gl_DefaultUniformBlock& v_119 [[buffer(0)]], texture2d_array<float> uMaskTex [[texture(0)]], texture2d<float> uSrc [[texture(1)]], texture2d<float> uAnalysis [[texture(2)]], texture2d<float> uBlur [[texture(3)]], texture2d<float> uAi [[texture(4)]], texture2d<float> uSoft [[texture(5)]], texture2d<float> uCurve [[texture(6)]], sampler uMaskTexSmplr [[sampler(0)]], sampler uSrcSmplr [[sampler(1)]], sampler uAnalysisSmplr [[sampler(2)]], sampler uBlurSmplr [[sampler(3)]], sampler uAiSmplr [[sampler(4)]], sampler uSoftSmplr [[sampler(5)]], sampler uCurveSmplr [[sampler(6)]], float4 gl_FragCoord [[position]])
{
    develop_main_out out = {};
    float3 g = v_119.uGeo * float3(in.vOut, 1.0);
    int param = 36;
    float2 param_1 = g.xy / float2(g.z);
    float param_2 = G(param, v_119) * 0.25;
    float2 uv = lensWarp(param_1, param_2, v_119);
    bool _1239 = g.z <= 0.0;
    bool _1249;
    if (!_1239)
    {
        _1249 = any(uv < float2(-0.0010999999940395355224609375));
    }
    else
    {
        _1249 = _1239;
    }
    bool _1258;
    if (!_1249)
    {
        _1258 = any(uv > float2(1.00109994411468505859375));
    }
    else
    {
        _1258 = _1249;
    }
    bool _1266;
    if (!_1258)
    {
        _1266 = any(in.vOut < float2(0.0));
    }
    else
    {
        _1266 = _1258;
    }
    bool _1273;
    if (!_1266)
    {
        _1273 = any(in.vOut > float2(1.0));
    }
    else
    {
        _1273 = _1266;
    }
    if (_1273)
    {
        out.frag = float4(v_119.uBackdrop, 1.0);
        return out;
    }
    float lod = fast::max(log2(fast::max(v_119.uPx, 0.001000000047497451305389404296875)), 0.0);
    float3 src = uSrc.sample(uSrcSmplr, uv, level(lod)).xyz;
    if (v_119.uSplit == 1)
    {
        out.frag = float4(src, 1.0);
        return out;
    }
    spvUnsafeArray<float, 24> p;
    for (int k = 0; k < 24; k++)
    {
        int param_3 = k;
        p[k] = G(param_3, v_119);
    }
    float shown = 0.0;
    for (int i = 0; i < v_119.uMaskCount; i++)
    {
        int param_4 = i;
        float2 param_5 = uv;
        float3 param_6 = src;
        float m = maskValue(param_4, param_5, param_6, v_119, uMaskTex, uMaskTexSmplr, uSrc, uSrcSmplr);
        if (i == v_119.uShowMask)
        {
            shown = m;
        }
        if (m > 0.0)
        {
            for (int k_1 = 0; k_1 < 24; k_1++)
            {
                int param_7 = i;
                int param_8 = k_1;
                p[k_1] += (m * localValue(param_7, param_8, v_119));
            }
        }
    }
    if (v_119.uMaskOnly == 1)
    {
        out.frag = float4(float3(shown), 1.0);
        return out;
    }
    float reach = fast::max(v_119.uPx, v_119.uDetail);
    float2 step1 = float2(reach) / v_119.uSrcSize;
    float dlod = fast::max(log2(reach), 0.0);
    float2 param_9 = uv;
    float param_10 = lod;
    float param_11 = p[18];
    float3 enc = fetchSrc(param_9, param_10, param_11, uSrc, uSrcSmplr);
    float vis = v_119.uDetail / reach;
    bool _1433 = p[13] > 0.0;
    bool _1440;
    if (!_1433)
    {
        _1440 = p[17] > 0.0;
    }
    else
    {
        _1440 = _1433;
    }
    if (_1440)
    {
        float2 param_12 = uv;
        float3 param_13 = enc;
        float param_14 = dlod;
        float2 param_15 = step1;
        float param_16 = fast::clamp(p[13], 0.0, 1.0);
        float param_17 = fast::clamp(p[17], 0.0, 1.0);
        enc = denoise(param_12, param_13, param_14, param_15, param_16, param_17, uSrc, uSrcSmplr);
    }
    float detail = 0.0;
    if (p[12] != 0.0)
    {
        int param_18 = 24;
        float r = G(param_18, v_119);
        float l0 = dot(enc, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875));
        float acc = 0.0;
        float grad = 0.0;
        for (int i_1 = 0; i_1 < 8; i_1++)
        {
            float t = float(i_1) * 0.785398185253143310546875;
            float d = dot(uSrc.sample(uSrcSmplr, (uv + ((float2(cos(t), sin(t)) * step1) * r)), level(dlod)).xyz, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875));
            acc += d;
            grad = fast::max(grad, abs(d - l0));
        }
        float hp = l0 - (acc / 8.0);
        int param_19 = 25;
        int param_20 = 25;
        float edge = smoothstep(G(param_19, v_119) * 0.0199999995529651641845703125, (G(param_20, v_119) * 0.119999997317790985107421875) + 9.9999997473787516355514526367188e-05, grad);
        hp /= (1.0 + (abs(hp) * 6.0));
        int param_21 = 25;
        detail = (((hp * p[12]) * 2.2000000476837158203125) * mix(edge, 1.0, 1.0 - step(0.001000000047497451305389404296875, G(param_21, v_119)))) * mix(vis, 1.0, 0.4000000059604644775390625);
    }
    float4 an = uAnalysis.sample(uAnalysisSmplr, uv);
    float3 param_22 = enc;
    float lSrc = lumaEnc(param_22);
    float base = fast::clamp((an.x * lSrc) + an.y, 0.0, 1.0);
    float soft1 = an.w;
    if (v_119.uBlurOn > 0.5)
    {
        float4 b = uBlur.sample(uBlurSmplr, uv);
        float w = b.w;
        enc = mix(enc, b.xyz, float3(w));
        detail *= (1.0 - w);
        float3 param_23 = enc;
        float lb = lumaEnc(param_23);
        soft1 = mix(soft1, lb, w);
        lSrc = lb;
        base = mix(base, lb, w);
    }
    float3 param_24 = enc;
    float3 _1615 = toLinear(param_24);
    float3 lin = _1615;
    float y0 = fast::max(dot(lin, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875)), 9.9999997473787516355514526367188e-06);
    int param_25 = 37;
    if (G(param_25, v_119) != 0.0)
    {
        float2 c = (uv - float2(0.5)) * 2.0;
        int param_26 = 37;
        lin *= exp2(((G(param_26, v_119) * 1.60000002384185791015625) * dot(c, c)) * 0.5);
    }
    if (p[11] != 0.0)
    {
        float d_1 = fast::clamp(p[11], -1.0, 1.0);
        if (d_1 > 0.0)
        {
            float t_1 = fast::max(1.0 - ((0.920000016689300537109375 * d_1) * an.z), 0.119999997317790985107421875);
            float3 j = (lin - (v_119.uAir * (1.0 - t_1))) / float3(t_1);
            float jy = fast::max(dot(j, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875)), 0.0);
            lin = fast::max(mix(float3(jy), j, float3(1.0 + (0.100000001490116119384765625 * d_1))), float3(0.0)) * (1.0 + ((0.3499999940395355224609375 * d_1) * an.z));
        }
        else
        {
            lin = mix(lin, v_119.uAir * 0.85000002384185791015625, float3((-d_1) * (0.25 + (0.5 * an.z))));
        }
    }
    float3 wb = float3((1.0 + (0.4199999868869781494140625 * p[6])) + (0.119999997317790985107421875 * p[7]), (1.0 + (0.039999999105930328369140625 * p[6])) - (0.2599999904632568359375 * p[7]), (1.0 - (0.4799999892711639404296875 * p[6])) + (0.119999997317790985107421875 * p[7]));
    wb = fast::max(wb, float3(0.0500000007450580596923828125));
    lin *= (wb / float3(dot(wb, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875))));
    lin *= exp2(p[0]);
    float gain = dot(lin, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875)) / y0;
    float param_27 = base;
    float param_28 = toLinear1(param_27) * gain;
    float x = toSrgb1(param_28);
    float hi = fast::clamp(p[2], -1.2000000476837158203125, 1.2000000476837158203125);
    float sh = fast::clamp(p[3], -1.2000000476837158203125, 1.2000000476837158203125);
    float stops = (hi * ((hi < 0.0) ? 1.35000002384185791015625 : 0.89999997615814208984375)) * smoothstep(0.4199999868869781494140625, 1.0, x);
    stops += (((sh * ((sh > 0.0) ? 1.89999997615814208984375 : 1.60000002384185791015625)) * (1.0 - smoothstep(0.0199999995529651641845703125, 0.62000000476837158203125, x))) * mix(0.550000011920928955078125, 1.0, smoothstep(0.0, 0.14000000059604644775390625, x)));
    int param_29 = 33;
    bool _1817 = G(param_29, v_119) != 0.0;
    bool _1825;
    if (!_1817)
    {
        int param_30 = 34;
        _1825 = G(param_30, v_119) != 0.0;
    }
    else
    {
        _1825 = _1817;
    }
    if (_1825)
    {
        float d_2 = uAi.sample(uAiSmplr, uv).x;
        int param_31 = 35;
        int param_32 = 35;
        float w_1 = smoothstep(G(param_31, v_119) - 0.2800000011920928955078125, G(param_32, v_119) + 0.2800000011920928955078125, d_2);
        int param_33 = 33;
        int param_34 = 34;
        stops += (1.60000002384185791015625 * ((G(param_33, v_119) * w_1) + (G(param_34, v_119) * (1.0 - w_1))));
    }
    lin *= exp2(stops);
    float peak = fast::max((exp2(fast::max(p[0], 0.0) + fast::max(stops, 0.0)) * fast::max(wb.x, fast::max(wb.y, wb.z))) / dot(wb, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875)), 1.0);
    if (peak > 1.00100004673004150390625)
    {
        float t_2 = mix(1.0, 0.62000000476837158203125, smoothstep(1.0, 2.0, peak)) - 0.001000000047497451305389404296875;
        float3 u = fast::max(lin - float3(t_2), float3(0.0)) / float3(1.0 - t_2);
        float U = (peak - t_2) / (1.0 - t_2);
        lin = fast::min(lin, float3(t_2)) + (((float3(1.0) - exp((u * (-1.60000002384185791015625)) / float3(sqrt(U)))) * (1.0 - t_2)) / float3(1.0 - exp((-1.60000002384185791015625) * sqrt(U))));
    }
    float3 param_35 = lin;
    float3 _1939 = toSrgb(param_35);
    float3 e = fast::min(_1939, float3(1.25));
    float l = dot(e, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875));
    float mid = fast::clamp((4.0 * l) * (1.0 - l), 0.0, 1.0);
    if (p[10] != 0.0)
    {
        float d_3 = lSrc - base;
        e += float3((((p[10] * ((p[10] > 0.0) ? 1.10000002384185791015625 : 0.75)) * d_3) / (1.0 + (1.5 * abs(d_3)))) * mix(0.3499999940395355224609375, 1.0, mid));
    }
    if (p[9] != 0.0)
    {
        float d_4 = lSrc - soft1;
        e += float3((((p[9] * 0.89999997615814208984375) * d_4) / (1.0 + (5.0 * abs(d_4)))) * mix(0.4000000059604644775390625, 1.0, mid));
    }
    e += float3(detail);
    if (p[15] != 0.0)
    {
        float param_36 = fast::min(exp2(p[0]), 1.0);
        float3 s = uSoft.sample(uSoftSmplr, uv).xyz * toSrgb1(param_36);
        float3 sc = float3(1.0) - ((float3(1.0) - fast::min(e, float3(1.0))) * (float3(1.0) - (s * 0.550000011920928955078125)));
        e = mix(e, mix(sc, (sc * sc) * (float3(3.0) - (sc * 2.0)), float3(0.550000011920928955078125)), float3(p[15]));
    }
    e = fast::max(e, float3(0.0));
    float3 inv = float3(1.0) - fast::min(e, float3(1.0));
    e += (((e * (p[4] * 0.23999999463558197021484375)) * e) * e);
    e += ((((inv * (p[5] * 0.17000000178813934326171875)) * inv) * inv) * inv);
    e = fast::clamp(e, float3(0.0), float3(1.0));
    float ct = fast::clamp(p[1], -1.0, 1.0);
    e += ((((e * ct) * (float3(1.0) - e)) * ((e * 2.0) - float3(1.0))) * ((ct > 0.0) ? 1.14999997615814208984375 : 0.949999988079071044921875));
    e = fast::clamp(e, float3(0.0), float3(1.0));
    if (v_119.uCurveOn > 0.5)
    {
        float3 q = ((e * 255.0) + float3(0.5)) / float3(256.0);
        e = float3(uCurve.sample(uCurveSmplr, float2(q.x, 0.5)).x, uCurve.sample(uCurveSmplr, float2(q.y, 0.5)).y, uCurve.sample(uCurveSmplr, float2(q.z, 0.5)).z);
    }
    float3 param_37 = e;
    float3 _2167 = toLinear(param_37);
    float3 param_38 = _2167;
    float3 lab = linToLab(param_38);
    float ch = length(lab.yz);
    float _2177;
    if (ch > 9.9999997473787516355514526367188e-06)
    {
        _2177 = precise::atan2(lab.z, lab.y);
    }
    else
    {
        _2177 = 0.0;
    }
    float hue = _2177;
    if (hue < 0.0)
    {
        hue += 6.283185482025146484375;
    }
    float cw = smoothstep(0.01200000010430812835693359375, 0.070000000298023223876953125, ch);
    float dh = 0.0;
    float ds = 0.0;
    float dl = 0.0;
    for (int b_1 = 0; b_1 < 8; b_1++)
    {
        float param_39 = hue;
        int param_40 = b_1;
        float w_2 = bandWeight(param_39, param_40);
        dh += (w_2 * v_119.uMix[b_1].x);
        ds += (w_2 * v_119.uMix[b_1].y);
        dl += (w_2 * v_119.uMix[b_1].z);
    }
    hue += (((dh * 0.60000002384185791015625) * cw) + (p[19] * 3.1415927410125732421875));
    ch *= (1.0 + ((ds * ((ds > 0.0) ? 0.89999997615814208984375 : 1.0)) * cw));
    lab.x *= (1.0 + ((dl * 0.37999999523162841796875) * cw));
    float param_41 = mod(hue + 6.283185482025146484375, 6.283185482025146484375);
    int param_42 = 1;
    float skin = bandWeight(param_41, param_42);
    float v = fast::clamp(p[16], -1.0, 1.5);
    float _2284;
    if (v > 0.0)
    {
        _2284 = ((1.0 - smoothstep(0.0500000007450580596923828125, 0.2599999904632568359375, ch)) * (1.0 - (0.550000011920928955078125 * skin))) * 1.10000002384185791015625;
    }
    else
    {
        _2284 = 0.75 * (1.0 - (0.4000000059604644775390625 * smoothstep(0.100000001490116119384765625, 0.300000011920928955078125, ch)));
    }
    ch *= (1.0 + (v * _2284));
    float s_1 = fast::clamp(p[8], -1.0, 1.5);
    ch *= (1.0 + (s_1 * ((s_1 > 0.0) ? 0.85000002384185791015625 : 1.0)));
    int param_43 = 38;
    if (G(param_43, v_119) > 0.5)
    {
        ch = 0.0;
    }
    float2 _2331 = float2(cos(hue), sin(hue)) * fast::max(ch, 0.0);
    lab.y = _2331.x;
    lab.z = _2331.y;
    int param_44 = 39;
    float bal = G(param_44, v_119) * 0.2199999988079071044921875;
    int param_45 = 40;
    float bw = 0.100000001490116119384765625 + (0.25 * G(param_45, v_119));
    float ws = 1.0 - smoothstep((0.37999999523162841796875 - bal) - bw, (0.37999999523162841796875 - bal) + bw, lab.x);
    float wh = smoothstep((0.699999988079071044921875 - bal) - bw, (0.699999988079071044921875 - bal) + bw, lab.x);
    float wm = fast::clamp((1.0 - ws) - wh, 0.0, 1.0);
    float4 gr = (((v_119.uGrade[0] * ws) + (v_119.uGrade[1] * wm)) + (v_119.uGrade[2] * wh)) + v_119.uGrade[3];
    float room = smoothstep(0.0, 0.1500000059604644775390625, lab.x) * (1.0 - (0.60000002384185791015625 * smoothstep(0.89999997615814208984375, 1.0, lab.x)));
    float3 _2421 = lab;
    float2 _2423 = _2421.yz + ((gr.xy + float2(p[20], p[21])) * mix(0.3499999940395355224609375, 1.0, room));
    lab.y = _2423.x;
    lab.z = _2423.y;
    lab.x += (gr.z * room);
    float3 param_46 = lab;
    float3 rgb = labToLin(param_46);
    float mx = fast::max(rgb.x, fast::max(rgb.y, rgb.z));
    float mn = fast::min(rgb.x, fast::min(rgb.y, rgb.z));
    if ((mx > 1.0) || (mn < 0.0))
    {
        float gy = fast::clamp(dot(rgb, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875)), 0.0, 1.0);
        float k_2 = 1.0;
        if (mx > 1.0)
        {
            k_2 = fast::min(k_2, (1.0 - gy) / fast::max(mx - gy, 9.9999997473787516355514526367188e-06));
        }
        if (mn < 0.0)
        {
            k_2 = fast::min(k_2, gy / fast::max(gy - mn, 9.9999997473787516355514526367188e-06));
        }
        rgb = mix(fast::clamp(rgb, float3(0.0), float3(1.0)), float3(gy) + ((rgb - float3(gy)) * k_2), float3(0.699999988079071044921875));
    }
    float3 param_47 = fast::clamp(rgb, float3(0.0), float3(1.0));
    float3 _2516 = toSrgb(param_47);
    float3 o = _2516;
    int param_48 = 26;
    if (G(param_48, v_119) != 0.0)
    {
        float2 c_1 = abs(in.vOut - float2(0.5)) * 2.0;
        float ar = v_119.uOutSize.x / v_119.uOutSize.y;
        float2 _2539;
        if (ar > 1.0)
        {
            _2539 = float2(ar, 1.0);
        }
        else
        {
            _2539 = float2(1.0, 1.0 / ar);
        }
        float2 ci = (c_1 * _2539) / float2(sqrt(fast::max(ar, 1.0 / ar)));
        int param_49 = 28;
        c_1 = mix(c_1, ci, float2(fast::clamp(G(param_49, v_119), 0.0, 1.0)));
        int param_50 = 28;
        float n = 2.0 + (5.0 * fast::clamp(-G(param_50, v_119), 0.0, 1.0));
        float r_1 = pow(pow(c_1.x, n) + pow(c_1.y, n), 1.0 / n) / 1.35000002384185791015625;
        int param_51 = 27;
        float m0 = 0.25 + (0.64999997615814208984375 * G(param_51, v_119));
        int param_52 = 29;
        float fw = 0.039999999105930328369140625 + (0.60000002384185791015625 * G(param_52, v_119));
        float vg = smoothstep(m0 - (fw * 0.5), m0 + (fw * 0.60000002384185791015625), r_1);
        int param_53 = 26;
        float a = G(param_53, v_119);
        if (a < 0.0)
        {
            float3 param_54 = o;
            float3 _2619 = toLinear(param_54);
            float3 param_55 = _2619 * exp2((3.2000000476837158203125 * a) * vg);
            float3 _2628 = toSrgb(param_55);
            o = _2628;
        }
        else
        {
            o = mix(o, float3(1.0), float3((a * vg) * 0.85000002384185791015625));
        }
    }
    int param_56 = 30;
    if (G(param_56, v_119) > 0.0)
    {
        int param_57 = 31;
        float cell = fast::max((fast::max(v_119.uOutSize.x, v_119.uOutSize.y) / 2600.0) * (0.699999988079071044921875 + (2.400000095367431640625 * G(param_57, v_119))), 0.800000011920928955078125);
        float2 q_1 = (in.vOut * v_119.uOutSize) / float2(cell);
        float2 param_58 = q_1;
        float2 param_59 = (q_1 * 1.89999997615814208984375) + float2(17.0);
        float n_1 = (_noise(param_58) + (_noise(param_59) * 0.60000002384185791015625)) - 0.800000011920928955078125;
        float2 param_60 = (q_1 * 0.319999992847442626953125) + float2(5.0);
        int param_61 = 32;
        n_1 += (((_noise(param_60) - 0.5) * G(param_61, v_119)) * 1.10000002384185791015625);
        float lo = dot(o, float3(0.2125999927520751953125, 0.715200006961822509765625, 0.072200000286102294921875));
        int param_62 = 30;
        o += float3(((n_1 * G(param_62, v_119)) * 0.1500000059604644775390625) * (0.25 + (0.75 * fast::clamp((4.0 * lo) * (1.0 - lo), 0.0, 1.0))));
    }
    float2 param_63 = gl_FragCoord.xy;
    o += float3((hash(param_63) - 0.5) / 255.0);
    if (v_119.uShowMask >= 0)
    {
        o = mix(o, float3(0.980000019073486328125, 0.3300000131130218505859375, 0.300000011920928955078125), float3(shown * 0.550000011920928955078125));
    }
    out.frag = float4(fast::clamp(o, float3(0.0), float3(1.0)), 1.0);
    return out;
}

