#import <Nucleo/Nucleo.h>

/// Presta ONNX Runtime, que es de C++, al código de Kotlin (base/Ort.kt).
@interface OrtEngine : NSObject <NucleoOrtBridge>
@end
