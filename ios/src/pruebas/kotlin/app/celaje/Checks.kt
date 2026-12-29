package app.celaje

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import app.celaje.ai.AiException
import app.celaje.ai.OpenRouter
import app.celaje.base.toData
import app.celaje.data.ExportOptions
import app.celaje.data.Photos
import app.celaje.data.Vault
import app.celaje.model.Edit
import app.celaje.model.Heal
import app.celaje.model.Params
import app.celaje.render.Device
import app.celaje.ui.Export
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.stream.IntStream
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.abs
import kotlin.time.TimeSource
import kotlinx.cinterop.alloc
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.Photos.PHAccessLevelReadWrite
import platform.Photos.PHAuthorizationStatusNotDetermined
import platform.Photos.PHPhotoLibrary
import platform.darwin.KERN_SUCCESS
import platform.darwin.TASK_VM_INFO
import platform.darwin.mach_msg_type_number_tVar
import platform.darwin.mach_task_self_
import platform.darwin.task_info
import platform.darwin.task_vm_info_data_t
import platform.posix.exit
import platform.posix.sleep

/** Corre RenderChecks y prueba lo que solo existe en iOS. Termina la app con 0 si todo salió bien. */
internal class Checks(private val app: ContraluzApp, private val photos: File, private val out: File) {
    private val shared = RenderChecks(app, File(out, "motor").apply { mkdirs() }) { File(photos, it).inputStream() }
    private fun expect(ok: Boolean, what: () -> String = { "no se cumple" }) { if (!ok) throw AssertionError(what()) }
    private fun same(want: Any?, got: Any?) = expect(want == got) { "se esperaba $want y salió $got" }

    /** El resultado queda en un archivo que leen las pruebas de la interfaz. */
    private fun say(text: String) {
        println(text)
        File(out, "medidas.txt").appendText(text + "\n")
    }

    fun run() {
        var bad = 0
        fun one(name: String, work: () -> Unit) = autoreleasepool {
            val t = TimeSource.Monotonic.markNow()
            val problem = runCatching(work).exceptionOrNull()
            if (problem != null) bad++
            say("PRUEBA ${if (problem == null) "bien " else "FALLA"} $name, ${t.elapsedNow().inWholeMilliseconds} ms, ${memory()} MB${problem?.let { "\n" + it.stackTraceToString() }.orEmpty()}")
        }
        // Sin permiso, guardar una foto se quedaría esperando la respuesta.
        while (PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite) == PHAuthorizationStatusNotDetermined) sleep(1u)
        listOf(::files, ::text, ::secret, ::settings, ::network, ::turnedPhoto, ::hugePhoto, ::savedPhotoKeepsItsData, ::library).forEach { one(it.name, it) }
        shared.all.forEach { (n, w) -> one(n, w) }
        one("analysisCanRepeatWithoutGrowing") {
            val p = shared.photo("cat.jpg")
            repeat(3) { app.scene.analyze(p) }
            expect(memory() < 900) { "${memory()} MB" }
        }
        say(if (bad == 0) "PRUEBAS BIEN" else "PRUEBAS CON $bad FALLAS")
        exit(if (bad == 0) 0 else 1)
    }

    private fun memory(): Long = memScoped {
        val info = alloc<task_vm_info_data_t>()
        val n = alloc<mach_msg_type_number_tVar>()
        n.value = (sizeOf<task_vm_info_data_t>() / 4).convert()
        if (task_info(mach_task_self_, TASK_VM_INFO.convert(), info.ptr.reinterpret(), n.ptr) == KERN_SUCCESS) (info.phys_footprint shr 20).toLong() else -1
    }

    private fun files() {
        val dir = File(app.cacheDir, "prueba").apply { deleteRecursively(); expect(mkdirs()) }
        val f = File(dir, "a/b.txt")
        expect(File(dir, "a").mkdirs())
        f.writeText("hola ñ")
        f.appendText(" y adiós")
        same("hola ñ y adiós", f.readText())
        expect(f.path.startsWith("~/")) { f.path }
        same(f, File(f.real))
        expect(f.renameTo(File(dir, "c.txt")) && !f.exists())
        same(setOf("a", "c.txt"), dir.listFiles()!!.map { it.name }.toSet())
        expect(abs(File(dir, "c.txt").lastModified() - System.currentTimeMillis()) < 5000)
        // Datos comprimidos, en bloques que no coinciden con los del búfer.
        val data = ByteArray(300_001) { (it * 31 / 7).toByte() }
        val z = ByteArrayOutputStream().also { o -> DataOutputStream(DeflaterOutputStream(o)).use { d -> d.writeInt(-5); d.writeShort(65535); d.writeFloat(1.5f); d.write(data) } }.toByteArray()
        DataInputStream(InflaterInputStream(ByteArrayInputStream(z)).buffered()).use { d ->
            same(-5, d.readInt()); same((-1).toShort(), d.readShort()); same(1.5f, d.readFloat())
            expect(ByteArray(data.size).also(d::readFully).contentEquals(data))
        }
        dir.deleteRecursively()
        expect(!dir.exists())
        same("ba7816bf", MessageDigest.getInstance("SHA-256").digest("abc".encodeToByteArray()).take(4).joinToString("") { "%02x".format(it.toInt() and 255) })
        val hits = kotlin.concurrent.AtomicInt(0)
        IntStream.range(3, 1003).parallel().forEach { hits.addAndGet(it) }
        same((3 until 1003).sum(), hits.value)
    }

    private fun text() {
        same("-0.50 +3 07 100% b", "%.2f %+d %02d %d%% %2\$s".format(Locale.US, -0.5, 3, 7, 100).replace(Regex(" 3$"), " b"))
        same("1,3", "%.1f".format(Locale("es_ES"), 1.25))
        val before = Texts.language
        for ((l, want) in listOf("es" to "Guardar", "en" to "Save")) { Texts.language = l; same(want, str(R.string.save)) }
        Texts.language = before
        same(STRINGS_EN.size, STRINGS_ES.size)
    }

    private fun secret() {
        val v = Vault(app)
        val old = v.secret
        v.secret = "clave de prueba"
        same("clave de prueba", Vault(app).secret)
        v.secret = null
        same(null, v.secret)
        v.secret = old
    }

    private fun settings() {
        val p = app.getSharedPreferences("prueba", Context.MODE_PRIVATE)
        p.edit().putInt("n", 4).putLong("l", 1L shl 40).putBoolean("b", true).putString("s", "ñ").commit()
        val q = app.getSharedPreferences("prueba", Context.MODE_PRIVATE)
        same(listOf<Any?>(4, 1L shl 40, true, "ñ", "no"), listOf(q.getInt("n", 0), q.getLong("l", 0), q.getBoolean("b", false), q.getString("s", null), q.getString("x", "no")))
        val e = q.edit()
        for (k in q.all.keys) e.remove(k)
        e.commit()
        same(null, p.getString("s", null))
    }

    /** Consultas reales, sin costo: la última versión en GitHub y un pedido que OpenRouter rechaza por la clave. */
    private fun network() {
        val c = URL("https://api.github.com/repos/frankvx97/contraluz-app/releases/latest").openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", "Contraluz")
        // GitHub limita las consultas de las máquinas compartidas de sus propias pruebas.
        expect(c.responseCode in listOf(200, 403, 429)) { "GitHub ${c.responseCode}" }
        expect(c.inputStream.use { it.readBytes() }.isNotEmpty())
        val o = OpenRouter("clave-falsa")
        for (ask in listOf({ o.checkKey() }, { o.select("google/gemini-3-flash", "el gato", shared.photo("cat.jpg")); Unit })) {
            val e = runCatching(ask).exceptionOrNull()
            expect(e is AiException) { "OpenRouter: $e" }
            say("OpenRouter rechaza la clave falsa: ${e?.message}")
        }
    }

    /** Una foto con la marca de girada se abre derecha. */
    private fun turnedPhoto() {
        val p = shared.photo("portrait.jpg")
        val b = Photos.decode(app, turned(p), null)
        same(p.height to p.width, b.width to b.height)
        // Girada 90° a la derecha: la esquina superior izquierda pasa a ser la superior derecha.
        fun near(a: Int, c: Int) = listOf(16, 8, 0).all { abs((a shr it and 255) - (c shr it and 255)) < 24 }
        expect(near(p.getPixel(8, 8), b.getPixel(b.width - 9, 8))) { "${p.getPixel(8, 8).toUInt().toString(16)} ${b.getPixel(b.width - 9, 8).toUInt().toString(16)}" }
    }

    private fun turned(p: Bitmap): Uri {
        val raw = ByteArrayOutputStream().also { p.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        val exif = intArrayOf(0xFF, 0xE1, 0, 34, 0x45, 0x78, 0x69, 0x66, 0, 0, 0x4D, 0x4D, 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0)
        val f = File(app.cacheDir, "girada.jpg")
        f.writeBytes(raw.copyOf(2) + ByteArray(exif.size) { exif[it].toByte() } + raw.copyOfRange(2, raw.size))
        return Uri.fromFile(f)
    }

    /** Una foto de 50 MP girada, con todo lo que gasta memoria. */
    private fun hugePhoto() {
        val big = Bitmap.createScaledBitmap(shared.photo("portrait.jpg"), 8160, 6120, true)
        val u = turned(big)
        big.recycle()
        same(Device.limits.previewSide, Photos.decode(app, u, Device.limits.previewSide).height)
        val back = Photos.decode(app, Export.run(app, u, Edit(heals = listOf(Heal(0.2f, 0.8f, 0.4f, 0.8f, 0.04f))).set(Params.lensBlur, 60f), ExportOptions(maxSide = 2048)), null)
        same(2048, back.height)
        shared.keep("render_huge", back)
    }

    private fun savedPhotoKeepsItsData() {
        val u = Photos.save(app, shared.photo("cat.jpg"), turned(shared.photo("cat.jpg")), ExportOptions())
        val file = Photos.file(app, u, "image/jpeg")
        expect(BitmapFactory.decodeByteArray(file.readBytes(), 0, file.length().toInt()) != null)
        same(shared.photo("cat.jpg").width, Photos.decode(app, u, null).width)
        expect(Photos.longSide(app, u)!! > 100)
    }

    private fun library() {
        val all = Photos.gallery(app)
        say("Fototeca: ${all.size} fotos, álbumes ${all.map { it.album }.distinct()}")
        expect(all.any { it.album == Photos.ALBUM })
        val t = Photos.thumbnail(app, all.first().uri, 300)
        expect(minOf(t.width, t.height) in 200..400) { "${t.width} x ${t.height}" }
    }
}
