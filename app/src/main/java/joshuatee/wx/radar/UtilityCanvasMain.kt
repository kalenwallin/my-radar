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
//import android.content.res.Resources
import android.graphics.Bitmap
//import joshuatee.wx.R
import joshuatee.wx.objects.PolygonType
import joshuatee.wx.objects.ProjectionType
import joshuatee.wx.settings.RadarPreferences
import joshuatee.wx.util.ProjectionNumbers
import joshuatee.wx.util.Utility
import joshuatee.wx.util.UtilityLog
//import java.io.BufferedInputStream
//import java.io.DataInputStream
//import java.io.IOException
import java.lang.Exception
//import java.nio.ByteBuffer
//import java.nio.ByteOrder

// TODO FIXME move into UtilityCanvas after 2022-11-30

object UtilityCanvasMain {

    var xOffset = 0.0f
    var yOffset = 0.0f

    fun setImageOffset(context: Context) {
        when (Utility.readPref(context, "WIDGET_NEXRAD_CENTER", "Center")) {
            "Center" -> {
                xOffset = 0.0f
                yOffset = 0.0f
            }
            "NW" -> {
                xOffset = -85.0f
                yOffset = -85.0f
            }
            "NE" -> {
                xOffset = 85.0f
                yOffset = -85.0f
            }
            "SW" -> {
                xOffset = -85.0f
                yOffset = 85.0f
            }
            "SE" -> {
                xOffset = 85.0f
                yOffset = 85.0f
            }
            "N" -> {
                xOffset = 0.0f
                yOffset = -85.0f
            }
            "E" -> {
                xOffset = 85.0f
                yOffset = 0.0f
            }
            "S" -> {
                xOffset = 0.0f
                yOffset = 85.0f
            }
            "W" -> {
                xOffset = -85.0f
                yOffset = 0.0f
            }
        }
    }

    fun addCanvasItems(
            context: Context,
            bitmapCanvas: Bitmap,
            projectionType: ProjectionType,
            radarSite: String,
            citySize: Int,
            isInteractive1: Boolean
    ) {
        val projectionNumbers = ProjectionNumbers(radarSite, projectionType)
        // if a widget or notification load the GEOM data in real-time
        // TODO FIXME changed 2022-08-28, after 3 months remove
//        val geometryData = //if (isInteractive) {
//            GeometryData(
//                    RadarGeometry.dataByType[RadarGeometryTypeEnum.HwLines]!!.lineData,
//                    RadarGeometry.dataByType[RadarGeometryTypeEnum.CountyLines]!!.lineData,
//                    RadarGeometry.dataByType[RadarGeometryTypeEnum.StateLines]!!.lineData,
//                    RadarGeometry.dataByType[RadarGeometryTypeEnum.LakeLines]!!.lineData
//            )
//        } else {
//            getLocalGeometryData(context)
//        }

        listOf(
                RadarGeometryTypeEnum.HwLines,
                RadarGeometryTypeEnum.CountyLines,
                RadarGeometryTypeEnum.StateLines,
                RadarGeometryTypeEnum.LakeLines
        ).forEach {
            UtilityCanvas.drawGeometry(
                projectionType,
                bitmapCanvas,
                radarSite,
                it, RadarGeometry.dataByType[it]!!.lineData
            )
        }
//        if (RadarGeometry.dataByType[RadarGeometryTypeEnum.HwLines]!!.isEnabled) {
//            UtilityCanvas.drawGeometry(
//                    projectionType,
//                    bitmapCanvas,
//                    radarSite,
//                    RadarGeometryTypeEnum.HwLines,
//                    geometryData.highways
//            )
//        }
//        if (RadarGeometry.dataByType[RadarGeometryTypeEnum.CountyLines]!!.isEnabled) {
//            UtilityCanvas.drawGeometry(
//                    projectionType,
//                    bitmapCanvas,
//                    radarSite,
//                    RadarGeometryTypeEnum.CountyLines,
//                    geometryData.counties
//            )
//        }
//        UtilityCanvas.drawGeometry(
//                projectionType,
//                bitmapCanvas,
//                radarSite,
//                RadarGeometryTypeEnum.StateLines,
//                geometryData.stateLines
//        )
//        if (RadarGeometry.dataByType[RadarGeometryTypeEnum.LakeLines]!!.isEnabled) {
//            UtilityCanvas.drawGeometry(
//                    projectionType,
//                    bitmapCanvas,
//                    radarSite,
//                    RadarGeometryTypeEnum.LakeLines,
//                    geometryData.lakes
//            )
//        }
//

        if (PolygonType.LOCDOT.pref) {
            UtilityCanvas.addLocationDotForCurrentLocation(projectionType, bitmapCanvas, projectionNumbers)
        }
        if (PolygonType.WIND_BARB.pref) {
            UtilityCanvasWindbarbs.draw(context, projectionType, bitmapCanvas, radarSite, true, 5)
            UtilityCanvasWindbarbs.draw(context, projectionType, bitmapCanvas, radarSite, false, 5)
        }
        if (PolygonType.STI.pref) {
            try {
                UtilityCanvasStormInfo.drawNexRadStormMotion(context, projectionType, bitmapCanvas, radarSite)
            } catch (e: Exception) {
                UtilityLog.handleException(e)
            }
        }
        if (PolygonType.MCD.pref) {
            arrayOf(PolygonType.MCD, PolygonType.WATCH, PolygonType.WATCH_TORNADO).forEach {
                UtilityCanvas.addMcd(projectionType, bitmapCanvas, projectionNumbers, it)
            }
        }
        if (PolygonType.MPD.pref) {
            UtilityCanvas.addMcd(projectionType, bitmapCanvas, projectionNumbers, PolygonType.MPD)
        }
        if (PolygonType.TST.pref) {
            UtilityCanvas.addWarnings(projectionType, bitmapCanvas, projectionNumbers)
        }
        if (RadarPreferences.cities) {
            UtilityCanvas.drawCitiesUS(projectionType, bitmapCanvas, projectionNumbers, citySize)
        }
    }

//    private fun getLocalGeometryData(context: Context): GeometryData {
//        val canadaResId = R.raw.ca
//        val mexicoResId = R.raw.mx
//        val caCnt = 161792
//        val mxCnt = 151552
//        val stateLinesFileResId = R.raw.statev2
//        var stateRelativeBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)
//        val countState = 200000 // v3 205748
//        var hwRelativeBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)
//        val countHw = 862208 // on disk size 3448832 yields  862208
//        val hwExtRelativeBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)
//        val countHwExt = 770048 // on disk 3080192 yields 770048
//        val hwExtFileResId = R.raw.hwv4ext // 2016_04_06
//        var lakesRelativeBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)
//        val countLakes = 503808 // was 14336 + 489476
//        var countyRelativeBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)
//        val countCounty = 212992 // file on disk is 851968, should be
//        val hwFileResId = R.raw.hwv4
//        val lakesFileResId = R.raw.lakesv3
//        val countyFileResId = R.raw.county
//        val fileIds = listOf(
//                lakesFileResId,
//                hwFileResId,
//                countyFileResId,
//                stateLinesFileResId,
//                canadaResId,
//                mexicoResId,
//                hwExtFileResId
//        )
//        val countArr = listOf(countLakes, countHw, countCounty, countState, caCnt, mxCnt, countHwExt)
//        try {
//            for (type in listOf(
//                    RadarGeometryTypeEnum.HwLines,
//                    RadarGeometryTypeEnum.CountyLines,
//                    RadarGeometryTypeEnum.StateLines,
//                    RadarGeometryTypeEnum.LakeLines
//            )) {
//                when (type) {
//                    RadarGeometryTypeEnum.StateLines -> {
//                        stateRelativeBuffer = ByteBuffer.allocateDirect(4 * countState)
//                        stateRelativeBuffer.order(ByteOrder.nativeOrder())
//                        stateRelativeBuffer.position(0)
//                        listOf(3).forEach {
//                            loadBuffer(context.resources, fileIds[it], stateRelativeBuffer, countArr[it])
//                        }
//                    }
//                    RadarGeometryTypeEnum.HwLines -> {
//                        hwRelativeBuffer = ByteBuffer.allocateDirect(4 * countHw)
//                        hwRelativeBuffer.order(ByteOrder.nativeOrder())
//                        hwRelativeBuffer.position(0)
//                        for (s in intArrayOf(1)) {
//                            loadBuffer(context.resources, fileIds[s], hwRelativeBuffer, countArr[s])
//                        }
//                    }
//                    RadarGeometryTypeEnum.HwExtLines -> {
//                        for (s in intArrayOf(6)) {
//                            loadBuffer(context.resources, fileIds[s], hwExtRelativeBuffer, countArr[s])
//                        }
//                    }
//                    RadarGeometryTypeEnum.LakeLines -> {
//                        lakesRelativeBuffer = ByteBuffer.allocateDirect(4 * countLakes)
//                        lakesRelativeBuffer.order(ByteOrder.nativeOrder())
//                        lakesRelativeBuffer.position(0)
//                        val s = 0
//                        loadBuffer(context.resources, fileIds[s], lakesRelativeBuffer, countArr[s])
//                    }
//                    RadarGeometryTypeEnum.CountyLines -> {
//                        countyRelativeBuffer = ByteBuffer.allocateDirect(4 * countCounty)
//                        countyRelativeBuffer.order(ByteOrder.nativeOrder())
//                        countyRelativeBuffer.position(0)
//                        val s = 2
//                        loadBuffer(context.resources, fileIds[s], countyRelativeBuffer, countArr[s])
//                    }
//                    else -> {}
//                }
//            }
//        } catch (e: OutOfMemoryError) {
//            UtilityLog.handleException(e)
//        }
//        return GeometryData(hwRelativeBuffer, countyRelativeBuffer, stateRelativeBuffer, lakesRelativeBuffer)
//    }

//    private fun loadBuffer(resources: Resources, fileId: Int, byteBuffer: ByteBuffer, count: Int) {
//        try {
//            val inputStream = resources.openRawResource(fileId)
//            val dataInputStream = DataInputStream(BufferedInputStream(inputStream))
//            repeat(count) {
//                byteBuffer.putFloat(dataInputStream.readFloat())
//            }
//            dataInputStream.close()
//            inputStream.close()
//        } catch (e: IOException) {
//            UtilityLog.handleException(e)
//        }
//    }
}
