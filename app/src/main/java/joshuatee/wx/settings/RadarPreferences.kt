/*

    Copyright 2013, 2014, 2015, 2016, 2017, 2018, 2019, 2020  joshua.tee@gmail.com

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

package joshuatee.wx.settings

import joshuatee.wx.MyApplication
import joshuatee.wx.radar.*
import joshuatee.wx.radar.UtilityDownloadMcd
import joshuatee.wx.radar.UtilityDownloadMpd
import joshuatee.wx.radar.UtilityDownloadWarnings
import joshuatee.wx.radar.UtilityDownloadWatch
import joshuatee.wx.radar.UtilityMetar
import joshuatee.wx.radar.UtilitySwoDayOne
import joshuatee.wx.ui.UtilityUI

object RadarPreferences {

    //
    // Radar Preferences
    //
    var radarWarnings = false
    var locationDotFollowsGps = false
    var dualpaneshareposn = false
    var radarSpotters = false
    var radarSpottersLabel = false
    var radarObs = false
    var radarObsWindbarbs = false
    var radarSwo = false
    var radarCities = false
    var radarHw = false
    var radarLocDot = false
    var radarLakes = false
    var radarCounty = false
    var radarCountyLabels = false
    var radarCountyHires = false
    var radarStateHires = false
    var radarWatMcd = false
    var radarMpd = false
    var radarSti = false
    var radarHi = false
    var radarTvs = false
    var radarShowLegend = false
    var drawToolSize = 0
    var radarObsExtZoom = 0
    var radarSpotterSize = 0
    var radarAviationSize = 0
    var radarTextSize = 0.0f
    var radarTextSizeDefault = 1.0f
    var radarLocdotSize = 0
    var radarHiSize = 0
    var radarTvsSize = 0
    var radarWarnLineSize = 5.0f
    const val radarWarnLineSizeDefault = 5
    var radarWatchMcdLineSize = 4.0f
    var radarWatchMcdLineSizeDefault = 4
    var radarHwEnhExt = false
    var radarCamxBorders = false
    var radarIconsLevel2 = false
    var radarStateLineSize = 0
    var radarCountyLineSize = 0
    var radarHwLineSize = 0
    var radarHwExtLineSize = 0
    var radarLakeLineSize = 0
    var radarGpsCircleLineSize = 0
    var radarStiLineSize = 0
    var radarSwoLineSize = 0
    var radarWbLineSize = 0
    var wxoglCenterOnLocation = false
    var radarShowWpcFronts = false
    var radarSpotterSizeDefault = 4
    var radarAviationSizeDefault = 7
    var radarLocationDotSizeDefault = 8

    fun initRadarPreferences() {
        radarShowWpcFronts = getInitialPreference("RADAR_SHOW_WPC_FRONTS", "false")
        MyApplication.radarLocationUpdateInterval = getInitialPreference("RADAR_LOCATION_UPDATE_INTERVAL", 10)
        radarWarnings = getInitialPreference("COD_WARNINGS_DEFAULT", "false")
        locationDotFollowsGps = getInitialPreference("LOCDOT_FOLLOWS_GPS", "false")
        dualpaneshareposn = getInitialPreference("DUALPANE_SHARE_POSN", "true")
        radarSpotters = getInitialPreference("WXOGL_SPOTTERS", "false")
        radarSpottersLabel = getInitialPreference("WXOGL_SPOTTERS_LABEL", "false")
        radarObs = getInitialPreference("WXOGL_OBS", "false")
        radarObsWindbarbs = getInitialPreference("WXOGL_OBS_WINDBARBS", "false")
        radarSwo = getInitialPreference("RADAR_SHOW_SWO", "false")
        radarCities = getInitialPreference("COD_CITIES_DEFAULT", "")
        radarHw = getInitialPreference("COD_HW_DEFAULT", "true")
        radarLocDot = getInitialPreference("COD_LOCDOT_DEFAULT", "true")
        radarLakes = getInitialPreference("COD_LAKES_DEFAULT", "false")
        radarCounty = getInitialPreference("RADAR_SHOW_COUNTY", "true")
        radarWatMcd = getInitialPreference("RADAR_SHOW_WATCH", "false")
        radarMpd = getInitialPreference("RADAR_SHOW_MPD", "false")
        radarSti = getInitialPreference("RADAR_SHOW_STI", "false")
        radarHi = getInitialPreference("RADAR_SHOW_HI", "false")
        radarTvs = getInitialPreference("RADAR_SHOW_TVS", "false")
        radarHwEnhExt = getInitialPreference("RADAR_HW_ENH_EXT", "false")
        radarCamxBorders = getInitialPreference("RADAR_CAMX_BORDERS", "false")
        radarCountyLabels = getInitialPreference("RADAR_COUNTY_LABELS", "false")
        radarCountyHires = getInitialPreference("RADAR_COUNTY_HIRES", "false")
        radarStateHires = getInitialPreference("RADAR_STATE_HIRES", "false")
        radarIconsLevel2 = getInitialPreference("WXOGL_ICONS_LEVEL2", "false")
        radarShowLegend = getInitialPreference("RADAR_SHOW_LEGEND", "false")
        wxoglCenterOnLocation = getInitialPreference("RADAR_CENTER_ON_LOCATION", "false")
        drawToolSize = getInitialPreference("DRAWTOOL_SIZE", 4)
        if (UtilityUI.isTablet()) {
            radarSpotterSizeDefault = 2
            radarAviationSizeDefault = 3
            radarLocationDotSizeDefault = 4
        }
        radarObsExtZoom = getInitialPreference("RADAR_OBS_EXT_ZOOM", 7)
        radarSpotterSize = getInitialPreference("RADAR_SPOTTER_SIZE", radarSpotterSizeDefault)
        radarAviationSize = getInitialPreference("RADAR_AVIATION_SIZE", radarAviationSizeDefault)
        radarTextSize = getInitialPreference("RADAR_TEXT_SIZE", radarTextSizeDefault)
        radarLocdotSize = getInitialPreference("RADAR_LOCDOT_SIZE", radarLocationDotSizeDefault)
        radarHiSize = getInitialPreference("RADAR_HI_SIZE", 8)
        radarTvsSize = getInitialPreference("RADAR_TVS_SIZE", 8)
        radarWarnLineSize = getInitialPreference("RADAR_WARN_LINESIZE", radarWarnLineSizeDefault).toFloat()
        radarWatchMcdLineSize = getInitialPreference("RADAR_WATMCD_LINESIZE", radarWatchMcdLineSizeDefault).toFloat()
        radarStateLineSize = getInitialPreference("RADAR_STATE_LINESIZE", 2)
        radarCountyLineSize = getInitialPreference("RADAR_COUNTY_LINESIZE", 2)
        radarHwLineSize = getInitialPreference("RADAR_HW_LINESIZE", 2)
        radarHwExtLineSize = getInitialPreference("RADAR_HWEXT_LINESIZE", 2)
        radarLakeLineSize = getInitialPreference("RADAR_LAKE_LINESIZE", 2)
        radarGpsCircleLineSize = getInitialPreference("RADAR_GPSCIRCLE_LINESIZE", 5)
        radarStiLineSize = getInitialPreference("RADAR_STI_LINESIZE", 3)
        radarSwoLineSize = getInitialPreference("RADAR_SWO_LINESIZE", 3)
        radarWbLineSize = getInitialPreference("RADAR_WB_LINESIZE", 3)
        resetTimerOnRadarPolygons()
    }

    private fun resetTimerOnRadarPolygons() {
        UtilityDownloadMcd.timer.resetTimer()
        UtilityDownloadMpd.timer.resetTimer()
        UtilityDownloadWarnings.timer.resetTimer()
        UtilityDownloadWarnings.timerSevereDashboard.resetTimer()
        UtilityDownloadWatch.timer.resetTimer()
        UtilityMetar.timer.resetTimer()
        UtilitySpotter.timer.resetTimer()
        UtilitySwoDayOne.timer.resetTimer()
    }

    private fun getInitialPreference(pref: String, initValue: Int) = MyApplication.preferences.getInt(pref, initValue)

    private fun getInitialPreference(pref: String, initValue: Float) = MyApplication.preferences.getFloat(pref, initValue)

    private fun getInitialPreference(pref: String, initValue: String) = (MyApplication.preferences.getString(pref, initValue) ?: initValue).startsWith("t")
}
