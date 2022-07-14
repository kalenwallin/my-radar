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

package joshuatee.wx.objects

import android.graphics.Color
import joshuatee.wx.MyApplication
import joshuatee.wx.settings.RadarPreferences

enum class PolygonType constructor(var color: Int, private val typeAsString: String, var pref: Boolean, var size: Float) {

    MCD(MyApplication.radarColorMcd, "MCD", RadarPreferences.radarWatMcd, RadarPreferences.radarWatchMcdLineSize),
    MPD(MyApplication.radarColorMpd, "MPD", RadarPreferences.radarMpd, RadarPreferences.radarWatchMcdLineSize),
    WATCH(MyApplication.radarColorTstormWatch, "WATCH", RadarPreferences.radarWatMcd, RadarPreferences.radarWatchMcdLineSize),
    WATCH_TORNADO(MyApplication.radarColorTorWatch, "WATCH_TORNADO", RadarPreferences.radarWatMcd, RadarPreferences.radarWatchMcdLineSize),
    TST(MyApplication.radarColorTstorm, "TST", RadarPreferences.radarWarnings, RadarPreferences.radarWarnLineSize),
    TOR(MyApplication.radarColorTor, "TOR", RadarPreferences.radarWarnings, RadarPreferences.radarWarnLineSize),
    FFW(MyApplication.radarColorFfw, "FFW", RadarPreferences.radarWarnings, RadarPreferences.radarWarnLineSize),
    SPOTTER(MyApplication.radarColorSpotter, "SPOTTER", RadarPreferences.radarSpotters, RadarPreferences.radarSpotterSize.toFloat()),
    SPOTTER_LABELS(MyApplication.radarColorSpotter, "SPOTTER_LABELS", RadarPreferences.radarSpottersLabel, 0.0f),
    WIND_BARB_GUSTS(Color.RED, "WIND_BARB_GUSTS", RadarPreferences.radarObsWindbarbs, RadarPreferences.radarWbLineSize.toFloat()),
    WIND_BARB(MyApplication.radarColorObsWindbarbs, "WIND_BARB", RadarPreferences.radarObsWindbarbs, RadarPreferences.radarWbLineSize.toFloat()),
    WIND_BARB_CIRCLE(MyApplication.radarColorObsWindbarbs, "WIND_BARB_CIRCLE", RadarPreferences.radarObsWindbarbs, RadarPreferences.radarAviationSize.toFloat()),
    LOCDOT(MyApplication.radarColorLocdot, "LOCDOT", RadarPreferences.radarLocDot, RadarPreferences.radarLocdotSize.toFloat()),
    STI(MyApplication.radarColorSti, "STI", RadarPreferences.radarSti, RadarPreferences.radarStiLineSize.toFloat()),
    TVS(MyApplication.radarColorTor, "TVS", RadarPreferences.radarTvs, RadarPreferences.radarTvsSize.toFloat()),
    HI(MyApplication.radarColorHi, "HI", RadarPreferences.radarHi, RadarPreferences.radarHiSize.toFloat()),
    OBS(MyApplication.radarColorObs, "OBS", RadarPreferences.radarObs, 0.0f),
    SWO(MyApplication.radarColorHi, "SWO", RadarPreferences.radarSwo, RadarPreferences.radarSwoLineSize.toFloat()),
    NONE(0, "", false, 0.0f);

    override fun toString() = typeAsString

    companion object {
        fun refresh() {
            MCD.pref = RadarPreferences.radarWatMcd
            MPD.pref = RadarPreferences.radarMpd
            WATCH.pref = RadarPreferences.radarWatMcd
            WATCH_TORNADO.pref = RadarPreferences.radarWatMcd
            TST.pref = RadarPreferences.radarWarnings
            TOR.pref = RadarPreferences.radarWarnings
            FFW.pref = RadarPreferences.radarWarnings
            SPOTTER.pref = RadarPreferences.radarSpotters
            SPOTTER_LABELS.pref = RadarPreferences.radarSpottersLabel
            WIND_BARB_GUSTS.pref = RadarPreferences.radarObsWindbarbs
            WIND_BARB_GUSTS.size = RadarPreferences.radarWbLineSize.toFloat()
            WIND_BARB.pref = RadarPreferences.radarObsWindbarbs
            WIND_BARB.size = RadarPreferences.radarWbLineSize.toFloat()
            WIND_BARB_CIRCLE.pref = RadarPreferences.radarObsWindbarbs
            LOCDOT.pref = RadarPreferences.radarLocDot
            STI.pref = RadarPreferences.radarSti
            TVS.pref = RadarPreferences.radarTvs
            HI.pref = RadarPreferences.radarHi
            OBS.pref = RadarPreferences.radarObs
            SWO.pref = RadarPreferences.radarSwo
            MCD.color = MyApplication.radarColorMcd
            MPD.color = MyApplication.radarColorMpd
            WATCH.color = MyApplication.radarColorTstormWatch
            WATCH_TORNADO.color = MyApplication.radarColorTorWatch
            TST.color = MyApplication.radarColorTstorm
            TOR.color = MyApplication.radarColorTor
            FFW.color = MyApplication.radarColorFfw
            SPOTTER.color = MyApplication.radarColorSpotter
            WIND_BARB_GUSTS.color = Color.RED
            WIND_BARB.color = MyApplication.radarColorObsWindbarbs
            WIND_BARB_CIRCLE.color = MyApplication.radarColorObsWindbarbs
            LOCDOT.color = MyApplication.radarColorLocdot
            STI.color = MyApplication.radarColorSti
            STI.size = RadarPreferences.radarStiLineSize.toFloat()
            TVS.color = MyApplication.radarColorTor
            HI.color = MyApplication.radarColorHi
            OBS.color = MyApplication.radarColorObs
            SWO.color = MyApplication.radarColorHi
            SWO.size = RadarPreferences.radarSwoLineSize.toFloat()
            MCD.size = RadarPreferences.radarWatchMcdLineSize
            MPD.size = RadarPreferences.radarWatchMcdLineSize
            WATCH.size = RadarPreferences.radarWatchMcdLineSize
            WATCH_TORNADO.size = RadarPreferences.radarWatchMcdLineSize
            TST.size = RadarPreferences.radarWarnLineSize
            TOR.size = RadarPreferences.radarWarnLineSize
            FFW.size = RadarPreferences.radarWarnLineSize
        }
    }
}
