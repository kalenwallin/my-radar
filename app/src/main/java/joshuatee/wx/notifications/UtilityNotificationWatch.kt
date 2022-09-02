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
import joshuatee.wx.R
import joshuatee.wx.common.GlobalVariables
import joshuatee.wx.objects.ObjectPolygonWatch
import joshuatee.wx.objects.PolygonType
import joshuatee.wx.settings.NotificationPreferences
import joshuatee.wx.settings.UIPreferences
import joshuatee.wx.spc.SpcMcdWatchShowActivity
import joshuatee.wx.util.UtilityLog

internal object UtilityNotificationWatch {

    fun getWatch(context: Context): String {
        var notificationUrls = ""
        val inBlackout = UtilityNotificationUtils.checkBlackOut()
        if (NotificationPreferences.alertSpcWatchNotification || UIPreferences.checkspc) {
            try {
                val watchData = ObjectPolygonWatch.polygonDataByType[PolygonType.WATCH]!!.getImmediate(context)
                watchData.numberList.forEachIndexed { index, watchNumber ->
                    if (NotificationPreferences.alertSpcWatchNotification) {
                        val noMain = "(CONUS) SPC Watch #$watchNumber"
                        val mcdPreModified = watchData.htmlList[index].replace("<.*?>".toRegex(), " ")
                        val polygonType = PolygonType.WATCH
                        val objectPendingIntents = ObjectPendingIntents(
                                context,
                                SpcMcdWatchShowActivity::class.java,
                                SpcMcdWatchShowActivity.NUMBER,
                                arrayOf(watchNumber, "", polygonType.toString()),
                                arrayOf(watchNumber, "sound", polygonType.toString())
                        )
                        val cancelStr = "usspcwat$watchNumber"
                        if (!(NotificationPreferences.alertOnlyOnce && UtilityNotificationUtils.checkToken(context, cancelStr))) {
                            val sound = NotificationPreferences.alertNotificationSoundSpcwat && !inBlackout
                            val notificationObj = ObjectNotification(
                                    context,
                                    sound,
                                    noMain,
                                    mcdPreModified,
                                    objectPendingIntents.resultPendingIntent,
                                    GlobalVariables.ICON_ALERT_2,
                                    mcdPreModified,
                                    NotificationCompat.PRIORITY_HIGH,
                                    Color.YELLOW,
                                    GlobalVariables.ICON_ACTION,
                                    objectPendingIntents.resultPendingIntent2,
                                    context.resources.getString(R.string.read_aloud)
                            )
                            val notification = UtilityNotification.createNotificationBigTextWithAction(notificationObj)
                            notificationObj.sendNotification(context, cancelStr, 1, notification)
                        }
                        notificationUrls += cancelStr + NotificationPreferences.notificationStrSep
                    }
                } // end forEach
            } catch (e: Exception) {
                UtilityLog.handleException(e)
            }
        }
        return notificationUrls
    }
}
