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

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TaskStackBuilder
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.app.NotificationCompat
import joshuatee.wx.activitiesmisc.HourlyActivity
import joshuatee.wx.activitiesmisc.TextScreenActivity
import joshuatee.wx.radar.WXGLRadarActivity
import joshuatee.wx.canada.CanadaHourlyActivity
import joshuatee.wx.canada.UtilityCanada
import joshuatee.wx.settings.Location
import joshuatee.wx.util.*
import joshuatee.wx.*
import joshuatee.wx.Extensions.*
import androidx.core.app.NotificationManagerCompat
import joshuatee.wx.common.GlobalVariables
import joshuatee.wx.common.RegExp
import joshuatee.wx.objects.ObjectDateTime
import joshuatee.wx.settings.NotificationPreferences

object UtilityNotificationLocal {

    // FIXME lots of variable naming improvement opportunities

    //
    // notifications - location based alerts and location radar
    //
    internal fun send(context: Context, locNum: String, y: Int): String {
        val locNumInt = (locNum.toIntOrNull() ?: 1) - 1
        var notifUrls = ""
        val oldNotifStr = Utility.readPref(context, "NOTIF_STR", "")
        val noSummary = ""
        val inBlackout = UtilityNotificationUtils.checkBlackOut()
        val tornadoWarningString = "Tornado Warning"
        if (Location.locations.size > locNumInt && Location.locations[locNumInt].notification) {
            var locLabelStr = "(" + Location.getName(locNumInt) + ") "
            var alertPresent = false
            if (Location.isUS(locNumInt)) {
                val oldnotifUrls = notifUrls
                notifUrls += UtilityUS.checkForNotifications(context, locNumInt, inBlackout, tornadoWarningString)
                if (oldnotifUrls != notifUrls) {
                    alertPresent = true
                }
            } else {
                val html = UtilityCanada.getLocationHtml(Location.getLatLon(locNumInt))
                val hazArr = UtilityCanada.getHazards(html)
                val hazSum = Utility.fromHtml(hazArr[0])
                val hazUrls = hazArr[1]
                val noMain = locLabelStr + hazSum
                if (hazSum != "" && !hazSum.contains("No watches or warnings in effect")) {
                    alertPresent = true
                    val objectPendingIntents = ObjectPendingIntents(
                            context, TextScreenActivity::class.java, TextScreenActivity.URL,
                            arrayOf(hazUrls, hazSum),
                            arrayOf(hazUrls, hazSum, "sound")
                    )
                    val cancelStr = Location.getY(locNumInt) + hazUrls.parse("(</h2> <p>.*?</strong> </p>)").replace(",".toRegex(), "").replace(" ".toRegex(), "")
                    if (!(NotificationPreferences.alertOnlyOnce && UtilityNotificationUtils.checkToken(context, cancelStr))) {
                        val sound = Location.locations[locNumInt].sound && !inBlackout || Location.locations[locNumInt].sound && NotificationPreferences.alertBlackoutTornado
                        val notifObj = ObjectNotification(
                                context,
                                sound,
                                noMain,
                                Utility.fromHtml(hazUrls),
                                objectPendingIntents.resultPendingIntent,
                                GlobalVariables.ICON_ALERT,
                                noSummary,
                                NotificationCompat.PRIORITY_HIGH,
                                Color.BLUE,
                                GlobalVariables.ICON_ACTION,
                                objectPendingIntents.resultPendingIntent2,
                                context.resources.getString(R.string.read_aloud)
                        )
                        val notification = UtilityNotification.createNotificationBigTextWithAction(notifObj)
                        notifObj.sendNotification(context, cancelStr, 1, notification)
                    }
                    notifUrls += cancelStr + NotificationPreferences.notificationStrSep
                }
            }
            if (alertPresent && Location.locations[locNumInt].notificationRadar) {
                val url2: String
                var nws1StateCurrent = ""
                if (Location.isUS(locNumInt)) {
                    val nwsLocation = Utility.getWfoSiteName(Location.locations[locNumInt].wfo)
                    val nwsLocationArr = RegExp.comma.split(nwsLocation)
                    nws1StateCurrent = nwsLocationArr[0]
                }
                val bitmap: Bitmap
                if (Location.isUS(locNumInt)) {
                    url2 = Location.getRid(locNumInt) + "US"
                    bitmap = UtilityImg.getNexradRefBitmap(context, Location.getRid(locNumInt))
                } else {
                    url2 = Location.getRid(locNumInt) + "CA"
                    bitmap = UtilityImg.getBlankBitmap()
                }
                locLabelStr = "(" + Location.getName(locNumInt) + ") " + Location.getRid(locNumInt) + " Radar"
                val noMain = locLabelStr
                val notifier2 = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val noti2: Notification
                val resultIntent2 = Intent(context, WXGLRadarActivity::class.java)
                resultIntent2.putExtra(WXGLRadarActivity.RID, arrayOf(Location.getRid(locNumInt), nws1StateCurrent))
                val stackBuilder2 = TaskStackBuilder.create(context)
                if (Location.isUS(locNumInt)) {
                    stackBuilder2.addParentStack(WX::class.java)
                }
                stackBuilder2.addNextIntent(resultIntent2)
                val resultPendingIntent2 = stackBuilder2.getPendingIntent(y, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                if (!(NotificationPreferences.alertOnlyOnce && oldNotifStr.contains(url2 + "radar"))) {
                    noti2 = UtilityNotification.createNotificationBigPicture(context, noMain, resultPendingIntent2, GlobalVariables.ICON_RADAR_WHITE, bitmap)
                    if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                        notifier2.notify(url2 + "radar", 1, noti2)
                    }
                }
                notifUrls += url2 + "radar" + NotificationPreferences.notificationStrSep
            } // end if for radar
        } // end of if to test if alerts1 are enabled
        return notifUrls
    }

    internal fun sendNotificationCurrentConditions(context: Context, locNum: String, x: Int, y: Int): String {
        val locNumInt = (locNum.toIntOrNull() ?: 0) - 1
        var notifUrls = ""
        val ccUpdateInterval = Utility.readPrefInt(context, "CC_NOTIFICATION_INTERVAL", 30)
        val locLabel: String
        var noMain: String
        var noBody: String
        var noSummary: String
        var locLabelStr: String
        if (Location.locations.size > locNumInt && (Location.locations[locNumInt].ccNotification
                        || Location.locations[locNumInt].sevenDayNotification)
                      //  || widgetLocNum == locNum && widgetsEnabled) 2022-09-02 moved to BackgroundFetch
        ) {
            locLabel = " current conditions"
            locLabelStr = "(" + Location.getName(locNumInt) + ")" + locLabel
            val url = Location.getIdentifier(locNumInt)
            // url above is used as the token for notifications and currently looks like
            // https://api.weather.gov/gridpoints/DTX/x,y/forecast
            // problem is if network is down it will be a non deterministic value so we need something different
            val currentUpdateTime = ObjectDateTime.currentTimeMillis()
            val lastUpdateTime = Utility.readPrefLong(context, "CC" + locNum + "_LAST_UPDATE", 0.toLong())
            if (Location.locations[locNumInt].ccNotification) {
                notifUrls += url + "CC" + NotificationPreferences.notificationStrSep
            }
            if (Location.locations[locNumInt].sevenDayNotification) {
                notifUrls += url + "7day" + NotificationPreferences.notificationStrSep
            }
            if (currentUpdateTime > lastUpdateTime + 1000 * 60 * ccUpdateInterval) {
                val objCc = ObjectCurrentConditions(context, locNumInt)
                // val objHazards = ObjectHazards(locNumInt) 2022-09-02 moved to BackgroundFetch
                val objSevenDay = ObjectSevenDay(locNumInt)
                val updateTime = ObjectDateTime.currentTimeMillis()
                Utility.writePrefLong(context, "CC" + locNum + "_LAST_UPDATE", updateTime)
                // 2022-09-02 moved to BackgroundFetch
//                if (locNum == widgetLocNum && widgetsEnabled) {
//                    UtilityWidget.widgetDownloadData(context, objCc, objSevenDay, objHazards)
//                }
                if (Location.locations[locNumInt].ccNotification) {
                    noMain = locLabelStr
                    noBody = objCc.data + GlobalVariables.newline + objCc.status
                    noSummary = objCc.data + GlobalVariables.newline + objCc.status
                    val notifier = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    val resultIntent: Intent
                    if (Location.isUS(locNumInt)) {
                        resultIntent = Intent(context, HourlyActivity::class.java)
                        resultIntent.putExtra(HourlyActivity.LOC_NUM, locNum)
                    } else {
                        resultIntent = Intent(context, CanadaHourlyActivity::class.java)
                        resultIntent.putExtra(CanadaHourlyActivity.LOC_NUM, locNum)
                    }
                    val stackBuilder = TaskStackBuilder.create(context)
                    if (Location.isUS(locNumInt))
                        stackBuilder.addParentStack(HourlyActivity::class.java)
                    else
                        stackBuilder.addParentStack(CanadaHourlyActivity::class.java)
                    stackBuilder.addNextIntent(resultIntent)
                    val resultPendingIntent = stackBuilder.getPendingIntent(x, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    val tmpArr = noBody.split(GlobalVariables.DEGREE_SYMBOL.toRegex()).dropLastWhile { it.isEmpty() }
                    var smallIconResource = R.drawable.temp_0
                    if (tmpArr.isNotEmpty()) {
                        smallIconResource = if (Location.isUS(locNumInt)) {
                            UtilityTempIcon.getTempIcon(tmpArr[0])
                        } else {
                            val d = tmpArr[0].toDoubleOrNull() ?: 0.0
                            val ii = d.toInt()
                            UtilityTempIcon.getTempIcon(ii.toString())
                        }
                    }
                    val bmc = if (Location.isUS(locNumInt)) {
                        UtilityForecastIcon.getIcon(context, objCc.iconUrl)
                    } else {
                        UtilityForecastIcon.getIcon(context, UtilityCanada.translateIconNameCurrentConditions(objCc.data, objCc.status))
                    }
                    val noti = UtilityNotification.createNotificationBigTextBigIcon(
                            context,
                            false,
                            noMain,
                            noBody,
                            resultPendingIntent,
                            smallIconResource,
                            bmc,
                            noSummary,
                            NotificationCompat.PRIORITY_HIGH
                    )
                    notifier.notify(url + "CC", 1, noti)
                }
                if (Location.locations[locNumInt].sevenDayNotification) {
                    locLabelStr = "(" + Location.getName(locNumInt) + ")" + " 7 day"
                    noMain = locLabelStr
                    noBody = objSevenDay.sevenDayShort
                    noSummary = objSevenDay.sevenDayShort
                    val resultIntent2 = Intent(context, TextScreenActivity::class.java)
                    resultIntent2.putExtra(TextScreenActivity.URL, arrayOf(objSevenDay.sevenDayLong, locLabelStr))
                    val stackBuilder2 = TaskStackBuilder.create(context)
                    stackBuilder2.addParentStack(TextScreenActivity::class.java)
                    stackBuilder2.addNextIntent(resultIntent2)
                    val resultPendingIntent2 = stackBuilder2.getPendingIntent(y, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    val objectPendingIntents = ObjectPendingIntents(
                            context,
                            TextScreenActivity::class.java,
                            TextScreenActivity.URL,
                            arrayOf(objSevenDay.sevenDayLong, locLabelStr),
                            arrayOf(objSevenDay.sevenDayLong, locLabelStr, "sound")
                    )
                    objectPendingIntents.resultPendingIntent = resultPendingIntent2
                    val notifObj = ObjectNotification(
                            context,
                            false,
                            noMain,
                            noBody,
                            objectPendingIntents.resultPendingIntent,
                            GlobalVariables.ICON_FORECAST,
                            noSummary,
                            Notification.PRIORITY_MIN,
                            Color.YELLOW,
                            GlobalVariables.ICON_ACTION,
                            objectPendingIntents.resultPendingIntent2,
                            "7 Day Forecast"
                    )
                    val noti2 = UtilityNotification.createNotificationBigTextWithAction(notifObj)
                    notifObj.sendNotification(context, url + "7day", 1, noti2)
                } // end 7 day
            } // end if current time
        } // end if alert on cc1
        return notifUrls
    }
}
