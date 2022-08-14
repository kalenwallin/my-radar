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

import android.content.Context
import joshuatee.wx.radar.WXGLPolygonWarnings
import joshuatee.wx.settings.RadarPreferences
import joshuatee.wx.util.Utility
import joshuatee.wx.util.UtilityDownloadNws
import joshuatee.wx.util.UtilityLog

class ObjectPolygonWarning(val context: Context, val type: PolygonWarningType) {

    var color = 0
    val storage = DataStorage(prefTokenStorage)
    var isEnabled = false
    val timer: DownloadTimer

    init {
        storage.update(context)
        color = Utility.readPrefInt(context, prefTokenColor, type.initialColor)
        isEnabled = Utility.readPref(context, prefTokenEnabled, "false").startsWith("t")
        if (type == PolygonWarningType.TornadoWarning || type == PolygonWarningType.FlashFloodWarning || type == PolygonWarningType.ThunderstormWarning) {
            isEnabled = RadarPreferences.radarWarnings
        }
        timer = DownloadTimer("WARNINGS_" + getTypeName())
    }

    fun download() {
        UtilityLog.d("wxWARN1_DEBUG", type.toString() + " " + getTypeName())
        if (timer.isRefreshNeeded(context)) {
            UtilityLog.d("wxWARN2_DEBUG", type.toString() + " " + getTypeName())
            val html = UtilityDownloadNws.getStringFromUrlNoAcceptHeader(getUrl())
            if (html != "") {
                storage.valueSet(context, html)
            }
        }
    }

    fun getData(): String {
        return storage.value
    }

    fun getUrlToken() = longName[type] ?: ""

    private fun getUrl() = baseUrl + getUrlToken()

    private fun getTypeName() = type.toString().replace("PolygonType.", "")

    val name get() = type.urlToken.replace("%20", " ")

    val prefTokenEnabled get() = "RADAR_SHOW_" + type.productCode

    val prefTokenColor get() = "RADAR_COLOR_" + type.productCode

    private val prefTokenStorage get() = "SEVERE_DASHBOARD_" + type.productCode

    private fun update() {
        color = Utility.readPrefInt(context, prefTokenColor, type.initialColor)
        isEnabled = Utility.readPref(context, prefTokenEnabled, "false").startsWith("t")
        if (type == PolygonWarningType.TornadoWarning || type == PolygonWarningType.FlashFloodWarning || type == PolygonWarningType.ThunderstormWarning) {
            isEnabled = RadarPreferences.radarWarnings
        }
    }

    companion object {

//        val severeDashboardTor = DataStorage("SEVERE_DASHBOARD_TOR")
//        val severeDashboardTst = DataStorage("SEVERE_DASHBOARD_TST")
//        val severeDashboardFfw = DataStorage("SEVERE_DASHBOARD_FFW")

        var polygonDataByType = mutableMapOf<PolygonWarningType, ObjectPolygonWarning>()

        private val polygonList = listOf(
            PolygonWarningType.SpecialMarineWarning,
            PolygonWarningType.SnowSquallWarning,
            PolygonWarningType.DustStormWarning,
            PolygonWarningType.SpecialWeatherStatement,
            PolygonWarningType.TornadoWarning,
            PolygonWarningType.ThunderstormWarning,
            PolygonWarningType.FlashFloodWarning,
        )

        val longName = mapOf(
            PolygonWarningType.SpecialMarineWarning to "Special%20Marine%20Warning",
            PolygonWarningType.SnowSquallWarning to "Snow%20Squall%20Warning",
            PolygonWarningType.DustStormWarning to "Dust%20Storm%20Warning",
            PolygonWarningType.SpecialWeatherStatement to "Special%20Weather%20Statement",
            PolygonWarningType.TornadoWarning to "Tornado%20Warning",
            PolygonWarningType.ThunderstormWarning to "Severe%20Thunderstorm%20Warning",
            PolygonWarningType.FlashFloodWarning to "Flash%20Flood%20Warning",
        )

        const val baseUrl = "https://api.weather.gov/alerts/active?event="

        fun areAnyEnabled(): Boolean {
            var anyEnabled = false
            polygonList.forEach {
                if (polygonDataByType[it]!!.isEnabled) {
                    anyEnabled = true
                }
            }
            return anyEnabled
        }

        fun load(context: Context) {
            polygonList.forEach {
                if (!polygonDataByType.containsKey(it)) {
                    polygonDataByType[it] = ObjectPolygonWarning(context, it)
                } else {
                    polygonDataByType[it]!!.update()
                }
            }
        }

        // ObjectPolygonWarning.polygonDataByType[convertedType]!!.getData()
        fun isCountNonZero(): Boolean {
//            val tstCount = ObjectWarning.getStormCount(severeDashboardTst.value)
//            val torCount = ObjectWarning.getStormCount(severeDashboardTor.value)
//            val ffwCount = ObjectWarning.getStormCount(severeDashboardFfw.value)
//            var count = tstCount + torCount + ffwCount
            var count = 0
            polygonList.forEach {
                if (polygonDataByType[it]!!.isEnabled) {
                    count += WXGLPolygonWarnings.getCount(it)
//                    count += ObjectWarning.getStormCountGeneric(polygonDataByType[it]!!.storage.value)
                }
            }
            return count > 0
        }
    }
}
