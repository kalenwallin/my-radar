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
import android.graphics.Color
import joshuatee.wx.Extensions.isEven
import joshuatee.wx.Jni
import joshuatee.wx.objects.LatLon
import joshuatee.wx.objects.PolygonType
import joshuatee.wx.settings.RadarPreferences
import joshuatee.wx.settings.UtilityLocation
import joshuatee.wx.util.ProjectionNumbers
import joshuatee.wx.util.UtilityLog

class NexradRenderConstruct(val context: Context, val scaleLength: (Float) -> Float) {

    //
    // for types RadarGeometryTypeEnum
    //   initialize the ObjectOglBuffers object for things like color and size
    //
    // TODO FIXME force a way to regen color
    //
    fun geographic(buffers: ObjectOglBuffers, projectionNumbers: ProjectionNumbers, forceColorReset: Boolean = false) {
        if (!buffers.isInitialized) {
            buffers.count = RadarGeometry.dataByType[buffers.geotype]!!.count
            buffers.breakSize = 30000
            buffers.initialize(4 * buffers.count, 0, 3 * buffers.breakSize * 2, RadarGeometry.dataByType[buffers.geotype]!!.colorInt)
            // TODO FIXME should be?  3 * buffers.breakSize * 2
            if (RadarPreferences.useJni) {
                Jni.colorGen(buffers.colorBuffer, buffers.breakSize * 2, buffers.colorArray)
            } else {
                NexradDrawUtilities.colorGen(buffers.colorBuffer, buffers.breakSize * 2, buffers.colorArray)
            }
            buffers.isInitialized = true
        } else if (forceColorReset) {
            buffers.initializeColor(RadarGeometry.dataByType[buffers.geotype]!!.colorInt)
            buffers.setToPositionZero()
            buffers.breakSize = 30000
            if (RadarPreferences.useJni) {
                // TODO FIXME should be?  3 * buffers.breakSize * 2
                //Jni.colorGen(buffers.colorBuffer, buffers.breakSize * 2, buffers.colorArray)
                NexradDrawUtilities.colorGen(buffers.colorBuffer,  buffers.breakSize * 2, buffers.colorArray)
            } else {
                NexradDrawUtilities.colorGen(buffers.colorBuffer, buffers.breakSize * 2, buffers.colorArray)
            }
        }
        if (!RadarPreferences.useJni) {
            NexradDrawUtilities.genMercator(RadarGeometry.dataByType[buffers.geotype]!!.lineData, buffers.floatBuffer, projectionNumbers, buffers.count)
        } else {
            Jni.genMercato(
                    RadarGeometry.dataByType[buffers.geotype]!!.lineData,
                    buffers.floatBuffer,
                    projectionNumbers.xFloat,
                    projectionNumbers.yFloat,
                    projectionNumbers.xCenter.toFloat(),
                    projectionNumbers.yCenter.toFloat(),
                    projectionNumbers.oneDegreeScaleFactorFloat,
                    buffers.count
            )
        }
        buffers.setToPositionZero()
    }

    fun lines(buffers: ObjectOglBuffers, indexString: String, projectionNumbers: ProjectionNumbers) {
        buffers.isInitialized = false
        // FIXME TODO rename list to points
        var list = listOf<Double>()
        when (buffers.type) {
            PolygonType.MCD, PolygonType.MPD, PolygonType.WATCH, PolygonType.WATCH_TORNADO -> list = UtilityWatch.add(projectionNumbers, buffers.type).toList()
            PolygonType.STI -> list = WXGLNexradLevel3StormInfo.decodeAndPlot(context, indexString, projectionNumbers).toList()
            else -> if (buffers.warningType != null) {
                list = WXGLPolygonWarnings.add(projectionNumbers, buffers.warningType!!).toList()
            }
        }
        buffers.breakSize = 15000
        buffers.chunkCount = 1
        val totalBinsGeneric = list.size / 4
        var remainder = 0
        if (totalBinsGeneric < buffers.breakSize) {
            buffers.breakSize = totalBinsGeneric
            remainder = buffers.breakSize
        } else if (buffers.breakSize > 0) {
            buffers.chunkCount = totalBinsGeneric / buffers.breakSize
            remainder = totalBinsGeneric - buffers.breakSize * buffers.chunkCount
            buffers.chunkCount = buffers.chunkCount + 1
        }
        // FIXME need a better solution then this hack
        if (buffers.warningType == null) {
            buffers.initialize(4 * 4 * totalBinsGeneric, 0, 3 * 4 * totalBinsGeneric, buffers.type.color)
        } else {
            buffers.initialize(4 * 4 * totalBinsGeneric, 0, 3 * 4 * totalBinsGeneric, buffers.warningType!!.color)
        }
        if (RadarPreferences.useJni) {
            Jni.colorGen(buffers.colorBuffer, 4 * totalBinsGeneric, buffers.colorArray)
        } else {
            NexradDrawUtilities.colorGen(buffers.colorBuffer, 4 * totalBinsGeneric, buffers.colorArray)
        }
        var vList = 0
        (0 until buffers.chunkCount).forEach {
            if (it == buffers.chunkCount - 1) {
                buffers.breakSize = remainder
            }
            for (notUsed in 0 until buffers.breakSize) {
                if (list.size > (vList + 3)) {
                    buffers.putFloat(list[vList].toFloat())
                    buffers.putFloat(list[vList + 1].toFloat() * -1.0f)
                    buffers.putFloat(list[vList + 2].toFloat())
                    buffers.putFloat(list[vList + 3].toFloat() * -1.0f)
                    vList += 4
                }
            }
        }
        buffers.isInitialized = true
    }

    fun linesShort(buffers: ObjectOglBuffers, list: List<Double>) {
        val remainder: Int
        buffers.initialize(4 * 4 * list.size, 0, 3 * 4 * list.size, buffers.type.color)
        try {
            if (RadarPreferences.useJni) {
                Jni.colorGen(buffers.colorBuffer, 4 * list.size, buffers.colorArray)
            } else {
                NexradDrawUtilities.colorGen(buffers.colorBuffer, 4 * list.size, buffers.colorArray)
            }
        } catch (e: java.lang.Exception) { UtilityLog.handleException(e) }
        buffers.breakSize = 15000
        buffers.chunkCount = 1
        val totalBinsSti = list.size / 4
        if (totalBinsSti < buffers.breakSize) {
            buffers.breakSize = totalBinsSti
            remainder = buffers.breakSize
        } else {
            buffers.chunkCount = totalBinsSti / buffers.breakSize
            remainder = totalBinsSti - buffers.breakSize * buffers.chunkCount
            buffers.chunkCount += 1
        }
        var vList = 0
        (0 until buffers.chunkCount).forEach {
            if (it == buffers.chunkCount - 1) {
                buffers.breakSize = remainder
            }
            for (notUsed in 0 until buffers.breakSize) {
                buffers.putFloat(list[vList].toFloat())
                buffers.putFloat(list[vList + 1].toFloat() * -1.0f)
                buffers.putFloat(list[vList + 2].toFloat())
                buffers.putFloat(list[vList + 3].toFloat() * -1.0f)
                vList += 4
            }
        }
        buffers.isInitialized = true
    }

    // FIXME TODO future use for HI/TVS/Spotter
//    fun constructTrianglesGeneric(type: PolygonType) {
//        triangleBuffers[type]!!.lenInit = type.size
//        when (type) {
//            PolygonType.HI -> triangleBuffers[type]!!.setXYList(WXGLNexradLevel3HailIndex.decodeAndPlot(context, rid, indexString))
//            PolygonType.SPOTTER -> {
//                triangleBuffers[type]!!.isInitialized = false
//                triangleBuffers[type]!!.triangleCount = 6
//                UtilitySpotter.get(context)
//                triangleBuffers[type]!!.xList = UtilitySpotter.x
//                triangleBuffers[type]!!.yList = UtilitySpotter.y
//            }
//            PolygonType.TVS -> triangleBuffers[type]!!.setXYList(WXGLNexradLevel3TVS.decodeAndPlot(context, rid, indexString))
//            else -> {}
//        }
//        constructTriangles(triangleBuffers[type]!!)
//    }

    private fun triangles(buffers: ObjectOglBuffers, projectionNumbers: ProjectionNumbers) {
        buffers.count = buffers.xList.size
        val count = buffers.count * buffers.triangleCount
        when (buffers.type) {
            PolygonType.LOCDOT, PolygonType.SPOTTER -> buffers.initialize(24 * count, 12 * count, 9 * count, buffers.type.color)
            else -> buffers.initialize(4 * 6 * buffers.count, 4 * 3 * buffers.count, 9 * buffers.count, buffers.type.color)
        }
        buffers.lenInit = scaleLength(buffers.lenInit)
        buffers.draw(projectionNumbers)
        buffers.isInitialized = true
    }

    @Synchronized fun swoLines(swoBuffers: ObjectOglBuffers, projectionNumbers: ProjectionNumbers) {
        swoBuffers.isInitialized = false
        val hashSwo = UtilitySwoDayOne.polygonBy.toMap()
        var coordinates: DoubleArray
        val fSize = (0..4).filter { hashSwo[it] != null }.sumOf { hashSwo.getOrElse(it) { listOf() }.size }
        swoBuffers.breakSize = 15000
        swoBuffers.chunkCount = 1
        val totalBinsSwo = fSize / 4
        swoBuffers.initialize(4 * 4 * totalBinsSwo, 0, 3 * 2 * totalBinsSwo)
        if (totalBinsSwo < swoBuffers.breakSize) {
            swoBuffers.breakSize = totalBinsSwo
        } else {
            swoBuffers.chunkCount = totalBinsSwo / swoBuffers.breakSize
            swoBuffers.chunkCount = swoBuffers.chunkCount + 1
        }
        (0..4).forEach {
            if (hashSwo[it] != null) {
                for (j in hashSwo.getOrElse(it) { listOf() }.indices step 4) {
                    swoBuffers.putColor(Color.red(UtilitySwoDayOne.colors[it]).toByte())
                    swoBuffers.putColor(Color.green(UtilitySwoDayOne.colors[it]).toByte())
                    swoBuffers.putColor(Color.blue(UtilitySwoDayOne.colors[it]).toByte())
                    swoBuffers.putColor(Color.red(UtilitySwoDayOne.colors[it]).toByte())
                    swoBuffers.putColor(Color.green(UtilitySwoDayOne.colors[it]).toByte())
                    swoBuffers.putColor(Color.blue(UtilitySwoDayOne.colors[it]).toByte())
                    coordinates = UtilityCanvasProjection.computeMercatorNumbers(hashSwo.getOrElse(it) { listOf() }[j], (hashSwo.getOrElse(it) { listOf() }[j + 1] * -1.0f), projectionNumbers)
                    swoBuffers.putFloat(coordinates[0].toFloat())
                    swoBuffers.putFloat(coordinates[1].toFloat() * -1.0f)
                    coordinates = UtilityCanvasProjection.computeMercatorNumbers(hashSwo.getOrElse(it) { listOf() }[j + 2], (hashSwo.getOrElse(it) { listOf() }[j + 3] * -1.0f), projectionNumbers)
                    swoBuffers.putFloat(coordinates[0].toFloat())
                    swoBuffers.putFloat(coordinates[1].toFloat() * -1.0f)
                }
            }
        }
        swoBuffers.isInitialized = true
    }

    @Synchronized fun wpcFronts(
            wpcFrontBuffersList: MutableList<ObjectOglBuffers>,
            wpcFrontPaints: MutableList<Int>,
            projectionNumbers: ProjectionNumbers
    ) {
        wpcFrontBuffersList.clear()
        wpcFrontPaints.clear()
        var coordinates: DoubleArray
        val fronts = UtilityWpcFronts.fronts.toList()
        fronts.forEach { _ ->
            val buff = ObjectOglBuffers()
            buff.breakSize = 30000
            buff.chunkCount = 1
            wpcFrontBuffersList.add(buff)
        }
        fronts.indices.forEach { z ->
            val front = fronts[z]
            wpcFrontBuffersList[z].count = front.coordinates.size * 2
            wpcFrontBuffersList[z].initialize(4 * wpcFrontBuffersList[z].count, 0, 3 * wpcFrontBuffersList[z].count)
            wpcFrontBuffersList[z].isInitialized = true
            when (front.type) {
                FrontTypeEnum.COLD -> wpcFrontPaints.add(Color.rgb(0, 127, 255))
                FrontTypeEnum.WARM -> wpcFrontPaints.add(Color.rgb(255, 0, 0))
                FrontTypeEnum.STNRY -> wpcFrontPaints.add(Color.rgb(0, 127, 255))
                FrontTypeEnum.STNRY_WARM -> wpcFrontPaints.add(Color.rgb(255, 0, 0))
                FrontTypeEnum.OCFNT -> wpcFrontPaints.add(Color.rgb(255, 0, 255))
                FrontTypeEnum.TROF -> wpcFrontPaints.add(Color.rgb(254, 216, 177))
            }
            for (j in 0 until front.coordinates.size step 2) {
                if ( j < front.coordinates.size - 1) { // stationary front workaround
                    coordinates = UtilityCanvasProjection.computeMercatorNumbers(front.coordinates[j].lat, front.coordinates[j].lon, projectionNumbers)
                    wpcFrontBuffersList[z].putFloat(coordinates[0].toFloat())
                    wpcFrontBuffersList[z].putFloat((coordinates[1] * -1.0f).toFloat())
                    wpcFrontBuffersList[z].putColor(Color.red(wpcFrontPaints[z]).toByte())
                    wpcFrontBuffersList[z].putColor(Color.green(wpcFrontPaints[z]).toByte())
                    wpcFrontBuffersList[z].putColor(Color.blue(wpcFrontPaints[z]).toByte())
                    coordinates = UtilityCanvasProjection.computeMercatorNumbers(front.coordinates[j + 1].lat, front.coordinates[j + 1].lon, projectionNumbers)
                    wpcFrontBuffersList[z].putFloat(coordinates[0].toFloat())
                    wpcFrontBuffersList[z].putFloat((coordinates[1] * -1.0f).toFloat())
                    wpcFrontBuffersList[z].putColor(Color.red(wpcFrontPaints[z]).toByte())
                    wpcFrontBuffersList[z].putColor(Color.green(wpcFrontPaints[z]).toByte())
                    wpcFrontBuffersList[z].putColor(Color.blue(wpcFrontPaints[z]).toByte())
                }
            }
        }
    }

    fun locationDot(
            locXCurrent: Double,
            locYCurrent: Double,
            archiveMode: Boolean,
            locationDotBuffers: ObjectOglBuffers,
            latLonGps: LatLon,
            locCircleBuffers: ObjectOglBuffers,
            gpsLatLonTransformed: FloatArray,
            projectionNumbers: ProjectionNumbers,
    ) {
        var locationMarkers = mutableListOf<Double>()
        locationDotBuffers.lenInit = PolygonType.LOCDOT.size
        if (PolygonType.LOCDOT.pref) {
            locationMarkers = UtilityLocation.latLonAsDouble().toMutableList()
        }
        if (RadarPreferences.locationDotFollowsGps || archiveMode) {
            locationMarkers.add(locXCurrent)
            locationMarkers.add(locYCurrent * -1.0)
            latLonGps.lat = locXCurrent
            latLonGps.lon = locYCurrent * -1.0
        }
        locationDotBuffers.xList = locationMarkers.filterIndexed { index: Int, _: Double -> index.isEven() }.toDoubleArray()
        locationDotBuffers.yList = locationMarkers.filterIndexed { index: Int, _: Double -> !index.isEven() }.toDoubleArray()
        locationDotBuffers.triangleCount = 12
        triangles(locationDotBuffers, projectionNumbers)
        locCircleBuffers.triangleCount = 36
        locCircleBuffers.initialize(
                32 * locCircleBuffers.triangleCount,
                8 * locCircleBuffers.triangleCount,
                6 * locCircleBuffers.triangleCount,
                RadarPreferences.colorLocdot
        )
        if (RadarPreferences.useJni) {
            Jni.colorGen(locCircleBuffers.colorBuffer, 2 * locCircleBuffers.triangleCount, locCircleBuffers.colorArray)
        } else {
            NexradDrawUtilities.colorGen(locCircleBuffers.colorBuffer, 2 * locCircleBuffers.triangleCount, locCircleBuffers.colorArray)
        }
        if (RadarPreferences.locationDotFollowsGps) {
            locCircleBuffers.lenInit = locationDotBuffers.lenInit
            val gpsCoordinates = UtilityCanvasProjection.computeMercatorNumbers(latLonGps.lat, latLonGps.lon, projectionNumbers)
            gpsLatLonTransformed[0] = -1.0f * gpsCoordinates[0].toFloat()
            gpsLatLonTransformed[1] = gpsCoordinates[1].toFloat()
            NexradDrawUtilities.genCircleLocdot(locCircleBuffers, projectionNumbers, latLonGps.lat, latLonGps.lon)
        }
        locationDotBuffers.isInitialized = true
        locCircleBuffers.isInitialized = true
    }

    fun wBCircle(
            wbCircleBuffers: ObjectOglBuffers,
            paneNumber: Int,
            projectionNumbers: ProjectionNumbers
    ) {
        wbCircleBuffers.lenInit = PolygonType.WIND_BARB_CIRCLE.size
        wbCircleBuffers.xList = UtilityMetar.metarDataList[paneNumber].x
        wbCircleBuffers.yList = UtilityMetar.metarDataList[paneNumber].y
        wbCircleBuffers.colorIntArray = UtilityMetar.metarDataList[paneNumber].obsArrAviationColor
        wbCircleBuffers.count = wbCircleBuffers.xList.size
        wbCircleBuffers.triangleCount = 6
        val count = wbCircleBuffers.count * wbCircleBuffers.triangleCount
        wbCircleBuffers.initialize(24 * count, 12 * count, 9 * count)
        wbCircleBuffers.lenInit = scaleLength(wbCircleBuffers.lenInit)
        wbCircleBuffers.draw(projectionNumbers)
        wbCircleBuffers.isInitialized = true
    }

    fun tvs(rid: String, indexString: String, tvsBuffers: ObjectOglBuffers, projectionNumbers: ProjectionNumbers) {
        tvsBuffers.lenInit = PolygonType.TVS.size
        tvsBuffers.setXYList(WXGLNexradLevel3TVS.decodeAndPlot(context, rid, indexString))
        triangles(tvsBuffers, projectionNumbers)
    }

    fun hailIndex(rid: String, indexString: String, hiBuffers: ObjectOglBuffers, projectionNumbers: ProjectionNumbers) {
        hiBuffers.lenInit = PolygonType.HI.size
        hiBuffers.setXYList(WXGLNexradLevel3HailIndex.decodeAndPlot(context, rid, indexString))
        triangles(hiBuffers, projectionNumbers)
    }

    fun spotters(spotterBuffers: ObjectOglBuffers, projectionNumbers: ProjectionNumbers) {
        spotterBuffers.isInitialized = false
        spotterBuffers.lenInit = PolygonType.SPOTTER.size
        spotterBuffers.triangleCount = 6
        UtilitySpotter.get(context)
        spotterBuffers.xList = UtilitySpotter.x
        spotterBuffers.yList = UtilitySpotter.y
        triangles(spotterBuffers, projectionNumbers)
    }
}
