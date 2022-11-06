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

package joshuatee.wx.util

import android.content.Context
import android.text.format.DateFormat
import joshuatee.wx.common.GlobalVariables
import joshuatee.wx.external.ExternalSunriseLocation
import joshuatee.wx.external.ExternalSunriseSunsetCalculator
import joshuatee.wx.externalSolarized.Solarized
import joshuatee.wx.objects.LatLon
import joshuatee.wx.objects.ObjectDateTime
import joshuatee.wx.radar.RID
import java.time.LocalDateTime
import java.util.Calendar
import java.util.TimeZone

object UtilityTimeSunMoon {

    // used in ObjectMetar
    fun getSunriseSunsetFromObsOLD(obs: RID): List<Calendar> {
        val location = ExternalSunriseLocation(obs.location.latString, obs.location.lonString)
        val calculator = ExternalSunriseSunsetCalculator(location, TimeZone.getDefault())
        val officialSunriseCal = calculator.getOfficialSunriseCalendarForDate(Calendar.getInstance())
        val officialSunsetCal = calculator.getOfficialSunsetCalendarForDate(Calendar.getInstance())
        return listOf(officialSunriseCal, officialSunsetCal)
    }

    // used in ObjectMetar
    fun getSunriseSunsetFromObs(obs: RID): List<LocalDateTime> {
        val sunrise = Solarized(obs.location.lat, obs.location.lon, ObjectDateTime().get()).sunrise?.date ?: LocalDateTime.now()
        val sunset = Solarized(obs.location.lat, obs.location.lon, ObjectDateTime().get()).sunset?.date ?: LocalDateTime.now()
        return listOf(sunrise, sunset)
    }

    // used by function below and ObjectWidgetCC
    fun getSunriseSunset(context: Context, latLon: LatLon, shortFormat: Boolean = false): String {
        val lat = latLon.latString
        val lon = latLon.lonString
        val location = ExternalSunriseLocation(lat, lon)
        val calculator = ExternalSunriseSunsetCalculator(location, TimeZone.getDefault())
        val officialSunriseCal = calculator.getOfficialSunriseCalendarForDate(Calendar.getInstance())
        val officialSunsetCal = calculator.getOfficialSunsetCalendarForDate(Calendar.getInstance())
        val sunRiseTime: String
        val sunSetTime: String
        var am = ""
        var pm = ""
        if (!DateFormat.is24HourFormat(context)) {
            am = "AM"
            pm = "PM"
            sunRiseTime = officialSunriseCal.get(Calendar.HOUR).toString() + ":" + To.stringPadLeftZeros(officialSunriseCal.get(Calendar.MINUTE), 2)
            sunSetTime = officialSunsetCal.get(Calendar.HOUR).toString() + ":" + To.stringPadLeftZeros(officialSunsetCal.get(Calendar.MINUTE), 2)
        } else {
            sunRiseTime = officialSunriseCal.get(Calendar.HOUR_OF_DAY).toString() + ":" + To.stringPadLeftZeros(officialSunriseCal.get(Calendar.MINUTE), 2)
            sunSetTime = officialSunsetCal.get(Calendar.HOUR_OF_DAY).toString() + ":" + To.stringPadLeftZeros(officialSunsetCal.get(Calendar.MINUTE), 2)
        }
        return if (shortFormat) {
            "$sunRiseTime$am / $sunSetTime$pm"
        } else {
            "Sunrise: $sunRiseTime $am   Sunset: $sunSetTime $pm"
        }
//        return "Sunrise: $sunRiseTime$am   Sunset: $sunSetTime$pm"
    }

//    fun getSunTimes(latLon: LatLon) = try {
//        val lat = latLon.latString
//        val lon = latLon.lonString
//        val location = ExternalSunriseLocation(lat, lon)
//        val calculator = ExternalSunriseSunsetCalculator(location, TimeZone.getDefault())
//        val officialSunriseCal = calculator.getOfficialSunriseCalendarForDate(Calendar.getInstance())
//        val officialSunsetCal = calculator.getOfficialSunsetCalendarForDate(Calendar.getInstance())
//        val srTime = To.string(officialSunriseCal.get(Calendar.HOUR)) + ":" + To.stringPadLeftZeros(officialSunriseCal.get(Calendar.MINUTE), 2)
//        val ssTime = To.string(officialSunsetCal.get(Calendar.HOUR)) + ":" + To.stringPadLeftZeros(officialSunsetCal.get(Calendar.MINUTE), 2)
//
//        // sunrise and sunset
//        val sunrise = Solarized(latLon.lat, latLon.lon, ObjectDateTime().get()).sunrise?.date?.format(DateTimeFormatter.ofPattern("h:mm"))
//        val sunset = Solarized(latLon.lat, latLon.lon, ObjectDateTime().get()).sunset?.date?.format(DateTimeFormatter.ofPattern("h:mm"))
//        val firstLight = Solarized(latLon.lat, latLon.lon, ObjectDateTime().get()).firstLight?.date?.format(DateTimeFormatter.ofPattern("h:mm"))
//        val lastLight = Solarized(latLon.lat, latLon.lon, ObjectDateTime().get()).lastLight?.date?.format(DateTimeFormatter.ofPattern("h:mm"))
////        println("Solarized: Sunrise: ${sunrise} AM   Sunset: ${sunset} PM")
////        println("OLD:       Sunrise: ${srTime}am   Sunset: ${ssTime}pm")
////        "Sunrise: ${srTime}am   Sunset: ${ssTime}pm"
//        "\nSunrise: $sunrise AM   Sunset: $sunset PM\nDawn: $firstLight AM   Dusk: $lastLight PM"
//    } catch (e: Exception) {
//        ""
//    }

    // used by SunRiseCard
    fun getForHomeScreen(context: Context, latLon: LatLon) =
            getSunriseSunset(context, latLon) + GlobalVariables.newline + ObjectDateTime.gmtTime()
}
