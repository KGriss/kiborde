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
     * Opens the long-press popup above [key] (overlay coordinates). [items] starts with the key's
     * own character: it sits right above the key and is pre-selected, so a press held too long
     * still types the key. The alternatives are laid out around it, the most useful ones (first
     * in [items]) closest; when one row is not enough, the next row goes above in the same order.
     * [pinRight], if among [items], goes in the rightmost cell of the bottom row, so that sliding
     * right from the key always ends on it ("." -> "?").
     * Returns the popup rect (overlay coordinates).
     */
    fun showPopup(key: RectF, items: List<String>, pinRight: String? = null): RectF {
        popupItems = items
        val maxCols = ((width / maxOf(key.width(), 36f * density)).toInt()).coerceIn(1, 10)
        popupCols = minOf(items.size, maxCols).coerceAtLeast(1)
        popupRows = (items.size + popupCols - 1) / popupCols
        cellW = maxOf(key.width(), 36f * density).coerceAtMost(width / popupCols.toFloat())
        cellH = key.height() * 1.05f
        val w = cellW * popupCols
        val h = cellH * popupRows
        // Centre the popup on the key, then keep it on screen; the key's character goes in the
        // column right above the key.
        // The middle cell's centre on the key's centre (not a cell boundary, with an even count).
        // With a pinned item, the key's column is the second to last: the pinned item sits right
        // next to it and is the last one, nothing to overshoot when sliding right.
        val pinning = pinRight != null && items.indexOf(pinRight) > 0 && popupCols >= 2
        var left = if (pinning) key.centerX() - cellW * (popupCols - 1.5f) else key.centerX() - cellW * (popupCols / 2 + 0.5f)
        left = left.coerceIn(0f, (width - w).coerceAtLeast(0f))
        val centerCol = ((key.centerX() - left) / cellW).toInt().coerceIn(0, popupCols - 1)
        var top = key.top - 4f * density - h
        if (top < 0f) top = 0f
        popupRect.set(left, top, left + w, top + h)
        // Columns by distance from the centre column (right first on ties), row after row.
        val order = (0 until popupCols).sortedWith(compareBy({ kotlin.math.abs(it - centerCol) }, { if (it >= centerCol) 0 else 1 }))
        cellOfItem = IntArray(items.size)
        itemOfCell = IntArray(popupCols * popupRows) { -1 }
        for (i in items.indices) {
            val cell = (i / popupCols) * popupCols + order[i % popupCols]
            cellOfItem[i] = cell
            itemOfCell[cell] = i
        }
        val pinned = if (pinRight != null) items.indexOf(pinRight) else -1
        val lastCell = popupCols - 1
        if (pinned > 0 && centerCol < lastCell) {
            val displaced = itemOfCell[lastCell]
            val from = cellOfItem[pinned]
            cellOfItem[pinned] = lastCell
            itemOfCell[lastCell] = pinned
            itemOfCell[from] = displaced
            if (displaced >= 0) cellOfItem[displaced] = from
        }
        popupSelected = 0
        popupTextSize = minOf(cellH * 0.46f, cellW * 0.5f)
        popupVisible = true
        previewVisible = false
        invalidate()
        return popupRect
    }

    /** Popup cell (row from the bottom × cols + column) of each item, and the reverse. */
    private var cellOfItem = IntArray(0)
    private var itemOfCell = IntArray(0)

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
            // Rows are stacked upward from the bottom row.
            var row = ((popupRect.bottom - y) / cellH).toInt().coerceIn(0, popupRows - 1)
            // An empty cell (incomplete top row): take the one below it.
            while (row > 0 && itemOfCell[row * popupCols + col] < 0) row--
            itemOfCell[row * popupCols + col]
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
        val radius = theme.keyCornerRadiusDp * density * 1.8f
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
                val col = cellOfItem[i] % popupCols
                val rowFromBottom = cellOfItem[i] / popupCols
                val l = popupRect.left + col * cellW
                val b = popupRect.bottom - rowFromBottom * cellH
                tmpRect.set(l, b - cellH, l + cellW, b)
                if (i == popupSelected) {
                    val inset = 2f * density
                    tmpRect.inset(inset, inset)
                    // Material 3 Expressive: the selected item is a full pill.
                    val pill = minOf(tmpRect.width(), tmpRect.height()) / 2f
                    canvas.drawRoundRect(tmpRect, pill, pill, selPaint)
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
