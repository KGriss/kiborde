package dev.kiborde.keyboard.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import dev.kiborde.theme.KeyboardTheme

/**
 * Transparent view covering the whole keyboard window area (strip + keys). Draws the key preview
 * balloon and the long-press popup, which may extend above the key view. Never consumes touches:
 * the key view keeps tracking the finger.
 */
class KeyboardOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private var theme: KeyboardTheme = KeyboardTheme.LIGHT

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val tmpRect = RectF()

    // Preview
    private var previewVisible = false
    private val previewRect = RectF()
    private var previewLabel = ""
    private var previewTextSize = 0f

    // Popup
    private var popupVisible = false
    private val popupRect = RectF()
    private var popupItems: List<String> = emptyList()
    private var popupCols = 1
    private var popupRows = 1
    private var cellW = 0f
    private var cellH = 0f
    private var popupSelected = -1
    private var popupTextSize = 0f

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    fun setTheme(theme: KeyboardTheme) {
        this.theme = theme
        val shadow = if (theme.isDark) 0x66000000 else 0x40000000
        bgPaint.color = theme.popupBackground
        bgPaint.setShadowLayer(4f * density, 0f, 1.5f * density, shadow)
        selPaint.color = theme.accent
        invalidate()
    }

    /** Shows the preview for a key whose rect is [key] (overlay coordinates). */
    fun showPreview(key: RectF, label: String) {
        val w = maxOf(key.width() * 1.12f, 40f * density)
        val h = key.height() * 1.28f
        var left = key.centerX() - w / 2
        left = left.coerceIn(0f, (width - w).coerceAtLeast(0f))
        val bottom = key.top - 3f * density
        val top = (bottom - h).coerceAtLeast(0f)
        previewRect.set(left, top, left + w, top + h)
        previewLabel = label
        previewTextSize = h * 0.52f
        previewVisible = true
        invalidate()
    }

    fun hidePreview() {
        if (!previewVisible) return
        previewVisible = false
        invalidate()
    }

    /**
     * Opens the long-press popup above [key] (overlay coordinates). The [defaultIndex] item is placed
     * right above the key. Returns the popup rect (overlay coordinates).
     */
    fun showPopup(key: RectF, items: List<String>, defaultIndex: Int): RectF {
        popupItems = items
        val maxCols = ((width / maxOf(key.width(), 36f * density)).toInt()).coerceIn(1, 8)
        popupCols = minOf(items.size, maxCols).coerceAtLeast(1)
        popupRows = (items.size + popupCols - 1) / popupCols
        cellW = maxOf(key.width(), 36f * density).coerceAtMost(width / popupCols.toFloat())
        cellH = key.height() * 1.05f
        val w = cellW * popupCols
        val h = cellH * popupRows
        val defCol = defaultIndex % popupCols
        var left = key.centerX() - cellW * (defCol + 0.5f)
        left = left.coerceIn(0f, (width - w).coerceAtLeast(0f))
        var top = key.top - 4f * density - h
        if (top < 0f) top = 0f
        popupRect.set(left, top, left + w, top + h)
        popupSelected = defaultIndex.coerceIn(0, items.size - 1)
        popupTextSize = minOf(cellH * 0.46f, cellW * 0.5f)
        popupVisible = true
        previewVisible = false
        invalidate()
        return popupRect
    }

    /**
     * Updates the selection for a finger at ([x], [y]) (overlay coordinates).
     * [cancelBelowY]: if the finger goes below it, nothing is selected.
     * Returns the selected index or -1.
     */
    fun updatePopupSelection(x: Float, y: Float, cancelBelowY: Float): Int {
        if (!popupVisible) return -1
        val sel = if (y > cancelBelowY) {
            -1
        } else {
            val col = ((x - popupRect.left) / cellW).toInt().coerceIn(0, popupCols - 1)
            // Rows are stacked upward from the bottom row (row 0 = items 0..cols-1).
            val rowFromBottom = ((popupRect.bottom - y) / cellH).toInt().coerceIn(0, popupRows - 1)
            val idx = rowFromBottom * popupCols + col
            if (idx < popupItems.size) idx else popupItems.size - 1
        }
        if (sel != popupSelected) {
            popupSelected = sel
            invalidate()
        }
        return sel
    }

    fun popupItem(index: Int): String? = popupItems.getOrNull(index)

    /** Currently selected popup item, -1 if none. */
    val popupSelection: Int get() = if (popupVisible) popupSelected else -1

    fun hidePopup() {
        if (!popupVisible) return
        popupVisible = false
        invalidate()
    }

    fun hideAll() {
        previewVisible = false
        popupVisible = false
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val radius = theme.keyCornerRadiusDp * density * 1.4f
        if (previewVisible) {
            canvas.drawRoundRect(previewRect, radius, radius, bgPaint)
            textPaint.color = theme.popupText
            textPaint.textSize = previewTextSize
            val baseline = previewRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
            canvas.drawText(previewLabel, previewRect.centerX(), baseline, textPaint)
        }
        if (popupVisible) {
            canvas.drawRoundRect(popupRect, radius, radius, bgPaint)
            textPaint.textSize = popupTextSize
            val textOffset = -(textPaint.descent() + textPaint.ascent()) / 2
            for (i in popupItems.indices) {
                val col = i % popupCols
                val rowFromBottom = i / popupCols
                val l = popupRect.left + col * cellW
                val b = popupRect.bottom - rowFromBottom * cellH
                tmpRect.set(l, b - cellH, l + cellW, b)
                if (i == popupSelected) {
                    val inset = 2f * density
                    tmpRect.inset(inset, inset)
                    canvas.drawRoundRect(tmpRect, radius * 0.8f, radius * 0.8f, selPaint)
                    tmpRect.inset(-inset, -inset)
                    textPaint.color = theme.onAccent
                } else {
                    textPaint.color = theme.popupText
                }
                val label = popupItems[i]
                if (label.length > 3) textPaint.textSize = popupTextSize * 0.62f
                canvas.drawText(label, tmpRect.centerX(), tmpRect.centerY() + textOffset * (textPaint.textSize / popupTextSize), textPaint)
                textPaint.textSize = popupTextSize
            }
        }
    }
}
