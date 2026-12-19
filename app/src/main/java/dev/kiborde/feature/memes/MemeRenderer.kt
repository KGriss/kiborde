package dev.kiborde.feature.memes

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.media.ExifInterface
import java.io.File
import java.util.Locale

/**
 * Greedy word wrapping + auto sizing for the classic meme caption, independent of Android
 * (the text width is injected as [measure]) so it can be unit tested.
 */
object MemeTextLayout {

    data class Fit(val lines: List<String>, val textSize: Float)

    /**
     * Finds the largest text size in [minSize]..[maxSize] such that [text] wrapped to [maxWidth]
     * takes at most [maxLines] lines and [maxHeight] (line height = size * [lineSpacing]).
     * Words longer than a line are broken. At [minSize] the result may overflow (never crashes).
     */
    fun fit(
        text: String,
        maxWidth: Float,
        maxHeight: Float,
        maxSize: Float,
        minSize: Float,
        maxLines: Int = 4,
        lineSpacing: Float = 1.05f,
        measure: (String, Float) -> Float,
    ): Fit {
        val clean = text.trim().replace(Regex("[ \\t]+"), " ")
        if (clean.isEmpty()) return Fit(emptyList(), maxSize)
        var size = maxSize
        while (true) {
            val lines = wrap(clean, maxWidth) { measure(it, size) }
            val fits = lines.size <= maxLines && lines.size * size * lineSpacing <= maxHeight
            if (fits || size <= minSize) return Fit(lines, size)
            size = maxOf(minSize, size * 0.93f - 0.5f)
        }
    }

    fun wrap(text: String, maxWidth: Float, width: (String) -> Float): List<String> {
        val lines = ArrayList<String>()
        for (paragraph in text.split('\n')) {
            var cur = ""
            for (word in paragraph.trim().split(' ').filter { it.isNotEmpty() }) {
                val candidate = if (cur.isEmpty()) word else "$cur $word"
                if (width(candidate) <= maxWidth) {
                    cur = candidate
                    continue
                }
                if (cur.isNotEmpty()) lines += cur
                cur = ""
                var w = word
                while (width(w) > maxWidth && w.length > 1) {
                    var cut = w.length - 1
                    while (cut > 1 && width(w.substring(0, cut)) > maxWidth) cut--
                    lines += w.substring(0, cut)
                    w = w.substring(cut)
                }
                cur = w
            }
            if (cur.isNotEmpty()) lines += cur
        }
        return lines
    }
}

/** Draws classic meme captions (white condensed bold uppercase, black outline) on a bitmap. */
object MemeRenderer {

    /** Decodes [file] with a maximum side of [maxSide], honoring the EXIF orientation. */
    fun decode(file: File, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = BitmapFactory.decodeFile(file.path, opts) ?: return null
        val rotation = runCatching {
            when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (rotation != 0f) {
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true)
            if (rotated !== bmp) bmp.recycle()
            bmp = rotated
        }
        return bmp
    }

    /**
     * Returns a new bitmap: [source] scaled so its longest side is [maxSide] (never enlarged
     * beyond that, but small images are enlarged to at least [minSide] wide for crisp text),
     * with [top] / [bottom] captions.
     */
    fun render(source: Bitmap, top: String, bottom: String, maxSide: Int = 1080, minSide: Int = 480): Bitmap {
        val longest = maxOf(source.width, source.height).toFloat()
        val shortest = minOf(source.width, source.height).toFloat()
        val scale = when {
            longest > maxSide -> maxSide / longest
            shortest < minSide -> minOf(minSide / shortest, maxSide / longest)
            else -> 1f
        }
        val w = maxOf(1, (source.width * scale).toInt())
        val h = maxOf(1, (source.height * scale).toInt())
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(source, null, android.graphics.Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))

        val margin = w * 0.03f
        val boxW = w - 2 * margin
        val boxH = h * 0.30f
        val maxSize = minOf(h * 0.13f, w * 0.14f)
        val minSize = maxOf(10f, w * 0.035f)

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val stroke = Paint(fill).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeMiter = 2f
        }

        fun layout(raw: String): MemeTextLayout.Fit {
            val text = raw.uppercase(Locale.getDefault())
            return MemeTextLayout.fit(text, boxW, boxH, maxSize, minSize) { s, size ->
                fill.textSize = size
                // the outline widens the glyphs: keep some room for it
                fill.measureText(s) + size * 0.14f
            }
        }

        fun draw(fit: MemeTextLayout.Fit, fromTop: Boolean) {
            if (fit.lines.isEmpty()) return
            fill.textSize = fit.textSize
            stroke.textSize = fit.textSize
            stroke.strokeWidth = fit.textSize * 0.14f
            val lineH = fit.textSize * 1.05f
            val fm = fill.fontMetrics
            val blockH = lineH * fit.lines.size
            val startTop = if (fromTop) margin else h - margin - blockH
            fit.lines.forEachIndexed { i, line ->
                val baseline = startTop + i * lineH + (lineH - (fm.descent - fm.ascent)) / 2f - fm.ascent
                canvas.drawText(line, w / 2f, baseline, stroke)
                canvas.drawText(line, w / 2f, baseline, fill)
            }
        }

        draw(layout(top), fromTop = true)
        draw(layout(bottom), fromTop = false)
        return out
    }
}
