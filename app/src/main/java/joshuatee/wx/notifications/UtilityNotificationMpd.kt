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

package joshuatee.wx.notifications

import android.content.Context
import android.graphics.Color
import androidx.core.app.NotificationCompat
import joshuatee.wx.Extensions.safeGet
import joshuatee.wx.R
import joshuatee.wx.common.GlobalVariables
import joshuatee.wx.common.RegExp
import joshuatee.wx.external.ExternalPoint
import joshuatee.wx.external.ExternalPolygon
import joshuatee.wx.objects.LatLon
import joshuatee.wx.objects.ObjectPolygonWatch
import joshuatee.wx.objects.PolygonType
import joshuatee.wx.settings.Location
import joshuatee.wx.settings.NotificationPreferences
import joshuatee.wx.settings.UIPreferences
import joshuatee.wx.spc.SpcMcdWatchShowActivity
import joshuatee.wx.util.UtilityDownload
import joshuatee.wx.util.UtilityLog

internal object UtilityNotificationMpd {

    fun locationNeedsMpd() = (0 until Location.numLocations).any { Location.locations.getOrNull(it)?.notificationWpcMpd ?: false }

    fun getMpd(context: Context): String {
        var notificationUrls = ""
//        val inBlackout = UtilityNotificationUtils.checkBlackOut()
        val locationNeedsWpcMpd = locationNeedsMpd()
        if (NotificationPreferences.alertWpcMpdNotification || UIPreferences.checkwpc || locationNeedsWpcMpd) {
            try {
                val mpdData = ObjectPolygonWatch.polygonDataByType[PolygonType.MPD]!!.getImmediate(context)
                mpdData.numberList.forEachIndexed { _, mpdNumber ->
                    if (NotificationPreferences.alertWpcMpdNotification) {

                        notificationUrls += sendMpdNotification(context, "CONUS", mpdNumber)

//                        val noMain = "WPC MPD #$mpdNumber"
//                        val mcdPreModified = mpdData.htmlList[index].replace("<.*?>".toRegex(), " ")
//                        val polygonType = PolygonType.MPD
//                        val objectPendingIntents = ObjectPendingIntents(
//                                context,
//                                SpcMcdWatchShowActivity::class.java,
//                                SpcMcdWatchShowActivity.NUMBER,
//                                arrayOf(mpdNumber, polygonType.toString()),
//                                arrayOf(mpdNumber, polygonType.toString(), "sound")
//                        )
//                        val cancelStr = "uswpcmpd$mpdNumber"
//                        if (!(NotificationPreferences.alertOnlyOnce && UtilityNotificationUtils.checkToken(context, cancelStr))) {
//                            val sound = NotificationPreferences.alertNotificationSoundWpcmpd && !inBlackout
//                            val notificationObj = ObjectNotification(
//                                    context,
//                                    sound,
//                                    noMain,
//                                    mcdPreModified,
//                                    objectPendingIntents.resultPendingIntent,
//                                    GlobalVariables.ICON_MPD,
//                                    mcdPreModified,
//                                    NotificationCompat.PRIORITY_HIGH,
//                                    Color.GREEN,
//                                    GlobalVariables.ICON_ACTION,
//                                    objectPendingIntents.resultPendingIntent2,
//                                    context.resources.getString(R.string.read_aloud)
//                            )
//                            val notification = UtilityNotification.createNotificationBigTextWithAction(notificationObj)
//                            notificationObj.sendNotification(context, cancelStr, 1, notification)
//                        }
//                        notificationUrls += cancelStr + NotificationPreferences.notificationStrSep
                    }
                } // end forEach
            } catch (e: Exception) {
                UtilityLog.handleException(e)
            }
        }
        return notificationUrls
    }

    fun sendMpdLocationNotifications(context: Context): String {
        val textMcd = ObjectPolygonWatch.polygonDataByType[PolygonType.MPD]!!.latLonList.value
        val textMcdNoList = ObjectPolygonWatch.polygonDataByType[PolygonType.MPD]!!.numberList.value
        var notificationUrls = ""
        val items = RegExp.colon.split(textMcd)
        val mpdNumbers = RegExp.colon.split(textMcdNoList)
        items.indices.forEach { z ->
            val latLons = LatLon.parseStringToLatLons(items[z], -1.0, false)
            if (latLons.isNotEmpty()) {
                val poly2 = ExternalPolygon.Builder()
                latLons.forEach {
                    latLon -> poly2.addVertex(ExternalPoint(latLon))
                }
                val polygon2 = poly2.build()
                (1..Location.numLocations).forEach { n ->
                    val locNum = n.toString()
                    if (Location.locations[n - 1].notificationWpcMpd) {
                        // if location is watching for MCDs pull ib lat/lon and iterate over polygons
                        // call secondary method to send notification if required
                        val contains = polygon2.contains(Location.getLatLon(n - 1).asPoint())
                        if (contains) {
                            notificationUrls += sendMpdNotification(context, locNum, mpdNumbers.safeGet(z))
                        }
                    }
                }
            }
        }
        return notificationUrls
    }

    private fun sendMpdNotification(context: Context, locNum: String, mdNo: String): String {
        val locNumInt = (locNum.toIntOrNull() ?: 0) - 1
        val inBlackout = UtilityNotificationUtils.checkBlackOut()
//        val locLabelStr = "(" + Location.getName(locNumInt) + ") "
        val locLabelStr = if (locNum == "CONUS") {
            "(CONUS) "
        } else {
            "(" + Location.getName(locNumInt) + ") "
        }
        val iconAlert = if (locNum == "CONUS") {
            GlobalVariables.ICON_MPD
        } else {
            GlobalVariables.ICON_ALERT
        }
        val mcdPre = UtilityDownload.getTextProduct(context, "WPCMPD$mdNo").replace("<.*?>".toRegex(), " ")
        val noMain = "$locLabelStr WPC MPD #$mdNo"
        val polygonType = PolygonType.MPD
        val objectPendingIntents = ObjectPendingIntents(
                context,
                SpcMcdWatchShowActivity::class.java,
                SpcMcdWatchShowActivity.NUMBER,
                arrayOf(mdNo, "", polygonType.toString()),
                arrayOf(mdNo, "sound", polygonType.toString())
        )
        val cancelStr = "wpcmpdloc$mdNo$locNum"
        if (!(NotificationPreferences.alertOnlyOnce && UtilityNotificationUtils.checkToken(context, cancelStr))) {
//            var sound = Location.locations[locNumInt].sound && !inBlackout
            val sound = if (locNum == "CONUS") {
                NotificationPreferences.alertNotificationSoundWpcmpd && !inBlackout
            } else {
                Location.locations[locNumInt].sound && !inBlackout
            }
            val objectNotification = ObjectNotification(
                    context,
                    sound,
                    noMain,
                    mcdPre,
                    objectPendingIntents.resultPendingIntent,
                    iconAlert,
                    mcdPre,
                    NotificationCompat.PRIORITY_HIGH, // was Notification.PRIORITY_DEFAULT
                    Color.YELLOW,
                    GlobalVariables.ICON_ACTION,
                    objectPendingIntents.resultPendingIntent2,
                    context.resources.getString(R.string.read_aloud)
            )
            val notification = UtilityNotification.createNotificationBigTextWithAction(objectNotification)
            objectNotification.sendNotification(context, cancelStr, 1, notification)
        }
        return cancelStr + NotificationPreferences.notificationStrSep
    }
}
