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

internal object UtilityNotificationMcd {

    fun locationNeedsMcd() = (0 until Location.numLocations).any { Location.locations.getOrNull(it)?.notificationMcd ?: false }

    fun getMcd(context: Context): String {
        var notificationUrls = ""
//        val inBlackout = UtilityNotificationUtils.checkBlackOut()
        val locationNeedsMcd = locationNeedsMcd()
        if (NotificationPreferences.alertSpcMcdNotification || UIPreferences.checkspc || locationNeedsMcd) {
            try {
                val mcdData = ObjectPolygonWatch.polygonDataByType[PolygonType.MCD]!!.getImmediate(context)
                mcdData.numberList.forEachIndexed { index, mcdNumber ->
                    if (NotificationPreferences.alertSpcMcdNotification) {
                        notificationUrls += sendMcdNotification(context, "CONUS", mcdNumber, mcdData.htmlList[index].replace("<.*?>".toRegex(), " "))

//                        val noMain = "SPC MCD #$mcdNumber"
//                        val mcdPreModified = mcdData.htmlList[index].replace("<.*?>".toRegex(), " ")
//                        val polygonType = PolygonType.MCD
//                        val objectPendingIntents = ObjectPendingIntents(
//                                context,
//                                SpcMcdWatchShowActivity::class.java,
//                                SpcMcdWatchShowActivity.NUMBER,
//                                arrayOf(mcdNumber, polygonType.toString()),
//                                arrayOf(mcdNumber, polygonType.toString(), "sound")
//                        )
//                        val cancelStr = "usspcmcd$mcdNumber"
//                        if (!(NotificationPreferences.alertOnlyOnce && UtilityNotificationUtils.checkToken(context, cancelStr))) {
//                            val sound = NotificationPreferences.alertNotificationSoundSpcmcd && !inBlackout
//                            val notificationObj = ObjectNotification(
//                                    context,
//                                    sound,
//                                    noMain,
//                                    mcdPreModified,
//                                    objectPendingIntents.resultPendingIntent,
//                                    GlobalVariables.ICON_MCD,
//                                    mcdPreModified,
//                                    NotificationCompat.PRIORITY_HIGH,
//                                    Color.YELLOW,
//                                    GlobalVariables.ICON_ACTION,
//                                    objectPendingIntents.resultPendingIntent2,
//                                    context.resources.getString(R.string.read_aloud)
//                            )
//                            val notification = UtilityNotification.createNotificationBigTextWithAction(notificationObj)
//                            notificationObj.sendNotification(context, cancelStr, 1, notification)
//                        }
//                        notificationUrls += cancelStr + NotificationPreferences.notificationStrSep
                    }
                } // end while find
            } catch (e: Exception) {
                UtilityLog.handleException(e)
            }
        }
        return notificationUrls
    }

    fun sendMcdLocationNotifications(context: Context): String {
        val textMcd = ObjectPolygonWatch.polygonDataByType[PolygonType.MCD]!!.latLonList.value
        val textMcdNoList = ObjectPolygonWatch.polygonDataByType[PolygonType.MCD]!!.numberList.value
        var notifUrls = ""
        val items = RegExp.colon.split(textMcd)
        val mcdNumbers = RegExp.colon.split(textMcdNoList)
        items.indices.forEach { z ->
            val latLons = LatLon.parseStringToLatLons(items[z], -1.0, false)
            if (latLons.isNotEmpty()) {
                val polygonFrame = ExternalPolygon.Builder()
                latLons.forEach { latLon -> polygonFrame.addVertex(ExternalPoint(latLon)) }
                val polygonShape = polygonFrame.build()
                for (n in 1..Location.numLocations) {
                    val locNum = n.toString()
                    if (Location.locations[n - 1].notificationMcd) {
                        // if location is watching for MCDs pull ib lat/lon and iterate over polygons
                        // call secondary method to send notif if required
                        if (polygonShape.contains(Location.getLatLon(n - 1).asPoint())) {
                            notifUrls += sendMcdNotification(context, locNum, mcdNumbers.safeGet(z))
                        }
                    }
                }
            }
        }
        return notifUrls
    }

    private fun sendMcdNotification(context: Context, locNum: String, mdNo: String, bodyText: String = ""): String {
        val locationIndex = (locNum.toIntOrNull() ?: 0) - 1
//        val locLabel = Utility.readPref(context, "LOC" + locNum + "_LABEL", "")
//        val requestID = ObjectDateTime.currentTimeMillis().toInt()
        val inBlackout = UtilityNotificationUtils.checkBlackOut()
//        val locLabelStr = "($locLabel) "
        val locationLabel = if (locNum == "CONUS") {
            "(CONUS) "
        } else {
            "(" + Location.getName(locationIndex) + ") "
        }
        val iconAlert = if (locNum == "CONUS") {
            GlobalVariables.ICON_MCD
        } else {
            GlobalVariables.ICON_ALERT
        }

        val text = if (bodyText == "") {
            UtilityDownload.getTextProduct(context, "SPCMCD$mdNo").replace("<.*?>".toRegex(), " ")
        } else {
            bodyText
        }

//        val text = UtilityDownload.getTextProduct(context, "SPCMCD$mdNo").replace("<.*?>".toRegex(), " ")
        val label = "$locationLabel SPC MCD #$mdNo"
//        val resultIntent = Intent(context, SpcMcdWatchShowActivity::class.java)
//        val resultIntent2 = Intent(context, SpcMcdWatchShowActivity::class.java)
        val polygonType = PolygonType.MCD

        val objectPendingIntents = ObjectPendingIntents(
                context,
                SpcMcdWatchShowActivity::class.java,
                SpcMcdWatchShowActivity.NUMBER,
                arrayOf(mdNo, polygonType.toString()),
                arrayOf(mdNo, polygonType.toString(), "sound")
        )

//        resultIntent.putExtra(SpcMcdWatchShowActivity.NUMBER, arrayOf(mdNo, polygonType.toString()))
//        resultIntent2.putExtra(SpcMcdWatchShowActivity.NUMBER, arrayOf(mdNo, polygonType.toString(), "sound"))
//        val stackBuilder = TaskStackBuilder.create(context)
//        stackBuilder.addParentStack(SpcMcdWatchShowActivity::class.java)
//        stackBuilder.addNextIntent(resultIntent)
//        val resultPendingIntent = stackBuilder.getPendingIntent(requestID, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
//        val resultPendingIntent2 = PendingIntent.getActivity(context, requestID + 1, resultIntent2, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val cancelString = "spcmcdloc$mdNo$locNum"
        if (!(NotificationPreferences.alertOnlyOnce && UtilityNotificationUtils.checkToken(context, cancelString))) {
//            val sound = Location.locations[locNumInt].sound && !inBlackout
            val sound = if (locNum == "CONUS") {
                NotificationPreferences.alertNotificationSoundSpcmcd && !inBlackout
            } else {
                Location.locations[locationIndex].sound && !inBlackout
            }
            val objectNotification = ObjectNotification(
                    context,
                    sound,
                    label,
                    text,
                    objectPendingIntents.resultPendingIntent,
                    iconAlert,
                    text,
                    NotificationCompat.PRIORITY_HIGH,
                    Color.YELLOW,
                    GlobalVariables.ICON_ACTION,
                    objectPendingIntents.resultPendingIntent2,
                    context.resources.getString(R.string.read_aloud)
            )
            val notification = UtilityNotification.createNotificationBigTextWithAction(objectNotification)
            objectNotification.sendNotification(context, cancelString, 1, notification)
        }
        return cancelString + NotificationPreferences.notificationStrSep
    }
}
