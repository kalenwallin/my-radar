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

package joshuatee.wx.radar

import android.content.Context
import joshuatee.wx.R
import joshuatee.wx.objects.GeographyType
import joshuatee.wx.settings.RadarPreferences

object RadarGeometry {

    val dataByType = mutableMapOf<GeographyType, RadarGeomInfo>()
//            GeographyType.STATE_LINES to RadarGeomInfo(GeographyType.STATE_LINES),
//            GeographyType.HIGHWAYS to RadarGeomInfo(GeographyType.HIGHWAYS),
//            GeographyType.HIGHWAYS_EXTENDED to RadarGeomInfo(GeographyType.HIGHWAYS_EXTENDED),
//            GeographyType.LAKES to RadarGeomInfo(GeographyType.LAKES),
//            GeographyType.COUNTY_LINES to RadarGeomInfo(GeographyType.COUNTY_LINES),
//            GeographyType.CA_LINES to RadarGeomInfo(GeographyType.CA_LINES),
//            GeographyType.MX_LINES to RadarGeomInfo(GeographyType.MX_LINES),

    val orderedTypes = listOf(
            GeographyType.COUNTY_LINES,
            GeographyType.STATE_LINES,
            GeographyType.CA_LINES,
            GeographyType.MX_LINES,
            GeographyType.HIGHWAYS,
            GeographyType.HIGHWAYS_EXTENDED,
            GeographyType.LAKES,
    )

    fun initialize(context: Context) {

        orderedTypes.forEach {
            dataByType[it] = RadarGeomInfo(context, it)
        }

        if (RadarPreferences.stateHires) {
            dataByType[GeographyType.STATE_LINES]!!.count = 1166552
            dataByType[GeographyType.STATE_LINES]!!.fileId = R.raw.statev3
        }
        if (RadarPreferences.countyHires) {
            dataByType[GeographyType.COUNTY_LINES]!!.count = 820852
            dataByType[GeographyType.COUNTY_LINES]!!.fileId = R.raw.countyv2
        }

        orderedTypes.forEach {
            when (it) {
                GeographyType.STATE_LINES -> dataByType[it]!!.loadData(context, true)
                GeographyType.CA_LINES -> dataByType[it]!!.loadData(context, RadarPreferences.camxBorders)
                GeographyType.MX_LINES -> dataByType[it]!!.loadData(context, RadarPreferences.camxBorders)
                GeographyType.HIGHWAYS -> dataByType[it]!!.loadData(context, true)
                GeographyType.HIGHWAYS_EXTENDED -> dataByType[it]!!.loadData(context, RadarPreferences.hwEnhExt)
                GeographyType.LAKES -> dataByType[it]!!.loadData(context, true)
                GeographyType.COUNTY_LINES -> dataByType[it]!!.loadData(context, true)
                else -> {}
            }
        }
    }

    fun updateConfig() {
        dataByType.values.forEach {
            it.update()
        }
    }

//    fun reloadBuffer(type: GeographyType) {
//        dataByType[it] = RadarGeomInfo(context, it)
//    }
}
