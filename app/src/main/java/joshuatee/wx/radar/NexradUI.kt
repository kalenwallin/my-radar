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

import android.graphics.Color
import joshuatee.wx.objects.ObjectDateTime
import joshuatee.wx.settings.RadarPreferences
import joshuatee.wx.util.UtilityLog
import java.io.File

class NexradUI(val activity: VideoRecordActivity, val nexradState: NexradStatePane) {

    fun setTitleWithWarningCounts() {
        if (RadarPreferences.warnings) {
            activity.title = nexradState.product + " " + WXGLPolygonWarnings.getCountString()
        }
    }

    fun setSubTitle() {
        val items = WXGLNexrad.getRadarInfo(activity,"").split(" ")
        if (items.size > 3) {
            activity.toolbar.subtitle = items[3]
            if (ObjectDateTime.isRadarTimeOld(items[3]))
                activity.toolbar.setSubtitleTextColor(Color.RED)
            else
                activity.toolbar.setSubtitleTextColor(Color.LTGRAY)
        } else {
            activity.toolbar.subtitle = ""
        }
    }

    //
    // multipane
    //
    fun setToolbarTitle(updateWithWarnings: Boolean = false) {
        activity.title = nexradState.setToolbarTitleMultipane(updateWithWarnings)
    }

    fun setTitleWithWarningCountsMultiPane() {
        setToolbarTitle(RadarPreferences.warnings)
    }
    //
    // multipane end
    //

    // used by animation
    fun progressUpdate(vararg values: String) {
        if ((values[1].toIntOrNull() ?: 0) > 1) {
            val list = WXGLNexrad.getRadarInfo(activity, "").split(" ")
            if (list.size > 3)
                activity.toolbar.subtitle = list[3] + " (" + values[0] + "/" + values[1] + ")"
            else
                activity.toolbar.subtitle = ""
        } else {
            activity.toolbar.subtitle = "Problem downloading"
        }
    }

    // TODO FIXME move out
    fun animateDownloadFiles(frameCount: Int): List<String> {
        val animArray = WXGLDownload.getRadarFilesForAnimation(activity, frameCount, nexradState.radarSite, nexradState.product)
        try {
            animArray.indices.forEach {
                val file = File(activity.filesDir, animArray[it])
                activity.deleteFile("nexrad_anim$it")
                if (!file.renameTo(File(activity.filesDir, "nexrad_anim$it")))
                    UtilityLog.d("wx", "Problem moving to nexrad_anim$it")
            }
        } catch (e: Exception) {
            UtilityLog.handleException(e)
        }
        return animArray
    }

    //
    // multipane
    //
    fun animateDownloadFilesMultiPane(frameCount: Int): Array<Array<String>> {
        val animArray = Array(nexradState.numberOfPanes) { Array(frameCount) { "" } }
        nexradState.wxglRenders.forEachIndexed { z, wxglRender ->
            animArray[z] = WXGLDownload.getRadarFilesForAnimation(activity, frameCount, wxglRender.rid, wxglRender.product).toTypedArray()
            try {
                animArray[z].indices.forEach { r ->
                    val file = File(activity.filesDir, animArray[z][r])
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
}
