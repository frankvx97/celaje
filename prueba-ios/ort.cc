// Abre cada modelo de la app con ONNX Runtime en iOS y lo corre una vez con una entrada fija.
#include <onnxruntime_cxx_api.h>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <vector>

int main(int argc, char** argv) {
    Ort::Env env;
    printf("ONNX Runtime %s\n", Ort::GetVersionString().c_str());
    for (int k = 1; k < argc; k++) {
        try {
            Ort::SessionOptions o;
            o.AddConfigEntry("mlas.disable_kleidiai", "1");
            Ort::Session s(env, argv[k], o);
            Ort::AllocatorWithDefaultOptions a;
            auto shape = s.GetInputTypeInfo(0).GetTensorTypeAndShapeInfo().GetShape();
            size_t n = 1;
            for (auto& d : shape) { if (d < 1) d = 1; n *= d; }
            std::vector<float> x(n);
            for (size_t i = 0; i < n; i++) x[i] = 0.5f + 0.5f * std::sin(i * 0.001f);
            auto mem = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
            auto in = Ort::Value::CreateTensor<float>(mem, x.data(), n, shape.data(), shape.size());
            auto ni = s.GetInputNameAllocated(0, a);
            auto no = s.GetOutputNameAllocated(0, a);
            const char* i[] = {ni.get()};
            const char* u[] = {no.get()};
            auto t = std::chrono::steady_clock::now();
            auto r = s.Run(Ort::RunOptions{}, i, &in, 1, u, 1);
            double ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t).count();
            size_t m = r[0].GetTensorTypeAndShapeInfo().GetElementCount();
            const float* y = r[0].GetTensorData<float>();
            double sum = 0;
            for (size_t j = 0; j < m; j++) sum += y[j];
            printf("%s: %zu valores, media %.5f, %.0f ms\n", argv[k], m, sum / m, ms);
        } catch (const std::exception& e) { printf("%s: FALLO %s\n", argv[k], e.what()); }
    }
}
