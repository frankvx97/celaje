@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package java.net

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.concurrent.Volatile
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorTimedOut
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.HTTPBody
import platform.Foundation.HTTPMethod
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setValue
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import app.celaje.base.toBytes
import app.celaje.base.toData

class SocketTimeoutException(message: String) : IOException(message)

class URL(private val text: String) {
    fun openConnection() = HttpURLConnection(text)
    fun openStream(): InputStream = openConnection().let { c ->
        if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
        c.inputStream
    }
}

/** Una consulta por la red. Bloquea el hilo que pregunta la respuesta. */
class HttpURLConnection(private val url: String) {
    var connectTimeout = 0
    var readTimeout = 0
    var requestMethod = "GET"
    var doOutput = false
    private val headers = ArrayList<Pair<String, String>>()
    private val body = ByteArrayOutputStream()
    val outputStream: OutputStream get() = body
    fun setRequestProperty(k: String, v: String) { headers += k to v }

    @Volatile private var task: NSURLSessionDataTask? = null
    @Volatile private var cut = false
    private var answer: NSHTTPURLResponse? = null
    private var data: NSData? = null

    private fun run() {
        if (answer != null) return
        val at = NSURL.URLWithString(url) ?: throw IOException("Dirección inválida")
        val r = NSMutableURLRequest(at, NSURLRequestReloadIgnoringLocalCacheData, if (readTimeout > 0) readTimeout / 1000.0 else 60.0)
        r.HTTPMethod = requestMethod
        for ((k, v) in headers) r.setValue(v, forHTTPHeaderField = k)
        if (doOutput) r.HTTPBody = body.toByteArray().toData()
        val done = dispatch_semaphore_create(0)
        var problem: NSError? = null
        val t = session.dataTaskWithRequest(r) { d, a, e ->
            data = d
            answer = a as? NSHTTPURLResponse
            problem = e
            dispatch_semaphore_signal(done)
        }
        task = t
        if (cut) throw IOException("Cancelado")
        t.resume()
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
        problem?.let {
            if (it.code == NSURLErrorTimedOut) throw SocketTimeoutException(it.localizedDescription)
            throw IOException(it.localizedDescription)
        }
        if (answer == null) throw IOException("Sin respuesta")
    }

    val responseCode: Int get() { run(); return answer!!.statusCode.toInt() }
    val inputStream: InputStream get() { run(); return ByteArrayInputStream(data?.toBytes() ?: ByteArray(0)) }
    val errorStream: InputStream? get() = inputStream

    /** Corta la consulta si sigue en curso. */
    fun disconnect() {
        cut = true
        task?.cancel()
    }

    private companion object {
        val session = NSURLSession.sessionWithConfiguration(
            NSURLSessionConfiguration.ephemeralSessionConfiguration().apply { timeoutIntervalForResource = 600.0; waitsForConnectivity = false },
        )
    }
}
