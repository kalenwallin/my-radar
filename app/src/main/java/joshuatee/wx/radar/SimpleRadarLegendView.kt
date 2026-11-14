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
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import joshuatee.wx.radarcolorpalettes.ColorPalette

//
// Horizontal color bar for the simple radar screen. It samples the active
// reflectivity palette (product code 94, the same colors the map uses) from
// MIN_DBZ to MAX_DBZ so the key always matches what is drawn on the radar.
//
class SimpleRadarLegendView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        // Labels under the bar are weighted to these ranges (see activity_simple_radar.xml):
        // light 5-30, moderate 30-45, heavy 45-55, severe 55-70
        const val MIN_DBZ = 5.0f
        const val MODERATE_DBZ = 30.0f
        const val MAX_DBZ = 70.0f
        private const val REFLECTIVITY_PALETTE = 94
    }

    private val paint = Paint()
    private val clipPath = Path()
    private val rect = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val radius = h / 2.0f
        rect.set(0.0f, 0.0f, w.toFloat(), h.toFloat())
        clipPath.reset()
        clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0) {
            return
        }
        canvas.save()
        canvas.clipPath(clipPath)
        val palette = ColorPalette.colorMap[REFLECTIVITY_PALETTE]
        for (x in 0 until width) {
            val dbz = MIN_DBZ + (MAX_DBZ - MIN_DBZ) * x / width
            // palette 94 index: 0.5 dBZ steps starting at -32 dBZ
            val index = ((dbz + 32.0f) * 2.0f).toInt().coerceIn(0, 255)
            paint.color = if (palette != null) {
                Color.rgb(
                    palette.redValues.get(index).toInt() and 0xFF,
                    palette.greenValues.get(index).toInt() and 0xFF,
                    palette.blueValues.get(index).toInt() and 0xFF
                )
            } else {
                Color.GRAY
            }
            canvas.drawRect(x.toFloat(), 0.0f, x + 1.0f, height.toFloat(), paint)
        }
        canvas.restore()
    }
}
