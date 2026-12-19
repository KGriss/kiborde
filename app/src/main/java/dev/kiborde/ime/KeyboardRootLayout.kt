package dev.kiborde.ime

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.FrameLayout

/**
 * Root of the keyboard window. Its height is driven by [content] only; [overlay] (key previews,
 * popups) is then stretched over the whole area without influencing the measurement — a plain
 * FrameLayout would let the MATCH_PARENT overlay grow the IME window to the full screen.
 */
@SuppressLint("ViewConstructor")
class KeyboardRootLayout(context: Context, private val content: View, private val overlay: View) : FrameLayout(context) {

    init {
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val innerWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        content.measure(
            MeasureSpec.makeMeasureSpec(innerWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val height = content.measuredHeight + paddingTop + paddingBottom
        overlay.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        content.layout(paddingLeft, paddingTop, paddingLeft + content.measuredWidth, paddingTop + content.measuredHeight)
        overlay.layout(0, 0, overlay.measuredWidth, overlay.measuredHeight)
    }
}
