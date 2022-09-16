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
import joshuatee.wx.objects.PolygonType
import joshuatee.wx.objects.PolygonWarningType
import joshuatee.wx.settings.RadarPreferences

class NexradRenderData(val context: Context) {

    private val zoomToHideMiscFeatures = 0.5f

    val radarBuffers = ObjectOglRadarBuffers(context, RadarPreferences.nexradBackgroundColor)
    val geographicBuffers = mapOf(
            RadarGeometryTypeEnum.StateLines to ObjectOglBuffers(RadarGeometryTypeEnum.StateLines, 0.0f),
            RadarGeometryTypeEnum.CaLines to ObjectOglBuffers(RadarGeometryTypeEnum.CaLines, 0.0f),
            RadarGeometryTypeEnum.MxLines to ObjectOglBuffers(RadarGeometryTypeEnum.MxLines, 0.0f),
            RadarGeometryTypeEnum.CountyLines to ObjectOglBuffers(RadarGeometryTypeEnum.CountyLines, 0.75f),
            RadarGeometryTypeEnum.HwLines to ObjectOglBuffers(RadarGeometryTypeEnum.HwLines, 0.45f),
            RadarGeometryTypeEnum.HwExtLines to ObjectOglBuffers(RadarGeometryTypeEnum.HwExtLines, 3.00f),
            RadarGeometryTypeEnum.LakeLines to ObjectOglBuffers(RadarGeometryTypeEnum.LakeLines, zoomToHideMiscFeatures)
    )
    val swoBuffers = ObjectOglBuffers(PolygonType.SWO)
    var wpcFrontBuffersList = mutableListOf<ObjectOglBuffers>()
    var wpcFrontPaints = mutableListOf<Int>()

    val locationDotBuffers = ObjectOglBuffers(PolygonType.LOCDOT)
    val locCircleBuffers = ObjectOglBuffers()
    val wbCircleBuffers = ObjectOglBuffers(PolygonType.WIND_BARB_CIRCLE, zoomToHideMiscFeatures)
    val wbBuffers = ObjectOglBuffers(PolygonType.WIND_BARB, zoomToHideMiscFeatures)
    val wbGustsBuffers = ObjectOglBuffers(PolygonType.WIND_BARB_GUSTS, zoomToHideMiscFeatures)
    val spotterBuffers = ObjectOglBuffers(PolygonType.SPOTTER, zoomToHideMiscFeatures)
    val stiBuffers = ObjectOglBuffers(PolygonType.STI, zoomToHideMiscFeatures)
    val hiBuffers = ObjectOglBuffers(PolygonType.HI, zoomToHideMiscFeatures)
    val tvsBuffers = ObjectOglBuffers(PolygonType.TVS, zoomToHideMiscFeatures)
    val polygonBuffers = mapOf(
            PolygonType.WATCH to ObjectOglBuffers(PolygonType.WATCH),
            PolygonType.WATCH_TORNADO to ObjectOglBuffers(PolygonType.WATCH_TORNADO),
            PolygonType.MCD to ObjectOglBuffers(PolygonType.MCD),
            PolygonType.MPD to ObjectOglBuffers(PolygonType.MPD),
    )
    val warningBuffers = mutableMapOf<PolygonWarningType, ObjectOglBuffers>()

    // FIXME TODO FUTURE USE
//    val triangleBuffers = mapOf(
//            PolygonType.HI to ObjectOglBuffers(PolygonType.HI, zoomToHideMiscFeatures),
//            PolygonType.TVS to ObjectOglBuffers(PolygonType.TVS, zoomToHideMiscFeatures),
//            PolygonType.SPOTTER to ObjectOglBuffers(PolygonType.SPOTTER, zoomToHideMiscFeatures),
//    )

}
