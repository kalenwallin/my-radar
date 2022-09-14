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

import joshuatee.wx.util.To
import joshuatee.wx.util.UtilityLog
import java.io.File

class NexradAnimation(
        val activity: VideoRecordActivity,
        val nexradState: NexradStatePane,
        private val nexradUI: NexradUI,
        val nexradArguments: NexradArguments
) {

    fun animateDownloadFiles(frameCount: Int): Array<Array<String>> {
        val animArray = Array(nexradState.numberOfPanes) { Array(frameCount) { "" } }
        nexradState.wxglRenders.forEachIndexed { z, wxglRender ->
            animArray[z] = WXGLDownload.getRadarFilesForAnimation(activity, frameCount, wxglRender.rid, wxglRender.product).toTypedArray()
            try {
                animArray[z].indices.forEach { r ->
                    val file = File(activity.filesDir, animArray[z][r])
                    // FIXME TODO method to gen filename here and in anim code
                    activity.deleteFile((z + 1).toString() + wxglRender.product + "nexrad_anim" + r.toString())
                    if (!file.renameTo(File(activity.filesDir, (z + 1).toString() + wxglRender.product + "nexrad_anim" + r.toString())))
                        UtilityLog.d("wx", "Problem moving to " + (z + 1).toString() + wxglRender.product + "nexrad_anim" + r.toString())
                }
            } catch (e: Exception) {
                UtilityLog.handleException(e)
            }
        }
        return animArray
    }

    fun progressUpdateMultiPane(vararg values: String) {
        if (To.int(values[1]) > 1) {
            nexradUI.setSubTitleMultiPane(values[0], values[1])
        } else {
            activity.toolbar.subtitle = "Problem downloading"
        }
    }
}
