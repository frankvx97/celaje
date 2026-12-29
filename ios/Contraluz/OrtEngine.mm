#import "OrtEngine.h"
#include <memory>
#include <string>
#include <vector>
#include <onnxruntime/onnxruntime_cxx_api.h>

static Ort::Env &environment() {
    static Ort::Env env(ORT_LOGGING_LEVEL_WARNING, "Contraluz");
    return env;
}

static NSString *text(const std::exception &e) { return @(e.what()) ?: @"ONNX Runtime"; }

/// Un modelo abierto.
@interface OrtLoaded : NSObject <NucleoOrtModel>
- (instancetype)initWithSession:(std::unique_ptr<Ort::Session>)session;
@end

@implementation OrtLoaded {
    std::unique_ptr<Ort::Session> _session;
    NSArray<NSString *> *_inputs, *_outputs;
}

- (instancetype)initWithSession:(std::unique_ptr<Ort::Session>)session {
    if (!(self = [super init])) return nil;
    _session = std::move(session);
    Ort::AllocatorWithDefaultOptions memory;
    NSMutableArray *in = [NSMutableArray new], *out = [NSMutableArray new];
    for (size_t i = 0; i < _session->GetInputCount(); i++) [in addObject:@(_session->GetInputNameAllocated(i, memory).get())];
    for (size_t i = 0; i < _session->GetOutputCount(); i++) [out addObject:@(_session->GetOutputNameAllocated(i, memory).get())];
    _inputs = in;
    _outputs = out;
    return self;
}

- (NSArray<NSString *> *)inputs { return _inputs; }
- (NSArray<NSString *> *)outputs { return _outputs; }

- (NSString *)runInputs:(NSArray<NucleoOrtInput *> *)inputs outputs:(NSArray<NSString *> *)outputs sink:(id<NucleoOrtSink>)sink {
    if (!_session) return @"El modelo ya se cerró";
    try {
        auto cpu = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);
        std::vector<Ort::Value> values;
        std::vector<std::string> names;
        for (NucleoOrtInput *i in inputs) {
            std::vector<int64_t> shape;
            for (NSNumber *n in i.shape) shape.push_back(n.longLongValue);
            values.push_back(Ort::Value::CreateTensor<float>(cpu, static_cast<float *>(i.data), i.count, shape.data(), shape.size()));
            names.push_back(i.name.UTF8String);
        }
        for (NSString *n in outputs) names.push_back(n.UTF8String);
        std::vector<const char *> all;
        for (auto &n : names) all.push_back(n.c_str());
        auto results = _session->Run(Ort::RunOptions{}, all.data(), values.data(), values.size(), all.data() + values.size(), outputs.count);
        for (size_t k = 0; k < results.size(); k++) {
            size_t n = results[k].GetTensorTypeAndShapeInfo().GetElementCount();
            memcpy([sink reserveName:outputs[k] count:(int64_t)n], results[k].GetTensorData<float>(), n * sizeof(float));
        }
        return nil;
    } catch (const std::exception &e) {
        return text(e);
    }
}

- (void)close { _session.reset(); }
@end

@implementation OrtEngine {
    NSString *_error;
}

- (NSString *)error { return _error; }

- (id<NucleoOrtModel>)openPath:(NSString *)path threads:(int32_t)threads basic:(BOOL)basic arena:(BOOL)arena config:(NSDictionary<NSString *, NSString *> *)config {
    try {
        Ort::SessionOptions options;
        options.SetIntraOpNumThreads(threads);
        options.SetGraphOptimizationLevel(basic ? ORT_ENABLE_BASIC : ORT_ENABLE_ALL);
        if (!arena) options.DisableCpuMemArena();
        for (NSString *key in config) options.AddConfigEntry(key.UTF8String, config[key].UTF8String);
        _error = nil;
        return [[OrtLoaded alloc] initWithSession:std::make_unique<Ort::Session>(environment(), path.UTF8String, options)];
    } catch (const std::exception &e) {
        _error = text(e);
        return nil;
    }
}
@end
