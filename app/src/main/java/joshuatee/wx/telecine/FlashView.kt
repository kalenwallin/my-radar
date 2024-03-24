/*

Changes were made to this file for inclusion in the wX program.

joshua.tee@gmail.com

 */

package joshuatee.wx.telecine

import android.content.Context
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import joshuatee.wx.R

internal class FlashView1 private constructor(context: Context, private val listener: Listener) : FrameLayout(context) {

    init {
        inflate(context, R.layout.telecine_flash_view, this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animate().alpha(1.0f).setDuration(200).withEndAction { listener.onFlashComplete() }.interpolator = DecelerateInterpolator()
    }

    internal interface Listener {
        /** Called when flash animation has completed.  */
        fun onFlashComplete()
    }
}
