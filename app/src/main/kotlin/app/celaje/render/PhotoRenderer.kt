package app.celaje.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.opengl.GLES30
import app.celaje.model.Crop
import app.celaje.model.CurveMath
import app.celaje.model.Curves
import app.celaje.model.Edit
import app.celaje.model.Mask
import app.celaje.model.Params
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** Zona de la salida que se dibuja: origen y tamaño en coordenadas 0..1 del encuadre final. */
class View(val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * Dibuja una foto con sus ajustes. Vive dentro de un contexto GL (pantalla o exportación);
 * todas las funciones se llaman desde el hilo de ese contexto.
 */
class PhotoRenderer(assets: AssetManager) {
    private val head = "#version 300 es\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\n"
    private val develop: Program
    private val blurCoc: Program
    private val blurPrepare: Program
    private val blurGather: Program

    private val vao = IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0]
    private val src = Tex()
    private val analysisTex = Tex()
    private val softTex = Tex()
    private val aiTex = Tex()
    private val curveTex = Tex()
    private var maskTex = Tex(GLES30.GL_TEXTURE_2D_ARRAY)
    private var maskLayers = 0
    private val coc = Target(GLES30.GL_RGBA8, GLES30.GL_UNSIGNED_BYTE)
    private var pre = Target(GLES30.GL_RGBA16F, GLES30.GL_HALF_FLOAT)
    private val blur = Target(GLES30.GL_RGBA8, GLES30.GL_UNSIGNED_BYTE)
    private val small = Target(GLES30.GL_RGBA8, GLES30.GL_UNSIGNED_BYTE)

    private var srcW = 0
    private var srcH = 0
    private var air = floatArrayOf(1f, 1f, 1f)
    private var ai: AiMaps? = null
    private val rasters = HashMap<MaskSource, MaskRaster>()
    private val layerOwner = arrayOfNulls<MaskSource>(MaskProgram.MAX_LAYERS)
    private val layerData = ByteBuffer.allocateDirect(MaskRaster.SIZE * MaskRaster.SIZE * 2).order(ByteOrder.nativeOrder())
    private var curves: Curves? = null
    private var blurKey: Any? = null

    /** Escala del detalle fino: 1 en la vista previa, mayor al exportar a más resolución. */
    var detailScale = 1f

    /** Mientras se mueve un control el desenfoque se calcula más pequeño, para que siga al dedo. */
    var draft = false

    val ready get() = srcW > 0

    init {
        fun read(n: String) = assets.open("shaders/$n").bufferedReader().use { it.readText() }
        val quad = read("quad.vert")
        val common = head + read("common.glsl")
        develop = Program(quad, common + read("develop.frag"))
        blurCoc = Program(quad, common + read("blur_coc.frag"))
        blurPrepare = Program(quad, common + read("blur_prepare.frag"))
        blurGather = Program(quad, common + read("blur_gather.frag"))
        reserveMasks(MaskProgram.MAX_LAYERS / 2)
        aiTex.image(1, 1, GLES30.GL_RG8, GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE, ByteBuffer.allocateDirect(2))
    }

    fun setPhoto(photo: Bitmap, a: Analysis?) {
        if (srcW != photo.width || srcH != photo.height) {
            rasters.clear()
            layerOwner.fill(null)
        }
        srcW = photo.width
        srcH = photo.height
        src.bitmap(photo, mips = true)
        if (a != null) {
            analysisTex.image(a.w, a.h, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_FLOAT, floatBuffer(a.maps))
            softTex.bitmap(a.soft)
            air = a.air
        }
        blurKey = null
    }

    fun setAi(maps: AiMaps?) {
        ai = maps
        blurKey = null
        for (i in layerOwner.indices) if (layerOwner[i] is MaskSource.Subject || layerOwner[i] is MaskSource.Sky) layerOwner[i] = null
        val m = maps ?: return
        val buf = ByteBuffer.allocateDirect(m.w * m.h * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until m.w * m.h) {
            buf.put((m.depth.d[i].coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte())
            buf.put((m.subject.d[i].coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte())
        }
        buf.position(0)
        aiTex.image(m.w, m.h, GLES30.GL_RG8, GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE, buf)
    }

    /**
     * Dibuja en el framebuffer activo. [fullW] x [fullH] es el tamaño en píxeles que tendría el
     * encuadre completo a esta escala.
     */
    fun draw(
        edit: Edit, view: View, fullW: Float, fullH: Float, viewportW: Int, viewportH: Int, fbo: Int,
        showMask: Long? = null, original: Boolean = false, backdrop: FloatArray = BLACK, maskOnly: Boolean = false,
    ) {
        if (!ready) return
        GLES30.glBindVertexArray(vao)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        val program = MaskProgram(edit.masks.filter { it.visible || it.id == showMask })
        val masks = program.masks
        uploadMasks(program)
        uploadCurves(edit.curves)
        val blurred = !original && updateBlur(edit, program)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, viewportW, viewportH)
        develop.use()
        common(develop, program)
        analysisTex.bind(3); develop.i("uAnalysis", 3)
        softTex.bind(4); develop.i("uSoft", 4)
        blur.tex.bind(5); develop.i("uBlur", 5)
        curveTex.bind(6); develop.i("uCurve", 6)
        develop.f("uBlurOn", if (blurred) 1f else 0f)
        develop.f("uCurveOn", if (edit.curves.isIdentity) 0f else 1f)
        develop.f4("uView", view.x, view.y, view.w, view.h)
        develop.m3("uGeo", Geometry.outToSrc(srcW, srcH, edit.crop).columnMajor())
        develop.f2("uSrcSize", srcW.toFloat(), srcH.toFloat())
        develop.f2("uOutSize", fullW, fullH)
        val (outW, _) = Geometry.outputSize(srcW, srcH, edit.crop)
        develop.f("uPx", outW / fullW)
        develop.f("uDetail", detailScale)
        develop.f3("uAir", air[0], air[1], air[2])
        develop.v4("uGlobal", globals(edit))
        develop.v4("uMix", mixer(edit))
        develop.v4("uGrade", grading(edit))
        develop.i("uShowMask", masks.indexOfFirst { it.id == showMask })
        develop.i("uMaskOnly", if (maskOnly) 1 else 0)
        develop.i("uSplit", if (original) 1 else 0)
        develop.f3("uBackdrop", backdrop[0], backdrop[1], backdrop[2])
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private val fboId = IntArray(1)

    /** Dibuja una zona de la salida y la devuelve como imagen. */
    fun snapshot(edit: Edit, view: View, w: Int, h: Int, fullW: Float, fullH: Float, maskOnly: Long? = null): Bitmap {
        small.bind(w, h)
        check(small.complete()) { "Framebuffer incompleto" }
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, fboId, 0)
        draw(edit, view, fullW, fullH, w, h, fboId[0], showMask = maskOnly, maskOnly = maskOnly != null)
        val buf = pixelBuffer(w * h * 4)
        GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 1)
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        buf.position(0)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(buf) }
    }

    private var pixels: ByteBuffer? = null
    private fun pixelBuffer(n: Int): ByteBuffer {
        val p = pixels
        val out = if (p != null && p.capacity() >= n) p else
            ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder()).also { pixels = it }
        out.clear()
        return out
    }

    /** Miniatura cuadrada con el centro de la foto. */
    fun thumbnail(edit: Edit, side: Int): Bitmap {
        val (w, h) = Geometry.outputSize(srcW, srcH, edit.crop)
        val k = side / minOf(w, h)
        val fw = w * k
        val fh = h * k
        return snapshot(edit, View((1 - side / fw) / 2, (1 - side / fh) / 2, side / fw, side / fh), side, side, fw, fh)
    }

    /** Foto completa reducida para que su lado largo mida [side]. */
    fun preview(edit: Edit, side: Int): Bitmap = whole(edit, side, null)

    /** La máscara [id] en blanco y negro, con el encuadre de la foto. */
    fun maskPreview(edit: Edit, id: Long, side: Int): Bitmap = whole(edit, side, id)

    private fun whole(edit: Edit, side: Int, maskOnly: Long?): Bitmap {
        val (w, h) = Geometry.outputSize(srcW, srcH, edit.crop)
        val k = side / max(w, h)
        val iw = max((w * k).toInt(), 1)
        val ih = max((h * k).toInt(), 1)
        return snapshot(edit, FULL, iw, ih, iw.toFloat(), ih.toFloat(), maskOnly)
    }

    private fun common(p: Program, program: MaskProgram) {
        src.bind(0); p.i("uSrc", 0)
        aiTex.bind(1); p.i("uAi", 1)
        maskTex.bind(2); p.i("uMaskTex", 2)
        p.f("uAspect", srcW.toFloat() / srcH)
        p.i("uMaskCount", program.masks.size)
        if (program.masks.isEmpty()) return
        val head = FloatArray(MaskProgram.MAX_STEPS * 4)
        val a = FloatArray(MaskProgram.MAX_STEPS * 4)
        program.steps.forEachIndexed { i, s ->
            head[i * 4] = s.code.toFloat()
            head[i * 4 + 1] = s.layer.toFloat()
            head[i * 4 + 2] = s.b[0]
            head[i * 4 + 3] = s.b[1]
            s.a.forEachIndexed { k, v -> a[i * 4 + k] = v }
        }
        val ends = IntArray(MAX_MASKS)
        val local = FloatArray(MAX_MASKS * Params.LOCAL_SLOTS)
        program.masks.forEachIndexed { i, m ->
            ends[i] = program.ends[i]
            if (!m.visible) return@forEachIndexed
            val at = i * Params.LOCAL_SLOTS
            for (q in Params.local) local[at + q.slot] = (m.values[q.key] ?: 0f) / q.scale
            val (ta, tb) = hueDirection(m.values[Params.localTintHue.key] ?: 0f)
            val strength = (m.values[Params.localTint.key] ?: 0f) / 100f * TINT_REACH
            local[at + Params.TINT_SLOT] = ta * strength
            local[at + Params.TINT_SLOT + 1] = tb * strength
        }
        p.iv("uMaskEnd", ends)
        p.v4("uStep", head)
        p.v4("uStepA", a)
        p.v4("uLocal", local)
    }

    private fun reserveMasks(n: Int) {
        if (maskLayers > 0) {
            maskTex.delete()
            maskTex = Tex(GLES30.GL_TEXTURE_2D_ARRAY)
        }
        maskTex.bind()
        GLES30.glTexStorage3D(GLES30.GL_TEXTURE_2D_ARRAY, 1, GLES30.GL_RG8, MaskRaster.SIZE, MaskRaster.SIZE, n)
        layerOwner.fill(null)
        maskLayers = n
    }

    private fun uploadMasks(program: MaskProgram) {
        val used = program.sources
        if (used.size > maskLayers) reserveMasks(MaskProgram.MAX_LAYERS)
        rasters.keys.retainAll(used.toSet())
        used.forEachIndexed { i, s ->
            when (s) {
                is MaskSource.Painted -> {
                    val r = rasters.getOrPut(s) { MaskRaster(srcW.toFloat() / srcH) }
                    if (!r.update(s.strokes) && layerOwner[i] == s) return@forEachIndexed
                    layerData.clear()
                    layerData.put(r.px)
                }
                is MaskSource.Outline -> {
                    if (layerOwner[i] == s) return@forEachIndexed
                    val raw = when (s) {
                        is MaskSource.Subject -> ai?.subject
                        is MaskSource.Sky -> ai?.sky
                        is MaskSource.Area -> area(s.data)
                    }
                    // Al mover el borde, el detalle fino del cielo deja de coincidir con la foto: se retira poco a poco.
                    val moved = max(abs(s.grow), s.smooth * SMOOTH_REACH) * max(raw?.w ?: 0, raw?.h ?: 0)
                    val exact = if (s is MaskSource.Sky) 1f - moved / 2f else 0f
                    fill(raw?.let { refine(it, s) }, ai?.skyEdge?.takeIf { exact > 0f }?.map { it * exact })
                }
            }
            layerOwner[i] = s
            blurKey = null
            layerData.position(0)
            maskTex.bind(2)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glTexSubImage3D(
                GLES30.GL_TEXTURE_2D_ARRAY, 0, 0, 0, i, MaskRaster.SIZE, MaskRaster.SIZE, 1,
                GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE, layerData,
            )
        }
    }

    private var lastArea: Pair<String, Plane?>? = null

    /** El último contorno descomprimido se guarda: mientras se ajusta su borde se usa muchas veces. */
    private fun area(data: String): Plane? =
        (lastArea?.takeIf { it.first == data } ?: (data to AreaCodec.decode(data)).also { lastArea = it }).second

    private fun refine(p: Plane, s: MaskSource.Outline): Plane {
        val side = max(p.w, p.h)
        return Filters.soften(Filters.grow(p, s.grow * side), s.smooth * SMOOTH_REACH * side)
    }

    /** Pone [p] en el primer canal y [edge], si lo hay, en el segundo. */
    private fun fill(p: Plane?, edge: Plane?) {
        val out = ByteArray(layerData.capacity())
        fun put(q: Plane?, channel: Int, scale: Float) = q?.resize(MaskRaster.SIZE, MaskRaster.SIZE)?.d?.forEachIndexed { i, v ->
            out[i * 2 + channel] = ((v / scale).coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
        }
        put(p, 0, 1f)
        put(edge, 1, EDGE_MAX)
        layerData.clear()
        layerData.put(out)
    }

    private fun uploadCurves(c: Curves) {
        if (curves == c) return
        curves = c
        curveTex.image(256, 1, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_FLOAT, floatBuffer(CurveMath.compose(c)))
    }

    /** Recalcula el desenfoque solo cuando cambia algo que lo afecta. */
    private fun updateBlur(edit: Edit, program: MaskProgram): Boolean {
        val masks = program.masks
        val maps = ai
        val amount = if (maps != null) strength(edit[Params.lensBlur]) else 0f
        fun local(m: Mask) = if (m.visible) strength(m.values[Params.localBlur.key] ?: 0f) else 0f
        val blurring = masks.filter { local(it) > 0f }
        if (amount <= 0f && blurring.isEmpty()) return false
        val zone = if (maps == null) 0f..1f else AiMaps.zone(edit, maps.zone)
        val lens = edit[Params.lens].toInt()
        val key = listOf(
            amount, zone, edit[Params.protectSubject], lens, draft,
            blurring.map { it.copy(values = it.values.filterKeys { k -> k == Params.localBlur.key }) },
        )
        if (key == blurKey) return true
        blurKey = key
        val side = Device.limits.blurSide * if (draft) 0.6f else 1f
        val s = minOf(1f, side / max(srcW, srcH))
        val w = max((srcW * s).toInt(), 1)
        val h = max((srcH * s).toInt(), 1)
        // Cada desenfoque se expresa como parte del más fuerte, que fija el radio.
        val strongest = max(amount, blurring.maxOfOrNull(::local) ?: 0f)
        val radius = MAX_BLUR * strongest

        coc.bind(w, h)
        blurCoc.use()
        common(blurCoc, program)
        blurCoc.f4("uView", 0f, 0f, 1f, 1f)
        blurCoc.f4("uFocus", amount / strongest, zone.start, zone.endInclusive, if (maps == null) 0f else edit[Params.protectSubject] * inside(maps.subjectZone, zone))
        blurCoc.f("uReach", radius * max(w, h))
        val scaled = FloatArray(MAX_MASKS * Params.LOCAL_SLOTS)
        masks.forEachIndexed { i, m -> scaled[i * Params.LOCAL_SLOTS + Params.localBlur.slot] = local(m) / strongest }
        blurCoc.v4("uLocal", scaled)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        coc.tex.mipmaps()

        pre.bind(w, h)
        if (!pre.complete()) {
            // Dibujar en coma flotante es opcional en OpenGL ES 3.0: sin eso se usa color normal.
            pre.delete()
            pre = Target(GLES30.GL_RGBA8, GLES30.GL_UNSIGNED_BYTE).also { it.bind(w, h) }
        }
        blurPrepare.use()
        src.bind(0); blurPrepare.i("uSrc", 0)
        coc.tex.bind(8); blurPrepare.i("uCoc", 8)
        blurPrepare.f4("uView", 0f, 0f, 1f, 1f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        pre.tex.mipmaps()

        blur.bind(w, h)
        blurGather.use()
        src.bind(0); blurGather.i("uSrc", 0)
        pre.tex.bind(7); blurGather.i("uPre", 7)
        coc.tex.bind(8); blurGather.i("uCoc", 8)
        blurGather.f("uAspect", srcW.toFloat() / srcH)
        blurGather.f("uRadius", radius)
        blurGather.i("uLens", lens)
        blurGather.f4("uView", 0f, 0f, 1f, 1f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        return true
    }

    /** Los primeros puntos del control dan cambios finos y el final llega lejos. */
    private fun strength(v: Float) = (v / 100f).coerceIn(0f, 1f).pow(1.3f)

    /** Cuánto del sujeto cae en la zona nítida; su contorno solo se protege si él es lo enfocado. */
    private fun inside(subject: ClosedFloatingPointRange<Float>?, zone: ClosedFloatingPointRange<Float>): Float {
        val s = subject ?: return 0f
        val shared = minOf(s.endInclusive, zone.endInclusive) - max(s.start, zone.start)
        return Filters.smoothstep(0.3f, 0.7f, (shared + 0.01f) / (s.endInclusive - s.start + 0.01f))
    }

    private fun globals(e: Edit): FloatArray {
        val g = FloatArray(48)
        for (p in Params.global) g[p.slot] = e[p] / p.scale
        return g
    }

    private fun mixer(e: Edit): FloatArray {
        val m = FloatArray(32)
        for (i in 0 until 8) {
            m[i * 4] = e[Params.mixHue[i]] / 100f
            m[i * 4 + 1] = e[Params.mixSat[i]] / 100f
            m[i * 4 + 2] = e[Params.mixLum[i]] / 100f
        }
        return m
    }

    private fun grading(e: Edit): FloatArray {
        val out = FloatArray(16)
        Params.zones.forEachIndexed { i, z ->
            val lab = hueDirection(e[z.hue])
            val s = e[z.sat] / 100f * 0.13f
            out[i * 4] = lab.first * s
            out[i * 4 + 1] = lab.second * s
            out[i * 4 + 2] = e[z.lum] / 100f * 0.16f
        }
        return out
    }

    companion object {
        const val MAX_MASKS = MaskProgram.MAX_MASKS
        val BLACK = floatArrayOf(0f, 0f, 0f)
        val FULL = View(0f, 0f, 1f, 1f)
        /** Radio del desenfoque máximo, como fracción del lado largo. */
        private const val MAX_BLUR = 0.035f
        /** Valor de skyEdge que ocupa todo el canal. Tiene que coincidir con EDGE_MAX en common.glsl. */
        const val EDGE_MAX = 8f
        /** Desenfoque del borde de una máscara con el suavizado al máximo, como fracción del lado largo. */
        private const val SMOOTH_REACH = 0.01f
        /** Croma que suma el teñido de una máscara a toda su fuerza. */
        private const val TINT_REACH = 0.16f

        /** Dirección en el plano a/b de Oklab para un tono de la rueda (0 rojo, 120 verde, 240 azul). */
        fun hueDirection(hue: Float): Pair<Float, Float> {
            val stops = floatArrayOf(29f, 110f, 142f, 195f, 264f, 328f, 389f)
            val h = ((hue % 360f) + 360f) % 360f / 60f
            val i = h.toInt().coerceIn(0, 5)
            val a = Math.toRadians((stops[i] + (stops[i + 1] - stops[i]) * (h - i)).toDouble())
            return cos(a).toFloat() to sin(a).toFloat()
        }
    }
}

val Crop.isFull get() = l == 0f && t == 0f && r == 1f && b == 1f
