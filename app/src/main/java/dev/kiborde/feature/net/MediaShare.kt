package dev.kiborde.feature.net

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import androidx.core.content.FileProvider
import dev.kiborde.panel.PanelHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.UUID

/** MIME helpers (pure, unit tested). */
object MimeTypes {

    fun fromExtension(name: String): String? =
        when (name.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            else -> null
        }

    fun toExtension(mime: String): String = when (mime.lowercase(Locale.ROOT)) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        else -> "img"
    }

    /** Detects the image type from its first bytes. */
    fun sniff(header: ByteArray): String? {
        fun at(i: Int) = if (i < header.size) header[i].toInt() and 0xFF else -1
        return when {
            at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47 -> "image/png"
            at(0) == 0xFF && at(1) == 0xD8 -> "image/jpeg"
            at(0) == 'G'.code && at(1) == 'I'.code && at(2) == 'F'.code -> "image/gif"
            at(0) == 'R'.code && at(1) == 'I'.code && at(2) == 'F'.code && at(3) == 'F'.code &&
                at(8) == 'W'.code && at(9) == 'E'.code && at(10) == 'B'.code && at(11) == 'P'.code -> "image/webp"
            else -> null
        }
    }

    /** True when an editor declaring [accepted] (EditorInfo.contentMimeTypes) takes [mime]. */
    fun accepts(accepted: List<String>, mime: String): Boolean {
        val m = mime.lowercase(Locale.ROOT)
        return accepted.any { a ->
            val p = a.lowercase(Locale.ROOT).trim()
            p == m || p == "*/*" || (p.endsWith("/*") && m.startsWith(p.dropLast(1)))
        }
    }
}

/** An image ready to be handed to the app: a file in cache/shared_media. */
data class SharedImage(val file: File, val mime: String)

object SharedMedia {
    const val DIR = "shared_media"
    private const val MAX_AGE_MS = 24L * 60 * 60 * 1000

    fun dir(context: Context): File = File(context.cacheDir, DIR).also { it.mkdirs() }

    fun newFile(context: Context, ext: String): File =
        File(dir(context), "kib_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.$ext")

    fun uriFor(context: Context, file: File) =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /** Deletes shared files older than a day (called opportunistically before each send). */
    fun cleanOld(context: Context, now: Long = System.currentTimeMillis()) {
        dir(context).listFiles()?.forEach { f ->
            if (f.isFile && now - f.lastModified() > MAX_AGE_MS) runCatching { f.delete() }
        }
    }
}

/** Sends images to the app (or falls back gracefully). */
object ImageSender {

    /** The image arrived after a change of conversation: it is not sent there. */
    const val FIELD_CHANGED = "Vous avez changé de champ : l'image n'a pas été envoyée."

    /**
     * Downloads (http/https URL) or copies (absolute file path) an image into cache/shared_media
     * under a unique name, detecting its real type. Failures are [NetException]s.
     */
    suspend fun prepareFrom(context: Context, urlOrPath: String): SharedImage {
        if (urlOrPath.startsWith(DATA_SCHEME)) return withContext(Dispatchers.IO) { fromDataUrl(context, urlOrPath) }
        val remote = urlOrPath.startsWith("http://") || urlOrPath.startsWith("https://")
        return if (remote) {
            val tmp = SharedMedia.newFile(context, "tmp")
            val dl = Http.client(context).downloadTo(Request.Builder().url(urlOrPath).build(), tmp)
            withContext(Dispatchers.IO) { finalize(context, tmp, dl.contentType, urlOrPath) }
        } else {
            withContext(Dispatchers.IO) {
                val src = File(urlOrPath)
                if (!src.isFile) throw NetException(NetError.UNKNOWN, "Image introuvable.")
                val tmp = SharedMedia.newFile(context, "tmp")
                src.copyTo(tmp, overwrite = true)
                finalize(context, tmp, null, urlOrPath)
            }
        }
    }

    /** Like [prepareFrom], with the first of [urls] that gives an image; the error is that of the first one. */
    suspend fun prepareFirst(context: Context, urls: List<String>): SharedImage {
        var error: NetException? = null
        for (url in urls) {
            try {
                return prepareFrom(context, url)
            } catch (e: NetException) {
                if (error == null) error = e
            }
        }
        throw error ?: NetException(NetError.UNKNOWN, "Image introuvable.")
    }

    /** An image written in the page itself: `data:image/jpeg;base64,...`. */
    private fun fromDataUrl(context: Context, url: String): SharedImage {
        val header = url.substringBefore(',')
        val bytes = if (header.endsWith(";base64")) runCatching { Base64.decode(url.substringAfter(','), Base64.DEFAULT) }.getOrNull() else null
        val tmp = SharedMedia.newFile(context, "tmp")
        tmp.writeBytes(bytes ?: throw NetException(NetError.BAD_RESPONSE, "Ce fichier n'est pas une image."))
        return finalize(context, tmp, header.removePrefix(DATA_SCHEME).substringBefore(';'), "")
    }

    /** Renames [tmp] with the right extension, detecting the type from header / extension. */
    private fun finalize(context: Context, tmp: File, contentType: String?, name: String): SharedImage {
        val header = ByteArray(16)
        val n = tmp.inputStream().use { it.read(header) }
        val mime = MimeTypes.sniff(header.copyOf(maxOf(n, 0)))
            ?: contentType?.takeIf { it.startsWith("image/") }
            // The name only counts for a file: a server that announces a web page did not send the image.
            ?: MimeTypes.fromExtension(name).takeIf { contentType == null }
            ?: run {
                tmp.delete()
                throw NetException(NetError.BAD_RESPONSE, "Ce fichier n'est pas une image.")
            }
        val dest = SharedMedia.newFile(context, MimeTypes.toExtension(mime))
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
        return SharedImage(dest, mime)
    }

    private const val DATA_SCHEME = "data:"
    private const val TRANSCODE_SIDE = 2048

    /** Re-encodes a still image as PNG (for editors that accept PNG but not the original type). */
    fun transcodeToPng(context: Context, img: SharedImage): SharedImage? {
        if (img.mime == "image/gif") return null // would lose the animation
        // Bounded: a photo of 50 megapixels does not fit in memory.
        val bmp = ImageDecoder.decode(img.file, TRANSCODE_SIDE) ?: return null
        val dest = SharedMedia.newFile(context, "png")
        dest.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return SharedImage(dest, "image/png")
    }

    /**
     * Hands [image] to the app through the host. Must be called on the main thread.
     * Returns a short message to show to the user, or null when the image was accepted.
     *
     * Fallbacks when the field refuses images: web images are inserted as a link; images that
     * only exist locally (gallery import) are copied to the clipboard.
     */
    suspend fun deliver(host: PanelHost, image: SharedImage, description: String, remoteUrl: String?): String? {
        val ctx = host.context
        val accepted = host.acceptedMimeTypes()
        var toSend = image
        if (!MimeTypes.accepts(accepted, image.mime) && MimeTypes.accepts(accepted, "image/png")) {
            withContext(Dispatchers.Default) { transcodeToPng(ctx, image) }?.let { toSend = it }
        }
        if (MimeTypes.accepts(accepted, toSend.mime)) {
            val uri = SharedMedia.uriFor(ctx, toSend.file)
            if (host.commitImage(uri, toSend.mime, description)) return null
        }
        if (remoteUrl != null) {
            host.commitText(remoteUrl)
            return "Ce champ n'accepte pas les images : lien inséré."
        }
        val uri = SharedMedia.uriFor(ctx, image.file)
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newUri(ctx.contentResolver, description.ifBlank { "Image" }, uri))
        return "Image copiée — collez-la."
    }
}
