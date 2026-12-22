package dev.kiborde.keyboard.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import dev.kiborde.engine.KeyBox
import dev.kiborde.engine.KeyboardGeometry
import dev.kiborde.engine.TouchPoint
import dev.kiborde.ime.EnterAction
import dev.kiborde.ime.ShiftState
import dev.kiborde.keyboard.layout.Key
import dev.kiborde.keyboard.layout.KeyIcon
import dev.kiborde.keyboard.layout.KeyType
import dev.kiborde.keyboard.layout.Keyboard
import dev.kiborde.keyboard.layout.KeyboardMode
import dev.kiborde.theme.KeyboardTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The letter / symbol keys, drawn on a Canvas for minimal latency.
 *
 * - Geometry is computed once per layout / size change ([computeGeometry]); onDraw allocates nothing.
 * - Touch: one [Pointer] per finger. A new finger commits the pending key of the previous ones
 *   (fast two-thumb typing never loses letters). Hit boxes fill the gaps between keys.
 * - Long press opens the popup (accents), with slide selection; space / backspace swipes; gesture
 *   typing with a fading trail; backspace auto-repeat with acceleration.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val overlay: KeyboardOverlayView) : View(context) {

    var listener: KeyboardActionListener? = null

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val handler = Handler(Looper.getMainLooper())

    var keyboard: Keyboard? = null
        private set
    private var theme: KeyboardTheme = KeyboardTheme.LIGHT
    var config = KeyboardViewConfig()
        private set
    private var shiftState = ShiftState.OFF
    private var enterAction = EnterAction.NEWLINE
    private var gestureAllowedByField = true

    /** Height of a regular key row, in px (set by the service from the preferences). */
    var rowHeightPx: Int = (52 * density).toInt()
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }
    var bottomPaddingPx: Int = 0
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }
    private val topPaddingPx = (4 * density).toInt()
    private val basePaddingBottom = (4 * density).toInt()
    private val hGap = 5f * density
    private val vGap = 9f * density

    // ------------------------------------------------------------------------------- geometry
    private var keys: List<Key> = emptyList()
    private var rects: Array<RectF> = emptyArray()
    private var hits: Array<RectF> = emptyArray()
    private var rowStart = IntArray(0)
    private var rowTop = FloatArray(0)
    private var rowBottom = FloatArray(0)
    private var labelSizes = FloatArray(0)
    private var commonKeyWidth = 1f
    private var commonKeyHeight = 1f
    private var geometryValid = false

    // ------------------------------------------------------------------------------- paints
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val funcLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val iconStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.8f
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tmpRect = RectF()
    private val locKeyboard = IntArray(2)
    private val locOverlay = IntArray(2)

    // ------------------------------------------------------------------------------- touch state
    private enum class PState { IDLE, NORMAL, POPUP, SPACE_SWIPE, DELETE_SWIPE, GESTURE, REPEAT }

    private inner class Pointer {
        var id = -1
        var state = PState.IDLE
        var keyIndex = -1
        var downKeyIndex = -1
        var downX = 0f
        var downY = 0f
        var tapX = 0f
        var tapY = 0f
        var consumed = false
        var anchorX = 0f
        var swipeWords = 0
        /** Slid right from a key with [Key.swipeRight]: release types that instead. */
        var flicked = false
        var repeatCount = 0
        var repeatStart = 0L
        var visited = BooleanArray(0)
        var visitedCount = 0
        /** Last known position, and the one when the popup opened. */
        var lastX = 0f
        var lastY = 0f
        var popupX = 0f
        var popupY = 0f
        var popupMoved = false
        val longPress = Runnable { onLongPressTimeout(this) }
        val repeat = Runnable { onRepeat(this) }

        fun reset() {
            handler.removeCallbacks(longPress)
            handler.removeCallbacks(repeat)
            id = -1
            state = PState.IDLE
            keyIndex = -1
            downKeyIndex = -1
            consumed = false
            flicked = false
            swipeWords = 0
            repeatCount = 0
            visitedCount = 0
            if (visited.size != keys.size) visited = BooleanArray(keys.size) else visited.fill(false)
        }
    }

    private val pointers = Array(MAX_POINTERS) { Pointer() }

    /** Keys drawn as pressed (by key index). */
    private var pressed = BooleanArray(0)

    // Gesture trace
    private val gestureXs = FloatArray(MAX_GESTURE_POINTS)
    private val gestureYs = FloatArray(MAX_GESTURE_POINTS)
    private val gestureTs = LongArray(MAX_GESTURE_POINTS)
    private var gestureCount = 0
    /** True while the single active finger may still turn into a gesture. */
    private var gestureTracking = false
    private var trailFadeStart = 0L
    private var trailVisible = false

    init {
        isClickable = true
        isHapticFeedbackEnabled = true
        setTheme(KeyboardTheme.LIGHT)
    }

    // =============================================================================== public API

    fun setKeyboard(kb: Keyboard) {
        if (kb === keyboard) return
        cancelAllPointers()
        keyboard = kb
        keys = kb.rows.flatMap { it.keys }
        pressed = BooleanArray(keys.size)
        for (p in pointers) p.reset()
        accessibility.invalidateRoot()
        geometryValid = false
        requestLayout()
        invalidate()
        if (width > 0 && height > 0) computeGeometry()
    }

    fun setTheme(t: KeyboardTheme) {
        theme = t
        shadowPaint.color = t.keyBorder
        hintPaint.color = t.keyHintText
        trailPaint.color = t.accent
        overlay.setTheme(t)
        setBackgroundColor(t.background)
        invalidate()
    }

    fun setConfig(c: KeyboardViewConfig) {
        if (c == config) return
        val relayout = c.labelScale != config.labelScale
        config = c
        if (relayout && geometryValid) computeLabelSizes()
        invalidate()
    }

    fun setShiftState(s: ShiftState) {
        if (s == shiftState) return
        shiftState = s
        accessibility.invalidateRoot()
        invalidate()
    }

    fun setEnterAction(a: EnterAction) {
        if (a == enterAction) return
        enterAction = a
        invalidate()
    }

    fun setGestureAllowed(allowed: Boolean) {
        gestureAllowedByField = allowed
    }

    /** Cancels every touch in progress (layout switch, window hidden...). */
    fun cancelAllPointers() {
        var hadSwipe = false
        var hadCursor = false
        var hadShift = false
        for (p in pointers) {
            if (p.state == PState.DELETE_SWIPE) hadSwipe = true
            if (p.state == PState.SPACE_SWIPE) hadCursor = true
            if (p.state != PState.IDLE && keys.getOrNull(p.downKeyIndex)?.type == KeyType.SHIFT) hadShift = true
            p.reset()
        }
        pressed.fill(false)
        gestureCount = 0
        gestureTracking = false
        trailVisible = false
        overlay.hideAll()
        if (hadSwipe) {
            listener?.onBackspaceSwipe(0) // Interrupted: nothing is deleted.
            listener?.onBackspaceSwipeEnd()
        }
        if (hadCursor) listener?.onCursorGesture(false)
        if (hadShift) listener?.onShiftUp()
        invalidate()
    }

    /** Total height wanted for [kb] with the current row height. */
    fun heightFor(kb: Keyboard): Int =
        (kb.totalHeightFactor * rowHeightPx).roundToInt() + topPaddingPx + basePaddingBottom + bottomPaddingPx

    // =============================================================================== layout

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val kb = keyboard
        val h = if (kb != null) heightFor(kb) else (4 * rowHeightPx)
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cancelAllPointers()
        computeGeometry()
    }

    private fun computeGeometry() {
        val kb = keyboard ?: return
        if (width <= 0) return
        val n = keys.size
        rects = Array(n) { RectF() }
        hits = Array(n) { RectF() }
        rowStart = IntArray(kb.rows.size + 1)
        rowTop = FloatArray(kb.rows.size)
        rowBottom = FloatArray(kb.rows.size)
        val sidePad = 2f * density
        val unit = (width - 2 * sidePad) / kb.widthUnits
        var y = topPaddingPx.toFloat()
        var index = 0
        val widthCounts = HashMap<Int, Int>()
        for ((r, row) in kb.rows.withIndex()) {
            rowStart[r] = index
            val rowH = rowHeightPx * row.heightFactor
            var x = sidePad + (kb.widthUnits - row.totalWidth) * unit / 2f
            rowTop[r] = y
            rowBottom[r] = y + rowH
            for (key in row.keys) {
                val w = key.width * unit
                hits[index].set(x, y, x + w, y + rowH)
                rects[index].set(x + hGap / 2, y + vGap / 2, x + w - hGap / 2, y + rowH - vGap / 2)
                if (key.isLetter) {
                    val wi = w.toInt()
                    widthCounts[wi] = (widthCounts[wi] ?: 0) + 1
                }
                x += w
                index++
            }
            y += rowH
        }
        rowStart[kb.rows.size] = index
        // Extend hit boxes: fill spacers and the outer margins.
        for (r in kb.rows.indices) {
            val s = rowStart[r]
            val e = rowStart[r + 1]
            if (r == 0) for (i in s until e) hits[i].top = 0f
            if (r == kb.rows.size - 1) for (i in s until e) hits[i].bottom = height.toFloat()
            for (i in s until e) {
                if (keys[i].type != KeyType.SPACER) continue
                // Give the spacer area to the neighbour on the inner side.
                if (i + 1 < e && keys[i + 1].type != KeyType.SPACER && i == s) hits[i + 1].left = hits[i].left
                else if (i - 1 >= s && keys[i - 1].type != KeyType.SPACER) hits[i - 1].right = hits[i].right
            }
            var first = s
            while (first < e && keys[first].type == KeyType.SPACER) first++
            var last = e - 1
            while (last >= s && keys[last].type == KeyType.SPACER) last--
            if (first < e) hits[first].left = 0f
            if (last >= s) hits[last].right = width.toFloat()
        }
        if (kb.rows.isNotEmpty()) {
            rowTop[0] = 0f
            rowBottom[kb.rows.size - 1] = height.toFloat()
        }
        commonKeyWidth = (widthCounts.maxByOrNull { it.value }?.key ?: unit.toInt()).toFloat()
        commonKeyHeight = rowHeightPx.toFloat()
        computeLabelSizes()
        geometryValid = true
        for (p in pointers) if (p.visited.size != n) p.visited = BooleanArray(n)
        // The symbol pages have no letters: the engine keeps the geometry of the letter keys, which
        // the word being composed was typed on.
        if (kb.isAlphabetic) listener?.onGeometryChanged(buildGeometry(kb))
        invalidate()
    }

    private fun computeLabelSizes() {
        labelSizes = FloatArray(keys.size)
        val keyH = rowHeightPx - vGap
        for (i in keys.indices) {
            val k = keys[i]
            val r = rects[i]
            labelSizes[i] = when {
                k.type == KeyType.CHARACTER && k.label.length == 1 -> keyH * 0.58f * config.labelScale
                k.type == KeyType.CHARACTER -> keyH * 0.42f * config.labelScale
                else -> keyH * 0.37f * config.labelScale
            }.coerceAtMost(r.width() * minOf(0.76f * config.labelScale, 0.95f))
        }
    }

    private fun buildGeometry(kb: Keyboard): KeyboardGeometry {
        val boxes = ArrayList<KeyBox>()
        for (i in keys.indices) {
            val k = keys[i]
            if (k.type != KeyType.CHARACTER || k.output.length != 1) continue
            val c = k.output[0]
            if (!c.isLetter() && c != '\'') continue
            val r = hits[i]
            // Use the visual row band (not the extended outer margins) for the spatial model.
            val cx = rects[i].centerX()
            val cy = rects[i].centerY()
            boxes += KeyBox(c.lowercaseChar(), cx, cy, r.width(), rowHeightPx.toFloat())
        }
        return KeyboardGeometry(boxes, commonKeyWidth, commonKeyHeight)
    }

    /** Index of the key under (x, y), the nearest one if in a gap; -1 if none. */
    internal fun keyAt(x: Float, y: Float): Int {
        val kb = keyboard ?: return -1
        if (!geometryValid || kb.rows.isEmpty()) return -1
        var r = 0
        while (r < kb.rows.size - 1 && y >= rowBottom[r]) r++
        val s = rowStart[r]
        val e = rowStart[r + 1]
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (i in s until e) {
            if (keys[i].type == KeyType.SPACER) continue
            val h = hits[i]
            if (x >= h.left && x < h.right) return i
            val d = abs(x - h.centerX())
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    /** How far (x, y) is outside the touch area of key [ki], 0 inside. */
    private fun outsideDistance(ki: Int, x: Float, y: Float): Float {
        val h = hits[ki]
        return hypot(maxOf(h.left - x, x - h.right, 0f), maxOf(h.top - y, y - h.bottom, 0f))
    }

    // =============================================================================== drawing

    override fun onDraw(canvas: Canvas) {
        if (!geometryValid) return
        val upper = shiftState.isUpper && keyboard?.isAlphabetic == true
        for (i in keys.indices) {
            val k = keys[i]
            if (k.type == KeyType.SPACER) continue
            val r = rects[i]
            if (config.keyBorders) drawBorderedKeyBackground(canvas, k, r, pressed[i]) else drawFlatKeyBackground(canvas, k, r, pressed[i])
            drawKeyContent(canvas, i, k, r, upper)
        }
        if (trailVisible) drawTrail(canvas)
    }

    /** Classic style: a rounded rectangle with a soft shadow behind every key. */
    private fun drawBorderedKeyBackground(canvas: Canvas, k: Key, r: RectF, isPressed: Boolean) {
        val radius = theme.keyCornerRadiusDp * density
        val shadowOffset = 1.2f * density
        if (k.type != KeyType.ENTER) {
            tmpRect.set(r.left, r.top + shadowOffset, r.right, r.bottom + shadowOffset)
            canvas.drawRoundRect(tmpRect, radius, radius, shadowPaint)
        }
        keyPaint.color = when {
            k.type == KeyType.ENTER -> if (isPressed) blend(theme.accent, 0xFF000000.toInt(), 0.18f) else theme.accent
            isPressed -> theme.keyBackgroundPressed
            k.type == KeyType.SHIFT && shiftState == ShiftState.LOCKED -> blend(theme.specialKeyBackground, theme.accent, 0.35f)
            k.isFunctional -> theme.specialKeyBackground
            else -> theme.keyBackground
        }
        canvas.drawRoundRect(r, radius, radius, keyPaint)
    }

    /**
     * Flat (default) style: keys sit directly on the background. Only the space bar keeps a
     * discreet pill; a pressed key (and caps lock) shows a fully rounded tonal pill.
     */
    private fun drawFlatKeyBackground(canvas: Canvas, k: Key, r: RectF, isPressed: Boolean) {
        if (k.type == KeyType.SPACE) {
            val h = r.height() * 0.78f
            tmpRect.set(r.left + hGap / 2, r.centerY() - h / 2, r.right - hGap / 2, r.centerY() + h / 2)
            keyPaint.color = if (isPressed) theme.keyBackgroundPressed else theme.spaceFill
            canvas.drawRoundRect(tmpRect, h / 2, h / 2, keyPaint)
            return
        }
        val locked = k.type == KeyType.SHIFT && shiftState == ShiftState.LOCKED
        if (!isPressed && !locked) return
        keyPaint.color = theme.keyBackgroundPressed
        val radius = minOf(r.width(), r.height()) / 2f
        canvas.drawRoundRect(r, radius, radius, keyPaint)
    }

    /** Color of a key's label / icon. */
    private fun contentColor(k: Key): Int = when {
        config.keyBorders -> if (k.type == KeyType.ENTER) theme.onAccent else theme.keyText
        k.type == KeyType.SPACE -> theme.keyHintText
        k.isFunctional || k.accented -> theme.accent
        else -> theme.keyText
    }

    private fun drawKeyContent(canvas: Canvas, i: Int, k: Key, r: RectF, upper: Boolean) {
        val contentColor = contentColor(k)
        val icon = k.icon
        if (icon != null && icon != KeyIcon.SPACE) {
            drawIcon(canvas, k, r, contentColor)
            return
        }
        if (k.type == KeyType.SPACE) {
            val kb = keyboard ?: return
            if (kb.mode == KeyboardMode.NUMBER || kb.mode == KeyboardMode.PHONE || kb.mode == KeyboardMode.DATETIME) {
                drawIcon(canvas, k, r, contentColor)
            } else if (kb.isAlphabetic && kb.spaceLabel.isNotEmpty()) {
                hintPaint.textAlign = Paint.Align.CENTER
                hintPaint.textSize = (rowHeightPx - vGap) * 0.3f * config.labelScale
                hintPaint.color = theme.keyHintText
                val baseline = r.centerY() - (hintPaint.descent() + hintPaint.ascent()) / 2
                canvas.drawText(kb.spaceLabel, r.centerX(), baseline, hintPaint)
                hintPaint.textAlign = Paint.Align.RIGHT
            }
            return
        }
        val label = if (upper && k.type == KeyType.CHARACTER) k.labelUpper else k.label
        val paint = if (k.isFunctional) funcLabelPaint else labelPaint
        paint.color = contentColor
        paint.textSize = labelSizes[i]
        val phonePad = keyboard?.mode == KeyboardMode.PHONE && k.hint != null && k.hint.length > 1
        val cy = if (phonePad) r.centerY() - r.height() * 0.1f else r.centerY()
        val baseline = cy - (paint.descent() + paint.ascent()) / 2
        canvas.drawText(label, r.centerX(), baseline, paint)
        if (!config.showHints) return
        val hintIcon = k.hintIcon
        if (hintIcon == KeyIcon.MIC) {
            val size = r.height() * 0.26f
            canvas.save()
            canvas.translate(r.centerX() - size / 2, r.top + r.height() * 0.06f)
            canvas.scale(size / 24f, size / 24f)
            iconPaint.color = theme.keyHintText
            canvas.drawPath(KeyIcons.mic, iconPaint)
            canvas.restore()
        }
        val hint = k.hint ?: return
        if (phonePad) {
            hintPaint.textAlign = Paint.Align.CENTER
            hintPaint.textSize = r.height() * 0.2f
            hintPaint.color = theme.keyHintText
            canvas.drawText(hint, r.centerX(), r.bottom - r.height() * 0.12f, hintPaint)
            hintPaint.textAlign = Paint.Align.RIGHT
        } else {
            hintPaint.textSize = r.height() * (if (hint.length > 1) 0.21f else 0.26f) * config.labelScale
            hintPaint.color = theme.keyHintText
            val right = if (hint.length > 1) r.right - r.width() * 0.04f else r.right - r.width() * 0.12f
            canvas.drawText(hint, right, r.top + r.height() * 0.3f, hintPaint)
        }
    }

    private fun drawIcon(canvas: Canvas, k: Key, r: RectF, color: Int) {
        val path: Path
        var stroke = false
        when (k.icon) {
            KeyIcon.SHIFT -> when (shiftState) {
                ShiftState.OFF -> { path = KeyIcons.shiftOutline; stroke = true }
                ShiftState.ONE_SHOT, ShiftState.AUTO -> path = KeyIcons.shiftFilled
                ShiftState.LOCKED -> path = KeyIcons.capsLock
            }
            KeyIcon.DELETE -> path = KeyIcons.backspace
            KeyIcon.EMOJI -> path = KeyIcons.emoji
            KeyIcon.LANGUAGE -> path = KeyIcons.language
            KeyIcon.SPACE -> path = KeyIcons.spaceBar
            KeyIcon.MIC -> path = KeyIcons.mic
            KeyIcon.ENTER -> path = when (enterAction) {
                EnterAction.SEND -> KeyIcons.send
                EnterAction.SEARCH -> KeyIcons.search
                EnterAction.GO, EnterAction.NEXT -> KeyIcons.arrowForward
                EnterAction.PREVIOUS -> KeyIcons.arrowBack
                EnterAction.DONE -> KeyIcons.done
                EnterAction.NEWLINE, EnterAction.ENTER_KEY -> KeyIcons.enter
            }
            else -> return
        }
        // Flat style: slightly larger icons, as they have no key shape around them.
        val factor = if (config.keyBorders) 0.54f else 0.6f
        val size = minOf(r.height() * factor, r.width() * factor) * config.labelScale.coerceIn(0.8f, 1.3f)
        val scale = size / 24f
        canvas.save()
        canvas.translate(r.centerX() - size / 2, r.centerY() - size / 2)
        canvas.scale(scale, scale)
        if (stroke) {
            iconStrokePaint.color = color
            canvas.drawPath(path, iconStrokePaint)
        } else {
            iconPaint.color = if (k.type == KeyType.SHIFT && shiftState == ShiftState.LOCKED && config.keyBorders) theme.accent else color
            canvas.drawPath(path, iconPaint)
        }
        canvas.restore()
    }

    private fun drawTrail(canvas: Canvas) {
        val n = gestureCount
        if (n < 2) return
        val now = SystemClock.uptimeMillis()
        val maxW = 6f * density
        var any = false
        for (i in 1 until n) {
            val age = if (trailFadeStart > 0) now - trailFadeStart + (gestureTs[n - 1] - gestureTs[i]) else now - gestureTs[i]
            if (age > TRAIL_MS) continue
            val f = 1f - age / TRAIL_MS.toFloat()
            trailPaint.alpha = (255 * f).toInt().coerceIn(0, 255)
            trailPaint.strokeWidth = maxW * (0.35f + 0.65f * f)
            canvas.drawLine(gestureXs[i - 1], gestureYs[i - 1], gestureXs[i], gestureYs[i], trailPaint)
            any = true
        }
        if (any) postInvalidateOnAnimation() else if (trailFadeStart > 0) trailVisible = false
    }

    // =============================================================================== accessibility

    private val accessibility = KeyAccessibility(this).also { ViewCompat.setAccessibilityDelegate(this, it) }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        accessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    internal fun touchableKeys(): List<Int> = if (geometryValid) keys.indices.filter { keys[it].type != KeyType.SPACER } else emptyList()

    /** The key of index [i] and its area in [bounds]; null when the keyboard changed meanwhile. */
    internal fun keyWithBounds(i: Int, bounds: Rect): Key? {
        if (!geometryValid || i !in keys.indices) return null
        hits[i].roundOut(bounds)
        return keys[i]
    }

    /** What the key shows and types: capital letters when shift is on. */
    internal fun shownLabel(key: Key): String =
        if (shiftState.isUpper && keyboard?.isAlphabetic == true) key.labelUpper else key.label

    /** Presses a key without a finger, for a screen reader. */
    internal fun press(i: Int) {
        val key = keys.getOrNull(i) ?: return
        val l = listener ?: return
        l.onKeyDown(key)
        when (key.type) {
            KeyType.CHARACTER -> {
                val upper = shiftState.isUpper && keyboard?.isAlphabetic == true
                l.onCharacter(key, if (upper) key.outputUpper else key.output, Float.NaN, Float.NaN)
            }
            KeyType.DELETE -> l.onDelete(false)
            KeyType.SHIFT -> { l.onShiftDown(); l.onShiftUp() }
            KeyType.SPACER -> Unit
            else -> l.onSpecialKey(key)
        }
    }

    // =============================================================================== touch

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!geometryValid) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                onPointerDown(event.getPointerId(idx), event.getX(idx), event.getY(idx), event.eventTime)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val p = find(event.getPointerId(i)) ?: continue
                    if (p.state == PState.GESTURE) {
                        for (h in 0 until event.historySize) {
                            addGesturePoint(event.getHistoricalX(i, h), event.getHistoricalY(i, h), event.getHistoricalEventTime(h))
                        }
                    }
                    onPointerMove(p, event.getX(i), event.getY(i), event.eventTime)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val p = find(event.getPointerId(idx))
                if (p != null) onPointerUp(p, event.getX(idx), event.getY(idx), event.eventTime)
            }
            MotionEvent.ACTION_CANCEL -> cancelAllPointers()
        }
        return true
    }

    private fun find(id: Int): Pointer? = pointers.firstOrNull { it.id == id && it.state != PState.IDLE }

    private fun onPointerDown(id: Int, x: Float, y: Float, time: Long) {
        // A new finger commits what the other fingers were pressing (fast two-thumb typing).
        for (other in pointers) {
            if (other.state == PState.IDLE || other.id == id) continue
            commitEarly(other)
        }
        val p = pointers.firstOrNull { it.state == PState.IDLE } ?: return
        p.reset()
        val ki = keyAt(x, y)
        if (ki < 0) return
        p.id = id
        p.state = PState.NORMAL
        p.keyIndex = ki
        p.downKeyIndex = ki
        p.downX = x; p.downY = y
        p.tapX = x; p.tapY = y
        p.lastX = x; p.lastY = y
        p.anchorX = x
        p.visited[ki] = true
        val key = keys[ki]
        setPressed(ki, true)
        listener?.onKeyDown(key)
        when (key.type) {
            KeyType.SHIFT -> listener?.onShiftDown()
            KeyType.DELETE -> handler.postDelayed(p.repeat, REPEAT_START_MS)
            else -> Unit
        }
        if (key.type != KeyType.DELETE) handler.postDelayed(p.longPress, longPressDelayFor(key))
        if (key.type == KeyType.CHARACTER) showPreviewFor(ki)
        gestureTracking = false
        if (gestureEligible(key)) {
            gestureCount = 0
            trailVisible = false
            gestureTracking = true
            addGesturePoint(x, y, time)
        }
    }

    private fun gestureEligible(key: Key): Boolean =
        config.gestureTyping && gestureAllowedByField && key.isLetter && keyboard?.isAlphabetic == true &&
            pointers.count { it.state != PState.IDLE } <= 1

    /** Another finger touched the keyboard while [p] was down: resolve [p] now. */
    private fun commitEarly(p: Pointer) {
        when (p.state) {
            PState.NORMAL -> {
                val key = keys.getOrNull(p.keyIndex) ?: return
                when (key.type) {
                    // Shift stays held while letters are typed (not a long press for caps lock).
                    KeyType.SHIFT -> handler.removeCallbacks(p.longPress)
                    // Backspace, touched just before:
                    KeyType.DELETE -> {
                        // the deletion comes before the next letter; the held key then stops there.
                        handler.removeCallbacks(p.repeat)
                        if (p.repeatCount == 0) listener?.onDelete(false)
                        p.consumed = true
                        setPressed(p.keyIndex, false)
                    }
                    else -> {
                        handler.removeCallbacks(p.longPress)
                        fireKeyOrFlick(p, key)
                        p.consumed = true
                        setPressed(p.keyIndex, false)
                        overlay.hidePreview()
                    }
                }
            }
            PState.POPUP -> {
                commitPopupSelection(p)
                p.consumed = true
                p.state = PState.NORMAL
                setPressed(p.keyIndex, false)
            }
            PState.GESTURE -> {
                finishGesture()
                p.consumed = true
                p.state = PState.NORMAL
            }
            else -> Unit
        }
    }

    private fun onPointerMove(p: Pointer, x: Float, y: Float, time: Long) {
        if (p.consumed) return
        p.lastX = x
        p.lastY = y
        val key = keys.getOrNull(p.keyIndex) ?: return
        when (p.state) {
            PState.NORMAL -> {
                val dx = x - p.downX
                val downKey = keys[p.downKeyIndex]
                // Space bar swipe -> cursor.
                if (downKey.type == KeyType.SPACE && config.spaceSwipe && abs(dx) > maxOf(touchSlop * 1.5f, commonKeyWidth * 0.35f)) {
                    handler.removeCallbacks(p.longPress)
                    p.state = PState.SPACE_SWIPE
                    p.anchorX = x
                    listener?.onCursorGesture(true)
                    return
                }
                // Backspace swipe left -> select words.
                if (downKey.type == KeyType.DELETE && config.backspaceSwipe && -dx > commonKeyWidth * 0.6f) {
                    handler.removeCallbacks(p.repeat)
                    p.state = PState.DELETE_SWIPE
                    updateDeleteSwipe(p, x)
                    return
                }
                // Slide right from "." -> "?" (no long press needed). Such keys never slide to
                // their neighbours: sliding back cancels the flick.
                val flickText = downKey.swipeRight
                if (flickText != null && p.keyIndex == p.downKeyIndex) {
                    val flick = dx > maxOf(touchSlop * 2f, commonKeyWidth * 0.35f) && abs(y - p.downY) < dx
                    if (flick != p.flicked) {
                        p.flicked = flick
                        if (flick) {
                            handler.removeCallbacks(p.longPress)
                            showPreviewFor(p.keyIndex, flickText)
                        } else {
                            showPreviewFor(p.keyIndex)
                        }
                    }
                    return
                }
                if (gestureTracking) addGesturePoint(x, y, time)
                val ki = keyAt(x, y)
                if (ki >= 0 && ki != p.keyIndex) {
                    if (!p.visited[ki]) {
                        p.visited[ki] = true
                        p.visitedCount++
                    }
                    val dist = hypot(x - p.downX, y - p.downY)
                    if (gestureTracking && gestureEligible(keys[p.downKeyIndex]) &&
                        (p.visitedCount >= 2 || dist > commonKeyWidth * 1.5f)
                    ) {
                        startGesture(p)
                        return
                    }
                    // Slide to another key (no gesture): the key under the finger at release wins.
                    if (keys[p.downKeyIndex].type == KeyType.CHARACTER && keys[ki].type == KeyType.CHARACTER) {
                        handler.removeCallbacks(p.longPress)
                        setPressed(p.keyIndex, false)
                        p.keyIndex = ki
                        p.tapX = x; p.tapY = y
                        setPressed(ki, true)
                        showPreviewFor(ki)
                        handler.postDelayed(p.longPress, longPressDelayFor(keys[ki]))
                    } else if (keys[p.downKeyIndex].type != KeyType.SHIFT && keys[p.downKeyIndex].type != KeyType.DELETE &&
                        keys[p.downKeyIndex].type != KeyType.SPACE && outsideDistance(p.keyIndex, x, y) > SLIDE_OFF_DP * density
                    ) {
                        // Slid off the key onto a functional one (or off a functional key): cancelled.
                        // A finger that only rolls over the edge still types the key it pressed.
                        handler.removeCallbacks(p.longPress)
                        setPressed(p.keyIndex, false)
                        overlay.hidePreview()
                        p.consumed = true
                    }
                } else if (ki == p.keyIndex && hypot(x - p.downX, y - p.downY) > commonKeyWidth) {
                    handler.removeCallbacks(p.longPress)
                }
            }
            PState.POPUP -> {
                // A press that stays put keeps the key's own character, even near a cell's edge.
                if (!p.popupMoved && hypot(x - p.popupX, y - p.popupY) < touchSlop) return
                p.popupMoved = true
                getLocations()
                val ox = x + locKeyboard[0] - locOverlay[0]
                val oy = y + locKeyboard[1] - locOverlay[1]
                val r = rects[p.keyIndex]
                overlay.updatePopupSelection(ox, oy, r.bottom + locKeyboard[1] - locOverlay[1] + r.height())
            }
            PState.SPACE_SWIPE -> {
                val step = maxOf(commonKeyWidth / 3f, 6f * density)
                val steps = ((x - p.anchorX) / step).toInt()
                if (steps != 0) {
                    p.anchorX += steps * step
                    listener?.onCursorMove(steps)
                }
            }
            PState.DELETE_SWIPE -> updateDeleteSwipe(p, x)
            PState.GESTURE -> {
                addGesturePoint(x, y, time)
                invalidate()
            }
            PState.REPEAT -> {
                if (key.type == KeyType.DELETE && config.backspaceSwipe && p.downX - x > commonKeyWidth * 0.6f && p.repeatCount <= 1) {
                    handler.removeCallbacks(p.repeat)
                    p.state = PState.DELETE_SWIPE
                    updateDeleteSwipe(p, x)
                }
            }
            PState.IDLE -> Unit
        }
    }

    private fun updateDeleteSwipe(p: Pointer, x: Float) {
        val dist = p.downX - x - commonKeyWidth * 0.6f
        val words = if (dist < 0) 0 else 1 + (dist / (commonKeyWidth * 0.8f)).toInt()
        if (words != p.swipeWords) {
            p.swipeWords = words
            listener?.onBackspaceSwipe(words)
        }
    }

    private fun onPointerUp(p: Pointer, x: Float, y: Float, time: Long) {
        handler.removeCallbacks(p.longPress)
        handler.removeCallbacks(p.repeat)
        val key = keys.getOrNull(p.keyIndex)
        when (p.state) {
            PState.NORMAL -> {
                if (key != null && !p.consumed) {
                    when (key.type) {
                        KeyType.SHIFT -> Unit
                        else -> fireKeyOrFlick(p, key)
                    }
                }
                if (key?.type == KeyType.SHIFT) listener?.onShiftUp()
                // Of an older finger: the preview shown is the one of the finger still down.
                if (!p.consumed) overlay.hidePreview()
            }
            PState.POPUP -> {
                if (!p.consumed) commitPopupSelection(p)
                overlay.hidePopup()
            }
            PState.SPACE_SWIPE -> listener?.onCursorGesture(false)
            PState.DELETE_SWIPE -> listener?.onBackspaceSwipeEnd()
            PState.GESTURE -> {
                addGesturePoint(x, y, time)
                finishGesture()
            }
            PState.REPEAT -> Unit
            PState.IDLE -> Unit
        }
        if (p.keyIndex >= 0) setPressed(p.keyIndex, false)
        gestureTracking = false
        p.state = PState.IDLE
        p.id = -1
    }

    private fun fireKeyOrFlick(p: Pointer, key: Key) {
        val flickText = key.swipeRight
        if (p.flicked && flickText != null) listener?.onCharacter(key, flickText, Float.NaN, Float.NaN) else fireKey(p, key)
    }

    private fun fireKey(p: Pointer, key: Key) {
        val l = listener ?: return
        when (key.type) {
            KeyType.CHARACTER -> {
                val upper = shiftState.isUpper && keyboard?.isAlphabetic == true
                l.onCharacter(key, if (upper) key.outputUpper else key.output, p.tapX, p.tapY)
            }
            KeyType.DELETE -> if (p.state != PState.REPEAT && p.repeatCount == 0) l.onDelete(false)
            KeyType.SHIFT, KeyType.SPACER -> Unit
            else -> l.onSpecialKey(key)
        }
    }

    /**
     * The configured delay applies to the keys whose long press opens a popup of characters (it
     * is centred on the key's own character, so even 0 ms types that character on release).
     * Keys whose long press triggers an action (space, comma → voice, shift…) keep a floor.
     */
    private fun longPressDelayFor(key: Key): Long {
        val popupKey = key.type == KeyType.CHARACTER && key.hintIcon == null && (key.popup.isNotEmpty() || key.popupUpper.isNotEmpty())
        return if (popupKey) config.longPressDelayMs else maxOf(config.longPressDelayMs, ACTION_LONG_PRESS_MIN_MS)
    }

    private fun onLongPressTimeout(p: Pointer) {
        if (p.state != PState.NORMAL || p.consumed) return
        val key = keys.getOrNull(p.keyIndex) ?: return
        val upper = shiftState.isUpper && keyboard?.isAlphabetic == true
        val items = if (upper) key.popupUpper else key.popup
        when {
            key.type == KeyType.SHIFT -> {
                listener?.onShiftLongPress()
                p.consumed = true
            }
            key.type == KeyType.CHARACTER && items.isNotEmpty() -> {
                getLocations()
                val r = rects[p.keyIndex]
                tmpRect.set(r)
                tmpRect.offset((locKeyboard[0] - locOverlay[0]).toFloat(), (locKeyboard[1] - locOverlay[1]).toFloat())
                // The key's own character first: centred and pre-selected (see showPopup).
                val own = if (upper) key.outputUpper else key.output
                overlay.showPopup(tmpRect, listOf(own) + items.filter { it != own }, pinRight = key.swipeRight)
                p.state = PState.POPUP
                p.popupMoved = false
                p.popupX = p.lastX
                p.popupY = p.lastY
                gestureTracking = false
                // A second tick when the popup opens, unless it opens almost with the key press.
                if (config.longPressDelayMs >= 100) listener?.onKeyDown(key)
            }
            else -> {
                if (listener?.onLongPress(key) == true) {
                    p.consumed = true
                    setPressed(p.keyIndex, false)
                    overlay.hidePreview()
                }
            }
        }
    }

    private fun commitPopupSelection(p: Pointer) {
        val key = keys.getOrNull(p.keyIndex) ?: return
        val idx = overlay.popupSelection
        val text = overlay.popupItem(idx)
        overlay.hidePopup()
        if (text == null) return
        // The key's own character (a plain tap with a short long-press delay): keep the touch
        // point so that autocorrection still knows where the finger landed.
        val upper = shiftState.isUpper && keyboard?.isAlphabetic == true
        val own = if (upper) key.outputUpper else key.output
        if (text == own) listener?.onCharacter(key, text, p.tapX, p.tapY) else listener?.onCharacter(key, text, Float.NaN, Float.NaN)
    }

    private fun onRepeat(p: Pointer) {
        if (p.state != PState.NORMAL && p.state != PState.REPEAT) return
        val now = SystemClock.uptimeMillis()
        if (p.state == PState.NORMAL) {
            p.state = PState.REPEAT
            p.repeatStart = now
        }
        p.repeatCount++
        val elapsed = now - p.repeatStart
        val l = listener ?: return
        if (elapsed > WORD_DELETE_AFTER_MS) {
            l.onDeleteWord()
            handler.postDelayed(p.repeat, WORD_REPEAT_MS)
        } else {
            l.onDelete(p.repeatCount > 1)
            val interval = (REPEAT_INTERVAL_MS - elapsed / 25).coerceAtLeast(REPEAT_MIN_INTERVAL_MS)
            handler.postDelayed(p.repeat, interval)
        }
        // Light haptic tick for each repeat.
        listener?.onKeyDown(keys[p.keyIndex])
    }

    private fun startGesture(p: Pointer) {
        handler.removeCallbacks(p.longPress)
        p.state = PState.GESTURE
        setPressed(p.keyIndex, false)
        overlay.hidePreview()
        trailFadeStart = 0
        trailVisible = config.gestureTrail
        invalidate()
    }

    private fun finishGesture() {
        gestureTracking = false
        val n = gestureCount
        if (n >= 2) {
            val pts = ArrayList<TouchPoint>(n)
            val ts = ArrayList<Long>(n)
            for (i in 0 until n) {
                pts += TouchPoint(gestureXs[i], gestureYs[i])
                ts += gestureTs[i]
            }
            listener?.onGesture(pts, ts)
        }
        trailFadeStart = SystemClock.uptimeMillis()
        if (trailVisible) postInvalidateOnAnimation()
    }

    private fun addGesturePoint(x: Float, y: Float, t: Long) {
        if (gestureCount > 0) {
            val lx = gestureXs[gestureCount - 1]
            val ly = gestureYs[gestureCount - 1]
            if (abs(x - lx) + abs(y - ly) < 2f * density) return
        }
        if (gestureCount >= MAX_GESTURE_POINTS) {
            // Downsample in place: keep every other point.
            var j = 0
            for (i in 0 until gestureCount step 2) {
                gestureXs[j] = gestureXs[i]; gestureYs[j] = gestureYs[i]; gestureTs[j] = gestureTs[i]
                j++
            }
            gestureCount = j
        }
        gestureXs[gestureCount] = x
        gestureYs[gestureCount] = y
        gestureTs[gestureCount] = t
        gestureCount++
    }

    private fun setPressed(ki: Int, value: Boolean) {
        if (ki < 0 || ki >= pressed.size || pressed[ki] == value) return
        pressed[ki] = value
        invalidate()
    }

    /** Key preview balloon for key [ki], showing [label] (default: the key's label). */
    private fun showPreviewFor(ki: Int, label: String? = null) {
        if (!config.popupPreview) return
        val key = keys[ki]
        if (key.type != KeyType.CHARACTER) return
        getLocations()
        tmpRect.set(rects[ki])
        tmpRect.offset((locKeyboard[0] - locOverlay[0]).toFloat(), (locKeyboard[1] - locOverlay[1]).toFloat())
        val upper = shiftState.isUpper && keyboard?.isAlphabetic == true
        overlay.showPreview(tmpRect, label ?: if (upper) key.labelUpper else key.label)
    }

    private fun getLocations() {
        getLocationInWindow(locKeyboard)
        overlay.getLocationInWindow(locOverlay)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelAllPointers()
    }

    private fun blend(a: Int, b: Int, f: Float): Int {
        val inv = 1f - f
        val ar = (a shr 16) and 0xFF; val ag = (a shr 8) and 0xFF; val ab = a and 0xFF
        val br = (b shr 16) and 0xFF; val bg = (b shr 8) and 0xFF; val bb = b and 0xFF
        return (0xFF shl 24) or ((ar * inv + br * f).toInt() shl 16) or ((ag * inv + bg * f).toInt() shl 8) or (ab * inv + bb * f).toInt()
    }

    companion object {
        /** Minimum long-press delay for keys whose long press is an action, not a popup. */
        private const val ACTION_LONG_PRESS_MIN_MS = 300L
        private const val MAX_POINTERS = 10
        private const val MAX_GESTURE_POINTS = 512
        private const val TRAIL_MS = 280L
        private const val REPEAT_START_MS = 400L
        private const val REPEAT_INTERVAL_MS = 60L
        private const val REPEAT_MIN_INTERVAL_MS = 25L
        private const val WORD_DELETE_AFTER_MS = 2000L
        private const val WORD_REPEAT_MS = 180L
        private const val SLIDE_OFF_DP = 10f
    }
}
