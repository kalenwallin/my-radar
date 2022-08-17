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

import joshuatee.wx.settings.RadarPreferences

enum class GeographyType constructor(var color1: Int, var pref1: Boolean) {

//    CA_LINES(
//            RadarPreferences.colorState,
//            RadarPreferences.camxBorders,
//    ),
//
//    MX_LINES(
//            RadarPreferences.colorState,
//            RadarPreferences.camxBorders,
//    ),
//
//    STATE_LINES(
//            RadarPreferences.colorState,
//            true,
//    ),
//    COUNTY_LINES(
//            RadarPreferences.colorCounty,
//            RadarPreferences.county,
//    ),
//    LAKES(
//            RadarPreferences.colorLakes,
//            RadarPreferences.lakes,
//    ),
//    HIGHWAYS(
//            RadarPreferences.colorHw,
//            RadarPreferences.hw,
//    ),
//    HIGHWAYS_EXTENDED(
//            RadarPreferences.colorHwExt,
//            RadarPreferences.hwEnhExt,
//    ),
    CITIES(RadarPreferences.colorCity, RadarPreferences.cities),
    COUNTY_LABELS(RadarPreferences.colorCountyLabels, RadarPreferences.countyLabels),
    NONE(0, false);

    // FIXME refresh rest of values
    companion object {
        fun refresh() {

//            STATE_LINES.color1 = RadarPreferences.colorState
//            CA_LINES.color1 = RadarPreferences.colorState
//            MX_LINES.color1 = RadarPreferences.colorState
//            COUNTY_LINES.color1 = RadarPreferences.colorCounty
//            LAKES.color1 = RadarPreferences.colorLakes
//            HIGHWAYS_EXTENDED.color1 = RadarPreferences.colorHwExt
//            HIGHWAYS.color1 = RadarPreferences.colorHw
//
//            STATE_LINES.pref1 = true
//            CA_LINES.pref1 = RadarPreferences.camxBorders
//            MX_LINES.pref1 = RadarPreferences.camxBorders
//            COUNTY_LINES.pref1 = RadarPreferences.county
//            LAKES.pref1 = RadarPreferences.lakes
//            HIGHWAYS.pref1 = RadarPreferences.hw
//            HIGHWAYS_EXTENDED.pref1 = RadarPreferences.hwEnhExt
            CITIES.pref1 = RadarPreferences.cities
            COUNTY_LABELS.pref1 = RadarPreferences.countyLabels
        }
    }
}
