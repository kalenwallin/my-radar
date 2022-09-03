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
import joshuatee.wx.activitiesmisc.CapAlert
import joshuatee.wx.activitiesmisc.USAlertsDetailActivity
import joshuatee.wx.common.GlobalVariables
import joshuatee.wx.common.RegExp
import joshuatee.wx.objects.ObjectDateTime
import joshuatee.wx.settings.NotificationPreferences

object UtilityNotificationLocal {

    //
    // notifications - location based alerts and location radar
    //
    internal fun send(context: Context, locNum: String, y: Int): String {
        val locationIndex = (locNum.toIntOrNull() ?: 1) - 1
        var notifUrls = ""
        val oldNotifStr = Utility.readPref(context, "NOTIF_STR", "")
        val inBlackout = UtilityNotificationUtils.checkBlackOut()
        val tornadoWarningString = "Tornado Warning"
        //
        // if locations are enabled for a valid location
        //
        if (Location.locations.size > locationIndex && Location.locations[locationIndex].notification) {
            val locationLabel = "(" + Location.getName(locationIndex) + ") "
            var alertPresent = false
            if (Location.isUS(locationIndex)) {
                //
                // US notification
                //
                val oldnotifUrls = notifUrls
                notifUrls += checkForNotifications(context, locationIndex, inBlackout, tornadoWarningString)
                if (oldnotifUrls != notifUrls) {
                    alertPresent = true
                }
            } else {
                //
                // Canada notification
                //
                val html = UtilityCanada.getLocationHtml(Location.getLatLon(locationIndex))
                val hazArr = UtilityCanada.getHazards(html)
                val hazSum = Utility.fromHtml(hazArr[0])
                val hazUrls = hazArr[1]
                val title = locationLabel + hazSum
                if (hazSum != "" && !hazSum.contains("No watches or warnings in effect")) {
                    alertPresent = true
                    val objectPendingIntents = ObjectPendingIntents(
                            context, TextScreenActivity::class.java, TextScreenActivity.URL,
                            arrayOf(hazUrls, hazSum),
                            arrayOf(hazUrls, hazSum, "sound")
                    )
                    val cancelStr = Location.getY(locationIndex) + hazUrls.parse("(</h2> <p>.*?</strong> </p>)").replace(",".toRegex(), "").replace(" ".toRegex(), "")
                    if (!(NotificationPreferences.alertOnlyOnce && UtilityNotificationUtils.checkToken(context, cancelStr))) {
                        val sound = Location.locations[locationIndex].sound && !inBlackout || Location.locations[locationIndex].sound && NotificationPreferences.alertBlackoutTornado
                        val notifObj = ObjectNotification(
                                context,
                                sound,
                                title,
                                Utility.fromHtml(hazUrls),
                                objectPendingIntents.resultPendingIntent,
                                GlobalVariables.ICON_ALERT,
                                "",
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
            //
            // if an alert is present and user wants a notification with a mini radar image
            // Canada is no longer support
            //
            if (alertPresent && Location.locations[locationIndex].notificationRadar && Location.isUS(locationIndex)) {
                val nwsLocation = Utility.getWfoSiteName(Location.locations[locationIndex].wfo)
                val nwsLocationArr = RegExp.comma.split(nwsLocation)
                val nws1StateCurrent = nwsLocationArr[0]
                val url2 = Location.getRid(locationIndex) + "US"
                val bitmap = UtilityImg.getNexradRefBitmap(context, Location.getRid(locationIndex))
                val title = "(" + Location.getName(locationIndex) + ") " + Location.getRid(locationIndex) + " Radar"
                val notifier2 = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val resultIntent2 = Intent(context, WXGLRadarActivity::class.java)
                resultIntent2.putExtra(WXGLRadarActivity.RID, arrayOf(Location.getRid(locationIndex), nws1StateCurrent))
                val stackBuilder2 = TaskStackBuilder.create(context)
                stackBuilder2.addParentStack(WX::class.java)
                stackBuilder2.addNextIntent(resultIntent2)
                val resultPendingIntent2 = stackBuilder2.getPendingIntent(y, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                if (!(NotificationPreferences.alertOnlyOnce && oldNotifStr.contains(url2 + "radar"))) {
                    val noti2 = UtilityNotification.createNotificationBigPicture(context, title, resultPendingIntent2, GlobalVariables.ICON_RADAR_WHITE, bitmap)
                    if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                        notifier2.notify(url2 + "radar", 1, noti2)
                    }
                }
                notifUrls += url2 + "radar" + NotificationPreferences.notificationStrSep
            } // end if for radar
        } // end of if to test if alerts are enabled
        return notifUrls
    }

    internal fun sendNotificationCurrentConditions(context: Context, locNum: String, x: Int, y: Int): String {
        val locationIndex = (locNum.toIntOrNull() ?: 0) - 1
        var notifUrls = ""
        val ccUpdateInterval = Utility.readPrefInt(context, "CC_NOTIFICATION_INTERVAL", 30)
        val locLabel: String
        var label: String
        var text: String
        var locLabelStr: String
        if (Location.locations.size > locationIndex && (Location.locations[locationIndex].ccNotification || Location.locations[locationIndex].sevenDayNotification)) {
            locLabel = " current conditions"
            locLabelStr = "(" + Location.getName(locationIndex) + ")" + locLabel
            val url = Location.getIdentifier(locationIndex)
            // url above is used as the token for notifications and currently looks like
            // https://api.weather.gov/gridpoints/DTX/x,y/forecast
            // problem is if network is down it will be a non deterministic value so we need something different
            val currentUpdateTime = ObjectDateTime.currentTimeMillis()
            val lastUpdateTime = Utility.readPrefLong(context, "CC" + locNum + "_LAST_UPDATE", 0.toLong())
            if (Location.locations[locationIndex].ccNotification) {
                notifUrls += url + "CC" + NotificationPreferences.notificationStrSep
            }
            if (Location.locations[locationIndex].sevenDayNotification) {
                notifUrls += url + "7day" + NotificationPreferences.notificationStrSep
            }
            if (currentUpdateTime > lastUpdateTime + 1000 * 60 * ccUpdateInterval) {
                val objCc = ObjectCurrentConditions(context, locationIndex)
                val objSevenDay = ObjectSevenDay(locationIndex)
                val updateTime = ObjectDateTime.currentTimeMillis()
                Utility.writePrefLong(context, "CC" + locNum + "_LAST_UPDATE", updateTime)
                if (Location.locations[locationIndex].ccNotification) {
                    label = locLabelStr
                    text = objCc.data + GlobalVariables.newline + objCc.status
                    val notifier = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    val resultIntent: Intent
                    if (Location.isUS(locationIndex)) {
                        resultIntent = Intent(context, HourlyActivity::class.java)
                        resultIntent.putExtra(HourlyActivity.LOC_NUM, locNum)
                    } else {
                        resultIntent = Intent(context, CanadaHourlyActivity::class.java)
                        resultIntent.putExtra(CanadaHourlyActivity.LOC_NUM, locNum)
                    }
                    val stackBuilder = TaskStackBuilder.create(context)
                    if (Location.isUS(locationIndex))
                        stackBuilder.addParentStack(HourlyActivity::class.java)
                    else
                        stackBuilder.addParentStack(CanadaHourlyActivity::class.java)
                    stackBuilder.addNextIntent(resultIntent)
                    val resultPendingIntent = stackBuilder.getPendingIntent(x, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    val tmpArr = text.split(GlobalVariables.DEGREE_SYMBOL.toRegex()).dropLastWhile { it.isEmpty() }
                    var smallIconResource = R.drawable.temp_0
                    if (tmpArr.isNotEmpty()) {
                        smallIconResource = if (Location.isUS(locationIndex)) {
                            UtilityTempIcon.getTempIcon(tmpArr[0])
                        } else {
                            val d = tmpArr[0].toDoubleOrNull() ?: 0.0
                            val ii = d.toInt()
                            UtilityTempIcon.getTempIcon(ii.toString())
                        }
                    }
                    val bmc = if (Location.isUS(locationIndex)) {
                        UtilityForecastIcon.getIcon(context, objCc.iconUrl)
                    } else {
                        UtilityForecastIcon.getIcon(context, UtilityCanada.translateIconNameCurrentConditions(objCc.data, objCc.status))
                    }
                    val noti = UtilityNotification.createNotificationBigTextBigIcon(
                            context,
                            false,
                            label,
                            text,
                            resultPendingIntent,
                            smallIconResource,
                            bmc,
                            text,
                            NotificationCompat.PRIORITY_HIGH
                    )
                    notifier.notify(url + "CC", 1, noti)
                }
                if (Location.locations[locationIndex].sevenDayNotification) {
                    locLabelStr = "(" + Location.getName(locationIndex) + ")" + " 7 day"
                    label = locLabelStr
                    text = objSevenDay.sevenDayShort
                    //noSummary = objSevenDay.sevenDayShort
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
                            label,
                            text,
                            objectPendingIntents.resultPendingIntent,
                            GlobalVariables.ICON_FORECAST,
                            text,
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

    private fun checkForNotifications(context: Context, locationIndex: Int, inBlackout: Boolean, tornadoWarningString: String): String {
        val html = ObjectHazards.getHazardsHtml(Location.getLatLon(locationIndex))
        var notificationUrls = ""
        val locationLabel = "(" + Location.getName(locationIndex) + ") "
        val ids = html.parseColumn("\"@id\": \"(.*?)\"")
        val hazardTitles = html.parseColumn("\"event\": \"(.*?)\"")
        hazardTitles.forEachIndexed { i, hazardTitle ->
            if (ids.size > i) {
                val url = ids[i]
                val capAlert = CapAlert.createFromUrl(url)
                if (UtilityNotificationTools.nwsLocalAlertNotFiltered(context, hazardTitle)) {
                    val title = locationLabel + hazardTitle
                    val text = hazardTitle + " " + capAlert.area + " " + capAlert.summary
                    val objectPendingIntents = ObjectPendingIntents(
                            context,
                            USAlertsDetailActivity::class.java,
                            USAlertsDetailActivity.URL,
                            arrayOf(url, ""),
                            arrayOf(url, "sound"))
                    val tornadoWarningPresent = hazardTitle.contains(tornadoWarningString)
                    if (!(NotificationPreferences.alertOnlyOnce && UtilityNotificationUtils.checkToken(context, url))) {
                        val sound = Location.locations[locationIndex].sound && !inBlackout || Location.locations[locationIndex].sound
                                && tornadoWarningPresent && NotificationPreferences.alertBlackoutTornado
                        val objectNotification = ObjectNotification(
                                context,
                                sound,
                                title,
                                text,
                                objectPendingIntents.resultPendingIntent,
                                GlobalVariables.ICON_ALERT,
                                text,
                                NotificationCompat.PRIORITY_HIGH,
                                Color.BLUE,
                                GlobalVariables.ICON_ACTION,
                                objectPendingIntents.resultPendingIntent2,
                                context.resources.getString(R.string.read_aloud)
                        )
                        val notification = UtilityNotification.createNotificationBigTextWithAction(objectNotification)
                        objectNotification.sendNotification(context, url, 1, notification)
                    }
                    notificationUrls += url + NotificationPreferences.notificationStrSep
                }
            }
        }
        return notificationUrls
    }
}
