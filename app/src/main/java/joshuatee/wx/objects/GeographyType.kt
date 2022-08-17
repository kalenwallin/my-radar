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

import joshuatee.wx.radar.RadarGeometry
import joshuatee.wx.settings.RadarPreferences
import java.nio.ByteBuffer

enum class GeographyType constructor(var count: Int, var color: Int, var pref: Boolean, var lineWidth: Float) {

    CA_LINES(
            RadarGeometry.caCnt,
            RadarPreferences.colorState,
            RadarPreferences.camxBorders,
            RadarPreferences.stateLineSize.toFloat()
    ),

    MX_LINES(
            RadarGeometry.mxCnt,
            RadarPreferences.colorState,
            RadarPreferences.camxBorders,
            RadarPreferences.stateLineSize.toFloat()
    ),

    STATE_LINES(
            RadarGeometry.countState,
            RadarPreferences.colorState,
            true,
            RadarPreferences.stateLineSize.toFloat()
    ),
    COUNTY_LINES(
            RadarGeometry.countCounty,
            RadarPreferences.colorCounty,
            RadarPreferences.county,
            RadarPreferences.countyLineSize.toFloat()
    ),
    LAKES(
            RadarGeometry.countLakes,
            RadarPreferences.colorLakes,
            RadarPreferences.lakes,
            RadarPreferences.lakeLineSize.toFloat()
    ),
    HIGHWAYS(
            RadarGeometry.countHw,
            RadarPreferences.colorHw,
            RadarPreferences.hw,
            RadarPreferences.hwLineSize.toFloat()
    ),
    HIGHWAYS_EXTENDED(
            RadarGeometry.countHwExt,
            RadarPreferences.colorHwExt,
            RadarPreferences.hwEnhExt,
            RadarPreferences.hwExtLineSize.toFloat()
    ),
    CITIES(0, RadarPreferences.colorCity, RadarPreferences.cities, 0.0f),
    COUNTY_LABELS(0, RadarPreferences.colorCountyLabels, RadarPreferences.countyLabels, 0.0f),
    NONE(0, 0, false, 0.0f);

    // FIXME refresh rest of values
    companion object {
        fun refresh() {
            STATE_LINES.count = RadarGeometry.countState
            CA_LINES.count = RadarGeometry.caCnt
            MX_LINES.count = RadarGeometry.mxCnt
            COUNTY_LINES.count = RadarGeometry.countCounty
            HIGHWAYS.count = RadarGeometry.countHw

            STATE_LINES.color = RadarPreferences.colorState
            CA_LINES.color = RadarPreferences.colorState
            MX_LINES.color = RadarPreferences.colorState
            COUNTY_LINES.color = RadarPreferences.colorCounty
            LAKES.color = RadarPreferences.colorLakes
            HIGHWAYS_EXTENDED.color = RadarPreferences.colorHwExt
            HIGHWAYS.color = RadarPreferences.colorHw

            STATE_LINES.pref = true
            CA_LINES.pref = RadarPreferences.camxBorders
            MX_LINES.pref = RadarPreferences.camxBorders
            COUNTY_LINES.pref = RadarPreferences.county
            LAKES.pref = RadarPreferences.lakes
            HIGHWAYS.pref = RadarPreferences.hw
            HIGHWAYS_EXTENDED.pref = RadarPreferences.hwEnhExt
            CITIES.pref = RadarPreferences.cities
            COUNTY_LABELS.pref = RadarPreferences.countyLabels

            STATE_LINES.lineWidth = RadarPreferences.stateLineSize.toFloat()
            CA_LINES.lineWidth = RadarPreferences.stateLineSize.toFloat()
            MX_LINES.lineWidth = RadarPreferences.stateLineSize.toFloat()
            COUNTY_LINES.lineWidth = RadarPreferences.countyLineSize.toFloat()
            LAKES.lineWidth = RadarPreferences.lakeLineSize.toFloat()
            HIGHWAYS.lineWidth = RadarPreferences.hwLineSize.toFloat()
            HIGHWAYS_EXTENDED.lineWidth = RadarPreferences.hwExtLineSize.toFloat()
        }
    }
}
