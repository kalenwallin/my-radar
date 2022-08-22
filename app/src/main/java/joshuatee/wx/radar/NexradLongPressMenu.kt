/*

    Copyright 2013, 2014, 2015, 2016, 2017, 2018, 2019, 2020, 2021, 2022  joshua.tee@gmail.com

    This file is part of wX.

    wX is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    wX is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with wX.  If not, see <http://www.gnu.org/licenses/>.

*/

package joshuatee.wx.radar

import android.app.Activity
import joshuatee.wx.ui.ObjectDialogue
import joshuatee.wx.ui.UtilityUI
import joshuatee.wx.util.UtilityLog

class NexradLongPressMenu(
        val activity: Activity,
        val nexradState: NexradState,
        nexradArguments: NexradArguments,
        longPressRadarSiteSwitch: (String) -> Unit
) {

    private val radarLongPressItems = mutableListOf<String>()
    private var longPressDialogue = ObjectDialogue(activity, radarLongPressItems)

    init {
        longPressDialogue.connectCancel { dialog, _ ->
            dialog.dismiss()
            UtilityUI.immersiveMode(activity)
        }
        longPressDialogue.connect { dialog, itemIndex ->
            val item = radarLongPressItems[itemIndex]
            UtilityRadarUI.doLongPressAction(
                    item,
                    activity,
                    nexradState.surface,
                    nexradState.render,
                    longPressRadarSiteSwitch
            )
            dialog.dismiss()
        }
    }

    val changeListener = object : WXGLSurfaceView.OnProgressChangeListener {
        override fun onProgressChanged(progress: Int, idx: Int, idxInt: Int) {
            if (progress != 50000) {
                if (nexradState.numberOfPanes > 1) {
                    nexradState.curRadar = idxInt
                }
                if (nexradState.isHomeScreen) {
                    nexradState.curRadar = idx
                }
                UtilityRadarUI.setupContextMenu(
                        radarLongPressItems,
                        nexradArguments.locXCurrent,
                        nexradArguments.locYCurrent,
                        activity,
                        nexradState.surface,
                        nexradState.render,
                        longPressDialogue
                )
            } else {
                nexradState.wxglTextObjects.forEach {
                    it.addLabels()
                }
            }
        }
    }
}
