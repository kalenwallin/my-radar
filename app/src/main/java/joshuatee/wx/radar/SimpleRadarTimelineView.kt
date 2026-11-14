/*

    This file is part of wX.

    wX is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    wX is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with wX.  If not, see <http://www.gnu.org/licenses/>.

 */

package joshuatee.wx.radar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.os.Bundle
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.SeekBar
import joshuatee.wx.R
import kotlin.math.abs

//
// Timeline and slider for the simple radar loop: a solid track for the past hour, a dashed one
// for the forecast, a small tick for every frame, a larger tick at the newest scan and a dot at
// the frame being shown. Touching or dragging it picks the nearest frame.
//
class SimpleRadarTimelineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        // also used for the status text on forecast frames
        val FORECAST_COLOR = Color.rgb(179, 157, 219)
    }

    // called when a touch starts, then with each frame the finger moves to
    var onScrubStart: (() -> Unit)? = null
    var onScrub: ((index: Int) -> Unit)? = null

    // frame times, oldest first; frames after latestIndex are forecasts
    private var times = listOf<Long>()
    private var latestIndex = 0
    private var current = 0

    private val pastPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(110, 255, 255, 255)
        strokeWidth = dp(4.0f)
        strokeCap = Paint.Cap.ROUND
    }
    private val futurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = FORECAST_COLOR
        alpha = 170
        strokeWidth = dp(4.0f)
        pathEffect = DashPathEffect(floatArrayOf(dp(6.0f), dp(4.0f)), 0.0f)
    }
    private val frameTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = dp(1.5f)
    }
    private val latestTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = dp(2.0f)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12.0f, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
    }
    private val pastLabel = context.getString(R.string.simple_radar_timeline_past)
    private val futureLabel = context.getString(R.string.simple_radar_timeline_future)
    private val radius = dp(7.0f)

    init {
        isFocusable = true
        contentDescription = context.getString(R.string.simple_radar_timeline_description)
    }

    fun setFrames(frameTimes: List<Long>, latest: Int) {
        times = frameTimes
        latestIndex = latest.coerceIn(0, (frameTimes.size - 1).coerceAtLeast(0))
        current = current.coerceIn(0, (frameTimes.size - 1).coerceAtLeast(0))
        invalidate()
    }

    fun setCurrent(index: Int) {
        current = index
        invalidate()
    }

    private val hasForecast get() = times.size > latestIndex + 1

    private val left get() = radius
    private val right get() = width - radius

    private fun xOf(index: Int): Float {
        val start = times.first()
        val end = times.last()
        if (end <= start) {
            return left
        }
        return left + (right - left) * ((times[index] - start).toFloat() / (end - start)).coerceIn(0.0f, 1.0f)
    }

    // the frame drawn closest to x
    private fun indexAt(x: Float): Int = times.indices.minByOrNull { abs(xOf(it) - x) } ?: 0

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || times.size < 2) {
            return
        }
        val trackY = radius + dp(1.0f)
        val latestX = xOf(latestIndex)
        canvas.drawLine(left, trackY, latestX, trackY, pastPaint)
        if (hasForecast) {
            canvas.drawLine(latestX, trackY, right, trackY, futurePaint)
        }
        // one small tick per frame: the steps the slider moves in
        for (index in times.indices) {
            val x = xOf(index)
            frameTickPaint.color = if (index > latestIndex) FORECAST_COLOR else Color.argb(170, 255, 255, 255)
            canvas.drawLine(x, trackY - dp(4.0f), x, trackY + dp(4.0f), frameTickPaint)
        }
        canvas.drawLine(latestX, trackY - radius, latestX, trackY + radius, latestTickPaint)
        dotPaint.color = if (current > latestIndex) FORECAST_COLOR else Color.WHITE
        canvas.drawCircle(xOf(current.coerceIn(0, times.size - 1)), trackY, if (isPressed) radius * 1.3f else radius, dotPaint)
        val labelY = trackY + radius + dp(4.0f) - labelPaint.ascent()
        labelPaint.color = Color.argb(200, 255, 255, 255)
        canvas.drawText(pastLabel, (left + latestX) / 2.0f, labelY, labelPaint)
        if (hasForecast) {
            labelPaint.color = FORECAST_COLOR
            canvas.drawText(futureLabel, (latestX + right) / 2.0f, labelY, labelPaint)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = radius * 2 + dp(5.0f) + labelPaint.descent() - labelPaint.ascent()
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            resolveSize(height.toInt() + 1, heightMeasureSpec)
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (times.size < 2 || !isEnabled) {
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // keep the drag from turning into a scroll or a map pan
                parent?.requestDisallowInterceptTouchEvent(true)
                isPressed = true
                onScrubStart?.invoke()
                scrubTo(indexAt(event.x), force = true)
            }

            MotionEvent.ACTION_MOVE -> scrubTo(indexAt(event.x), force = false)

            MotionEvent.ACTION_UP -> {
                isPressed = false
                performClick()
            }

            MotionEvent.ACTION_CANCEL -> isPressed = false
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun scrubTo(index: Int, force: Boolean) {
        if (index != current || force) {
            current = index
            invalidate()
            onScrub?.invoke(index)
        }
    }

    //
    // Accessibility: behaves like a slider (swipe up/down with TalkBack moves a frame)
    //

    override fun getAccessibilityClassName(): CharSequence = SeekBar::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (times.size >= 2) {
            info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
                0.0f,
                (times.size - 1).toFloat(),
                current.toFloat()
            )
            if (current > 0) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            }
            if (current < times.size - 1) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            }
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val step = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> 1
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -1
            else -> return super.performAccessibilityAction(action, arguments)
        }
        val target = (current + step).coerceIn(0, times.size - 1)
        if (target != current) {
            onScrubStart?.invoke()
            scrubTo(target, force = false)
        }
        return true
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
