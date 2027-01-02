package dev.kiborde.feature.net

import android.content.Context
import android.net.ConnectivityManager
import dev.kiborde.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The single OkHttp client shared by the translator, the image search, the browser's image
 * downloads and Coil. Sane timeouts (the keyboard must never hang), a response cache and the
 * Kiborde user agent.
 */
object Http {
    const val CONNECT_TIMEOUT_S = 8L
    const val READ_TIMEOUT_S = 12L
    const val CALL_TIMEOUT_S = 25L

    val userAgent: String = "Kiborde/${BuildConfig.VERSION_NAME} (Android keyboard)"

    @Volatile
    private var instance: OkHttpClient? = null

    fun client(context: Context): OkHttpClient =
        instance ?: synchronized(this) {
            instance ?: build(context.applicationContext).also { instance = it }
        }

    /** True on mobile data, or when the phone does not say. */
    fun isMetered(context: Context): Boolean =
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

    private fun build(context: Context): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_S, TimeUnit.SECONDS)
            .writeTimeout(READ_TIMEOUT_S, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_S, TimeUnit.SECONDS)
            .cache(Cache(File(context.cacheDir, "http"), 20L * 1024 * 1024))
            .addNetworkInterceptor { chain ->
                val url = chain.request().url
                if (!url.isHttps && !LocalNetwork.contains(url.host)) {
                    throw NetException(NetError.BLOCKED, "Adresse non sécurisée : il faut une adresse en https.")
                }
                chain.proceed(chain.request())
            }
            .addInterceptor { chain ->
                val req = chain.request()
                chain.proceed(
                    if (req.header("User-Agent") == null) {
                        req.newBuilder().header("User-Agent", userAgent).build()
                    } else {
                        req
                    },
                )
            }
            .build()
}

/**
 * Runs the call and [read]s its response, both on a thread of OkHttp: the caller may be on the main
 * one. Cancelling the coroutine cancels the call, even in the middle of the body.
 */
suspend fun <T> Call.await(read: (Response) -> T): T = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            val result = runCatching { response.use(read) }
            if (cont.isActive) result.fold(cont::resume, cont::resumeWithException)
        }
    })
}

/**
 * Executes [request] and returns the body as text. Any failure is reported as a [NetException]
 * (never another exception type except coroutine cancellation).
 */
suspend fun OkHttpClient.fetchString(request: Request): String = try {
    newCall(request).await { resp ->
        if (!resp.isSuccessful) throw NetException.fromHttpStatus(resp.code)
        resp.body.string()
    }
} catch (t: Throwable) {
    throw NetException.from(t)
}

/** HTTP status and body of a response, whatever the status. */
data class RawResponse(val code: Int, val body: String) {
    val isSuccessful: Boolean get() = code in 200..299
}

/**
 * Like [fetchString] but returns error bodies too, so that callers can read the JSON error a
 * service sends with a 4xx status. Transport failures are still reported as [NetException].
 */
suspend fun OkHttpClient.fetchRaw(request: Request): RawResponse = try {
    newCall(request).await { resp -> RawResponse(resp.code, resp.body.string()) }
} catch (t: Throwable) {
    throw NetException.from(t)
}

/** For addresses that contain what the user typed: neither they nor the answers are kept on disk. */
fun Request.Builder.private(): Request.Builder = cacheControl(CacheControl.Builder().noStore().build())

/** Result of [downloadTo]. */
data class Downloaded(val file: File, val contentType: String?)

/**
 * Downloads [request] into [dest] (written atomically through a .part file), refusing bodies
 * larger than [maxBytes]. Reports failures as [NetException].
 */
suspend fun OkHttpClient.downloadTo(request: Request, dest: File, maxBytes: Long = 25L * 1024 * 1024): Downloaded {
    val part = File(dest.parentFile, dest.name + ".part")
    try {
        return newCall(request).await { resp ->
            if (!resp.isSuccessful) throw NetException.fromHttpStatus(resp.code)
            val body = resp.body
            if (body.contentLength() > maxBytes) throw NetException(NetError.BAD_RESPONSE, "Image trop volumineuse.")
            dest.parentFile?.mkdirs()
            var total = 0L
            body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) throw NetException(NetError.BAD_RESPONSE, "Image trop volumineuse.")
                        out.write(buf, 0, n)
                    }
                }
            }
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
            }
            Downloaded(dest, body.contentType()?.let { "${it.type}/${it.subtype}" })
        }
    } catch (t: Throwable) {
        runCatching { part.delete() }
        throw NetException.from(t)
    }
}
