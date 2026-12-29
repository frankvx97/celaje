// Revela una foto con los shaders de la app traducidos a Metal y mide cuánto tarda cada cuadro.
import CoreGraphics
import Foundation
import ImageIO
import Metal

setbuf(stdout, nil)
let dir = CommandLine.arguments[1], foto = CommandLine.arguments[2]
let gpu = MTLCreateSystemDefaultDevice()!
print("GPU \(gpu.name)")

let cg = CGImageSourceCreateImageAtIndex(CGImageSourceCreateWithURL(URL(fileURLWithPath: foto) as CFURL, nil)!, 0, nil)!
let w = cg.width, h = cg.height
var px = [UInt8](repeating: 0, count: w * h * 4)
CGContext(data: &px, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
          bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))

func fn(_ n: String) throws -> MTLFunction {
    try gpu.makeLibrary(source: String(contentsOfFile: "\(dir)/\(n).metal", encoding: .utf8), options: nil).makeFunction(name: "main0")!
}
let d = MTLRenderPipelineDescriptor()
d.vertexFunction = try fn("quad")
d.fragmentFunction = try fn("develop")
d.colorAttachments[0].pixelFormat = .rgba8Unorm
var info: MTLRenderPipelineReflection?
let pipe = try gpu.makeRenderPipelineState(descriptor: d, options: [.bindingInfo, .bufferTypeInfo], reflection: &info)

let cola = gpu.makeCommandQueue()!
func tex(_ f: MTLPixelFormat, _ w: Int, _ h: Int, array: Bool = false, mips: Bool = false, use: MTLTextureUsage = .shaderRead) -> MTLTexture {
    let t = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: f, width: w, height: h, mipmapped: mips)
    if array { t.textureType = .type2DArray }
    t.usage = use
    return gpu.makeTexture(descriptor: t)!
}
let src = tex(.rgba8Unorm, w, h, mips: true)
src.replace(region: MTLRegionMake2D(0, 0, w, h), mipmapLevel: 0, withBytes: px, bytesPerRow: w * 4)
let c0 = cola.makeCommandBuffer()!, b0 = c0.makeBlitCommandEncoder()!
b0.generateMipmaps(for: src); b0.endEncoding(); c0.commit(); c0.waitUntilCompleted()
let nada = tex(.rgba8Unorm, 1, 1), nadaCapas = tex(.rg8Unorm, 1, 1, array: true)
let sd = MTLSamplerDescriptor()
sd.minFilter = .linear; sd.magFilter = .linear; sd.mipFilter = .linear
let filtro = gpu.makeSamplerState(descriptor: sd)!
let salida = tex(.rgba8Unorm, w, h, use: [.renderTarget, .shaderRead])

let bloque = info!.fragmentBindings.first { $0.type == .buffer } as! MTLBufferBinding
let uniforms = gpu.makeBuffer(length: bloque.bufferDataSize)!
memset(uniforms.contents(), 0, bloque.bufferDataSize)
func lugar(_ n: String) -> Int { bloque.bufferStructType!.members.first { $0.name == n }!.offset }
func pon(_ n: String, _ v: [Float], _ extra: Int = 0) { memcpy(uniforms.contents() + lugar(n) + extra * 4, v, v.count * 4) }
func pon(_ n: String, _ v: Int32) { uniforms.contents().storeBytes(of: v, toByteOffset: lugar(n), as: Int32.self) }

let fw = Float(w), fh = Float(h)
pon("uAspect", [fw / fh]); pon("uGeo", [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0])
pon("uSrcSize", [fw, fh]); pon("uOutSize", [fw, fh]); pon("uPx", [1]); pon("uDetail", [1]); pon("uAir", [1, 1, 1]); pon("uShowMask", -1)

func revelar() -> Double {
    let p = MTLRenderPassDescriptor()
    p.colorAttachments[0].texture = salida
    p.colorAttachments[0].loadAction = .dontCare
    p.colorAttachments[0].storeAction = .store
    let t = Date(), c = cola.makeCommandBuffer()!, e = c.makeRenderCommandEncoder(descriptor: p)!
    e.setRenderPipelineState(pipe)
    var vista: [Float] = [0, 0, 1, 1]
    e.setVertexBytes(&vista, length: 16, index: 0)
    for b in info!.fragmentBindings {
        switch b.type {
        case .buffer: e.setFragmentBuffer(uniforms, offset: 0, index: b.index)
        case .texture: e.setFragmentTexture(b.name == "uSrc" ? src : b.name == "uMaskTex" ? nadaCapas : nada, index: b.index)
        case .sampler: e.setFragmentSamplerState(filtro, index: b.index)
        default: break
        }
    }
    e.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: 3)
    e.endEncoding(); c.commit(); c.waitUntilCompleted()
    if let x = c.error { print("FALLO \(x)"); exit(1) }
    return Date().timeIntervalSince(t) * 1000
}
func diferencia() -> Double {
    var o = [UInt8](repeating: 0, count: w * h * 4)
    salida.getBytes(&o, bytesPerRow: w * 4, from: MTLRegionMake2D(0, 0, w, h), mipmapLevel: 0)
    var s = 0
    for i in 0 ..< w * h { for k in 0 ..< 3 { s += abs(Int(o[i * 4 + k]) - Int(px[i * 4 + k])) } }
    return Double(s) / Double(w * h * 3)
}
func medir(_ n: String) {
    _ = revelar()
    let t = (0 ..< 20).map { _ in revelar() }.sorted()
    print(String(format: "%@: %dx%d, mediana %.1f ms, peor %.1f ms, diferencia con la original %.3f", n, w, h, t[10], t[19], diferencia()))
}
medir("sin cambios")
// Lugares de Params.kt: contraste 1, enfoque 12, ruido 13, ruido de color 17, radio 24.
pon("uGlobal", [0.3], 1); pon("uGlobal", [0.6, 0.5], 12); pon("uGlobal", [0.5], 17); pon("uGlobal", [1], 24)
medir("contraste, enfoque y ruido")
