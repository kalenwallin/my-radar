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

package joshuatee.wx.objects

import joshuatee.wx.Extensions.parse
import joshuatee.wx.radar.RID
import joshuatee.wx.util.To
import joshuatee.wx.util.UtilityLog
import joshuatee.wx.util.UtilityString
import joshuatee.wx.util.UtilityTimeSunMoon
import java.text.SimpleDateFormat
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.*

class ObjectDateTime() {

    var dateTime: LocalDateTime = LocalDateTime.now()

    constructor(dateTime: LocalDateTime) : this() {
        this.dateTime = dateTime
    }

    override fun toString() = dateTime.toString()

//    fun addDays(d: Long) {
//        dateTime = dateTime.plusDays(d)
//    }

    fun addHours(d: Long) {
        dateTime = dateTime.plusHours(d)
    }

    // toSeconds() changed to getSeconds()
    fun isAfter(dt: ObjectDateTime) = Duration.between(dateTime, dt.get()).seconds < 0

    fun isBefore(dt: ObjectDateTime) = Duration.between(dateTime, dt.get()).seconds > 0

    fun format(pattern: String): String {
        val formatter = DateTimeFormatter.ofPattern(pattern) //"yyyy.MM.dd HHmm")
        return dateTime.format(formatter)
    }

    fun get(): LocalDateTime = dateTime

    companion object {

        fun parse(timeString: String, pattern: String) = ObjectDateTime(LocalDateTime.parse(timeString, DateTimeFormatter.ofPattern(pattern)))

        fun nowUtc(): ObjectDateTime = ObjectDateTime(getCurrentTimeInUTC())

        fun fromObs(time: String): ObjectDateTime {
            // time comes in as follows 2018.02.11 2353 UTC
            // https://en.wikipedia.org/wiki/ISO_8601
            val returnTime = time.trim()
                                    .replace(" UTC", "")
                                    .replace(".", "")
                                    .replace(" ", " ") + "00"
            // time should now be as "20220225T095300.000Z"
            // text has a timezone "Z" so 2nd arg is null
            // time converted to the following to parse 20220226 115300
            val formatter = DateTimeFormatter.ofPattern("yyyyMMdd HHmmss")
            val dateTime: LocalDateTime = try {
                LocalDateTime.parse(returnTime, formatter)
            } catch (e: Exception) {
                UtilityLog.handleException(e)
                getCurrentTimeInUTC()
            }
            val objectDateTime = ObjectDateTime()
            objectDateTime.dateTime = dateTime
            return objectDateTime
        }

        fun getCurrentTimeInUTC(): LocalDateTime = LocalDateTime.now(ZoneOffset.UTC)

        // is t1 greater then t2 by m minutes
        fun timeDifference(t1: LocalDateTime, t2: LocalDateTime, m: Int): Boolean = Duration.between(t1, t2).toMinutes() > m * -1

        //
        // Misc
        //

        // UtilityWidget / WeatherDataProviderObserver / LocationFragment / UtilityModels
        // BackgroundFetch / ObjectPendingIntents / UtilityNotification / UtilityNotificationSpc
        // DownloadTimer / WXGLRadarActivity / WXGLRadarActivityMultiPane / WXGLRadarActivityNew
        // RecordingSession / TelecineService / ObjectDatePicker / TouchImageView2
        fun currentTimeMillis() = System.currentTimeMillis() // Long

        // ForecastActivity / UtilityTimeSunMoon
        fun gmtTime(): String {
            val dateFormatGmt = SimpleDateFormat("MM/dd/yyyy HH:mm", Locale.US)
            dateFormatGmt.timeZone = TimeZone.getTimeZone("GMT")
            return "GMT: " + dateFormatGmt.format(Date())
        }

        // SpotterReportsActivity
        fun gmtTime(format: String): String = nowUtc().format(format)

        // UtilityPlayList / SettingsColorPaletteEditor / ObjectWidgetCCLegacy / UtilityShare
        fun getDateAsString(format: String): String = ObjectDateTime().format(format)

        // this class / AlertReceiver / WXJobService / NexradRenderUI
        fun getCurrentLocalTimeAsString(): String = ObjectDateTime().format("yyyy-MM-dd HH:mm:ss")
//            //UtilityLog.d("wx", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
//            // ObjectDateTime().format("yyyy-MM-dd HH:mm:ss")
//            return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
//        }

        // hourly old / UtilityRadarUI
        fun getYear() = ObjectDateTime().dateTime.year

        private fun getHour() = ObjectDateTime().dateTime.hour

        // UtilityModelWpcGefsInputOutput
        fun currentHourInUtc(): Int = OffsetDateTime.now(ZoneOffset.UTC).hour

        // UtilityNotificationUtils
        val currentHourIn24: Int
            get() {
                return getHour()
//                val calendar = GregorianCalendar()
//                val time = Date()
//                calendar.time = time
//                UtilityLog.d("wx", calendar.get(Calendar.HOUR_OF_DAY).toString() + " 1:::")
//                UtilityLog.d("wx", ObjectDateTime.getHour().toString() + " 2:::")
//                return calendar.get(Calendar.HOUR_OF_DAY)
            }

//        fun convertFromUtcForMetar(time: String): String {
//            var returnTime = time
//            val inputFormat = SimpleDateFormat("yyyy.MM.dd' 'HHmm", Locale.US)
//            inputFormat.timeZone = TimeZone.getTimeZone("UTC")
//            val outputFormat = SimpleDateFormat("MM-dd h:mm a", Locale.US)
//            try {
//                val date = inputFormat.parse(time)
//                returnTime = outputFormat.format(date!!)
//            } catch (e: Exception) {
//                UtilityLog.handleException(e)
//            }
//            return returnTime
//        }

        fun convertFromUtcForMetar(time: String): String = try {
            val ccTime = parse(time.trim(), "yyyy.MM.dd HHmm")
            val localZone = ZoneId.systemDefault()
            val localTime = ccTime.get().atZone(ZoneOffset.UTC).withZoneSameInstant(localZone)
            val formatter = DateTimeFormatter.ofPattern("MM-dd h:mm a")
            localTime.format(formatter)
        } catch (e: Exception) {
            UtilityLog.handleException(e)
            time
        }

        //
        // Nexrad Radar
        //
        // TODO FIXME
        fun radarTime(volumeScanDate: Short, volumeScanTime: Int): Date {
            val sec = ((volumeScanDate - 1) * 60 * 60 * 24 + volumeScanTime).toLong()
            val milli = sec * 1000
            val cal = Calendar.getInstance()
            cal.timeInMillis = milli
            return cal.time
        }

        // WAS Tue Nov 08 12:32:53 EST 2022
        // NOW Tue Nov 08 12:32:53 2022
        // return a time string based on Level 2 radar data
        fun radarTimeL2(days: Short, milliSeconds: Int): String {
            val sec = (days - 1).toLong() * 24 * 3600 * 1000 + milliSeconds
            val nowFromMilli = ObjectDateTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(sec), ZoneId.systemDefault()))
            return nowFromMilli.format("E MMM dd HH:mm:SS YYYY") // + ZoneId.systemDefault().toString()
        }

        fun isRadarTimeOld(radarTime: String): Boolean {
            val radarTimeComponents = radarTime.split(":")
            if (radarTimeComponents.size < 3) {
                return false
            }
            val radarTimeHours = To.int(radarTimeComponents[0])
            val radarTimeMinutes = To.int(radarTimeComponents[1])
            val radarTimeTotalMinutes = radarTimeHours * 60 + radarTimeMinutes
            val currentTime = getCurrentLocalTimeAsString().split(" ")[1]
            val currentTimeComponents = currentTime.split(":")
            if (currentTimeComponents.size < 3) {
                return false
            }
            val currentTimeHours = To.int(currentTimeComponents[0])
            val currentTimeMinutes = To.int(currentTimeComponents[1])
            val currentTimeTotalMinutes = currentTimeHours * 60 + currentTimeMinutes
            if (currentTimeTotalMinutes < 30) {
                return false
            }
            if (radarTimeTotalMinutes > currentTimeTotalMinutes) {
                return true
            }
            if (radarTimeTotalMinutes < (currentTimeTotalMinutes - 20)) {
                return true
            }
            return false
        }

        fun isVtecCurrent(vtec: String): Boolean {
            // example 190512T1252Z-190512T1545Z
            val vtecTimeRange = vtec.parse("-([0-9]{6}T[0-9]{4})Z")
            val vtecTime = decodeVtecTime(vtecTimeRange)
            val currentTime = decodeVtecTime(getGmtTimeForVtec())
            UtilityLog.d("wx", "vtec   :::" + vtecTime.toString())
            UtilityLog.d("wx", "current:::" + currentTime.toString())
            return currentTime.isBefore(vtecTime)
        }

        private fun decodeVtecTime(timeRangeOriginal: String): ObjectDateTime {
            // Y2K issue
            val timeRange = timeRangeOriginal.replace("T","")
            val year = To.int("20" + UtilityString.parse(timeRange, "([0-9]{2})[0-9]{4}[0-9]{4}"))
            val month = To.int(UtilityString.parse(timeRange, "[0-9]{2}([0-9]{2})[0-9]{2}[0-9]{4}"))
            val day = To.int(UtilityString.parse(timeRange, "[0-9]{4}([0-9]{2})[0-9]{4}"))
            val hour = To.int(UtilityString.parse(timeRange, "[0-9]{6}([0-9]{2})[0-9]{2}"))
            val minute = To.int(UtilityString.parse(timeRange, "[0-9]{6}[0-9]{2}([0-9]{2})"))
            return try {
                val dateTime = LocalDateTime.of(year, month, day, hour, minute)
                ObjectDateTime(dateTime)
            } catch (e: Exception) {
                val dateTime = getCurrentTimeInUTC()
//                println("error $timeRangeOriginal")
                val objectDateTime = ObjectDateTime(dateTime)
                objectDateTime.addHours(1)
                objectDateTime
            }
        }

        // OLD
//        fun isVtecCurrent(vtec: String ): Boolean {
//            // example 190512T1252Z-190512T1545Z
//            val timeRange = vtec.parse("-([0-9]{6}T[0-9]{4})Z")
//            val timeInMinutes = decodeVtecTime(timeRange)
//            val currentTimeInMinutes = decodeVtecTime(getGmtTimeForVtec())
//            return currentTimeInMinutes.before(timeInMinutes)
//        }

        // OLD
//        private fun decodeVtecTime(timeRangeOriginal: String): Calendar {
//            // Y2K issue
//            val timeRange = timeRangeOriginal.replace("T","")
//            val year = To.int("20" + timeRange.parse("([0-9]{2})[0-9]{4}[0-9]{4}"))
//            val month = To.int(timeRange.parse("[0-9]{2}([0-9]{2})[0-9]{2}[0-9]{4}"))
//            val day = To.int(timeRange.parse("[0-9]{4}([0-9]{2})[0-9]{4}"))
//            val hour = To.int(timeRange.parse("[0-9]{6}([0-9]{2})[0-9]{2}"))
//            val minute = To.int(timeRange.parse("[0-9]{6}[0-9]{2}([0-9]{2})"))
//            val cal = Calendar.getInstance()
//            cal.set(year, month - 1, day, hour, minute)
//            return cal
//        }

        private fun getGmtTimeForVtec() = nowUtc().format("yyMMddHHmm")

//        private fun getGmtTimeForVtec(): String {
//            val dateFormatGmt = SimpleDateFormat("yyMMddHHmm", Locale.US)
//            dateFormatGmt.timeZone = TimeZone.getTimeZone("GMT")
//            UtilityLog.d("wx", dateFormatGmt.format(Date()) + " ::: " + ObjectDateTime.nowUtc().format("yyMMddHHmm"))
//            return dateFormatGmt.format(Date())
//        }

        //
        // Hourly
        //
//        fun translateTimeForHourly(originalTime: String): String {
//            val originalTimeComponents = originalTime.replace("T", "-").split("-")
//            val year = To.int(originalTimeComponents[0])
//            val month = To.int(originalTimeComponents[1])
//            val day = To.int(originalTimeComponents[2])
//            val hour = To.int(originalTimeComponents[3].replace(":00:00", ""))
//            val hourString = hour.toString()
//            val calendar = Calendar.getInstance()
//            calendar.set(year - 1900, month - 1, day, 0, 0)
//            val dayOfTheWeek = when (calendar.get(Calendar.DAY_OF_WEEK)) {
//                6 -> "Mon"
//                7 -> "Tue"
//                1 -> "Wed"
//                2 -> "Thu"
//                3 -> "Fri"
//                4 -> "Sat"
//                5 -> "Sun"
//                else -> ""
//            }
//            return "$dayOfTheWeek $hourString"
//        }

        // UtilityHourly
        fun translateTimeForHourly(originalTime: String): String {
            val originalTimeComponents = originalTime.replace("T", "-").split("-")
            val year = To.int(originalTimeComponents[0])
            val month = To.int(originalTimeComponents[1])
            val day = To.int(originalTimeComponents[2])
            val hour = To.int(originalTimeComponents[3].replace(":00:00", ""))
            val hourString = hour.toString()
            val localDate = LocalDate.of(year, month, day)
            val dayOfTheWeek = localDate.format(DateTimeFormatter.ofPattern("E"))
            return "$dayOfTheWeek $hourString"
        }

        // Hourly old
//        fun dayOfWeek(year: Int, month: Int, day: Int): String {
//            val calendar = Calendar.getInstance()
//            calendar.set(year - 1900, month - 1, day, 0, 0)
//            return when (calendar.get(Calendar.DAY_OF_WEEK)) {
//                6 -> "Mon"
//                7 -> "Tue"
//                1 -> "Wed"
//                2 -> "Thu"
//                3 -> "Fri"
//                4 -> "Sat"
//                5 -> "Sun"
//                else -> ""
//            }
//        }

        // UtilityHourlyOldApi
        fun dayOfWeekAbbreviation(year: Int, month: Int, day: Int): String =
                LocalDate.of(year, month, day).format(DateTimeFormatter.ofPattern("E"))

        //
        // Models
        //
        // used by SPC HREF and NSSL WRF
        fun generateModelRuns(time: String, hours: Int, pattern: String): List<String> {
            val listRun = mutableListOf<String>()
            val currentTime = parse(time, pattern)
            for (it in 1 until 4) {
                currentTime.addHours(-1 * hours.toLong())
                val timeString = currentTime.format(pattern)
                listRun.add(timeString)
            }
            return listRun
        }

        // used in ObjectMetar for CC icon
        fun isDaytime(location: RID): Boolean {
            val sunTimes = UtilityTimeSunMoon.getSunriseSunsetFromObs(location)
            val sunRiseDate = ObjectDateTime(sunTimes[0])
            val sunSetDate = ObjectDateTime(sunTimes[1])
            val currentTime  = ObjectDateTime()
            val fallsBetween = currentTime.isAfter(sunRiseDate) && currentTime.isBefore(sunSetDate)
            val currentTimeTomorrow = ObjectDateTime()
            currentTimeTomorrow.addHours(24)
            val fallsBetweenTomorrow = currentTimeTomorrow.isAfter(sunRiseDate) && currentTimeTomorrow.isBefore(sunSetDate)
            return fallsBetween || fallsBetweenTomorrow
        }
    }
}
