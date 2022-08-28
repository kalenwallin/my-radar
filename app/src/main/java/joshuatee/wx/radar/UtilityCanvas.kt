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

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Paint.Style
import joshuatee.wx.settings.Location
import joshuatee.wx.Extensions.*
import joshuatee.wx.common.RegExp
import joshuatee.wx.objects.*
import joshuatee.wx.settings.RadarPreferences
import joshuatee.wx.util.ProjectionNumbers
import joshuatee.wx.util.UtilityCities
import joshuatee.wx.util.UtilityLog
import joshuatee.wx.util.UtilityString
import java.nio.ByteBuffer

internal object UtilityCanvas {

    fun addWarnings(projectionType: ProjectionType, bitmap: Bitmap, projectionNumbers: ProjectionNumbers) {
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Style.STROKE
        val path = Path()
        val paintList = listOf(RadarPreferences.colorFfw, RadarPreferences.colorTstorm, RadarPreferences.colorTor)
        val dataList = listOf(
                ObjectPolygonWarning.polygonDataByType[PolygonWarningType.FlashFloodWarning]!!.getData(),
                ObjectPolygonWarning.polygonDataByType[PolygonWarningType.TornadoWarning]!!.getData(),
                ObjectPolygonWarning.polygonDataByType[PolygonWarningType.ThunderstormWarning]!!.getData(),
        )
        if (projectionType.needsCanvasShift) {
            canvas.translate(UtilityCanvasMain.xOffset, UtilityCanvasMain.yOffset)
        }
        paint.strokeWidth = projectionNumbers.polygonWidth.toFloat()
        dataList.forEachIndexed { index, it ->
            paint.color = paintList[index]
            val data = it.replace("\n", "").replace(" ", "")
            val warnings = UtilityString.parseColumnMutable(data, RegExp.warningLatLonPattern)
            val warningsFiltered = mutableListOf<String>()
            val vtecs = data.parseColumn(RegExp.warningVtecPattern)
            warnings.forEachIndexed { i, _ ->
                warnings[i] = warnings[i].replace("[", "").replace("]", "").replace(",", " ").replace("-", "")
                if (!(vtecs[i].startsWith("O.EXP") || vtecs[i].startsWith("O.CAN"))) {
                    warningsFiltered.add(warnings[i])
                }
            }
            canvasDrawWarnings(warningsFiltered, vtecs, canvas, path, paint, projectionNumbers)
        }
    }

    fun drawCitiesUS(projectionType: ProjectionType, bitmap: Bitmap, projectionNumbers: ProjectionNumbers, textSize: Int) {
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Style.FILL
        paint.strokeWidth = 1.0f
        paint.color = RadarPreferences.colorCity
        if (projectionType.needsCanvasShift) {
            canvas.translate(UtilityCanvasMain.xOffset, UtilityCanvasMain.yOffset)
        }
        if (projectionType.needsBlackPaint) {
            paint.color = Color.rgb(0, 0, 0)
        }
        paint.textSize = textSize.toFloat()
        UtilityCities.list.indices.forEach {
//            val coordinates = if (projectionType.isMercator) {
//                UtilityCanvasProjection.computeMercatorNumbers(UtilityCities.list[it].x, UtilityCities.list[it].y, projectionNumbers)
//            } else {
//                UtilityCanvasProjection.compute4326Numbers(UtilityCities.list[it].x, UtilityCities.list[it].y, projectionNumbers)
//            }
            val coordinates = UtilityCanvasProjection.computeMercatorNumbers(UtilityCities.list[it].x, UtilityCities.list[it].y, projectionNumbers)
            if (textSize > 0) {
                canvas.drawText(
                        RegExp.comma.split(UtilityCities.list[it].city)[0],
                        coordinates[0].toFloat() + 4,
                        coordinates[1].toFloat() - 4,
                        paint
                )
                canvas.drawCircle(coordinates[0].toFloat(), coordinates[1].toFloat(), 2.0f, paint)
            } else {
                canvas.drawCircle(coordinates[0].toFloat(), coordinates[1].toFloat(), 1.0f, paint)
            }
        }
    }

    fun addLocationDotForCurrentLocation(projectionType: ProjectionType, bitmap: Bitmap, projectionNumbers: ProjectionNumbers) {
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Style.FILL
        paint.strokeWidth = 1.0f
        paint.color = RadarPreferences.colorLocdot
        if (projectionType.needsCanvasShift) {
            canvas.translate(UtilityCanvasMain.xOffset, UtilityCanvasMain.yOffset)
        }
        val x = Location.x.toDoubleOrNull() ?: 0.0
        val y = Location.y.replace("-", "").toDoubleOrNull() ?: 0.0
//        val coordinates = if (projectionType.isMercator) {
//            UtilityCanvasProjection.computeMercatorNumbers(x, y, projectionNumbers)
//        } else {
//            UtilityCanvasProjection.compute4326Numbers(x, y, projectionNumbers)
//        }
        val coordinates = UtilityCanvasProjection.computeMercatorNumbers(x, y, projectionNumbers)
        paint.color = RadarPreferences.colorLocdot
        canvas.drawCircle(coordinates[0].toFloat(), coordinates[1].toFloat(), 2.0f, paint)
    }

    fun addMcd(projectionType: ProjectionType, bitmap: Bitmap, projectionNumbers: ProjectionNumbers, polygonType: PolygonType) {
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Style.STROKE
        paint.color = Color.rgb(255, 0, 0)
        val path = Path()
        if (projectionType.needsCanvasShift) {
            canvas.translate(UtilityCanvasMain.xOffset, UtilityCanvasMain.yOffset)
        }
        paint.strokeWidth = projectionNumbers.polygonWidth.toFloat()
        paint.color = polygonType.color
        // TODO FIXME refactor
        val prefToken = when (polygonType) {
            PolygonType.MCD -> ObjectPolygonWatch.polygonDataByType[PolygonType.MCD]!!.latLonList.value
            PolygonType.MPD -> ObjectPolygonWatch.polygonDataByType[PolygonType.MPD]!!.latLonList.value
            PolygonType.WATCH -> ObjectPolygonWatch.polygonDataByType[PolygonType.WATCH]!!.latLonList.value
            PolygonType.WATCH_TORNADO -> ObjectPolygonWatch.polygonDataByType[PolygonType.WATCH_TORNADO]!!.latLonList.value
            else -> ""
        }
        val list = prefToken.split(":").dropLastWhile { it.isEmpty() }
        canvasDrawMcd(list, canvas, path, paint, projectionNumbers)
    }

    private fun canvasDrawMcd(warnings: List<String>, canvas: Canvas, path: Path, paint: Paint, projectionNumbers: ProjectionNumbers) {
        warnings.forEach { warning ->
            val latLons = LatLon.parseStringToLatLons(warning, 1.0, false)
            path.reset()
            if (latLons.isNotEmpty()) {
//                val startCoordinates = if (isMercator) {
//                    UtilityCanvasProjection.computeMercatorNumbers(latLons[0], projectionNumbers)
//                } else {
//                    UtilityCanvasProjection.compute4326Numbers(latLons[0], projectionNumbers)
//                }
                val startCoordinates = UtilityCanvasProjection.computeMercatorNumbers(latLons[0], projectionNumbers)
                val firstX = startCoordinates[0]
                val firstY = startCoordinates[1]
                path.moveTo(firstX.toFloat(), firstY.toFloat())
                (1 until latLons.size).forEach { index ->
//                    val coordinates = if (isMercator) {
//                        UtilityCanvasProjection.computeMercatorNumbers(latLons[index], projectionNumbers)
//                    } else {
//                        UtilityCanvasProjection.compute4326Numbers(latLons[index], projectionNumbers)
//                    }
                    val coordinates = UtilityCanvasProjection.computeMercatorNumbers(latLons[index], projectionNumbers)
                    path.lineTo(coordinates[0].toFloat(), coordinates[1].toFloat())
                }
                path.lineTo(firstX.toFloat(), firstY.toFloat())
                canvas.drawPath(path, paint)
            }
        }
    }

    private fun canvasDrawWarnings(warnings: List<String>, vtecs: List<String>, canvas: Canvas, path: Path, paint: Paint, projectionNumbers: ProjectionNumbers) {
        warnings.forEachIndexed { polygonCount, warning ->
            if (vtecs.isNotEmpty() && vtecs.size > polygonCount && !vtecs[polygonCount].startsWith("0.EXP") && !vtecs[polygonCount].startsWith("0.CAN")) {
                val latLons = LatLon.parseStringToLatLons(warning)
                path.reset()
                if (latLons.isNotEmpty()) {
//                    val startCoordinates = if (isMercator) {
//                        UtilityCanvasProjection.computeMercatorNumbers(latLons[0], projectionNumbers)
//                    } else {
//                        UtilityCanvasProjection.compute4326Numbers(latLons[0], projectionNumbers)
//                    }
                    val startCoordinates = UtilityCanvasProjection.computeMercatorNumbers(latLons[0], projectionNumbers)
                    val firstX = startCoordinates[0].toFloat()
                    val firstY = startCoordinates[1].toFloat()
                    path.moveTo(firstX, firstY)
                    (1 until latLons.size).forEach { index ->
//                        val coordinates = if (isMercator) {
//                            UtilityCanvasProjection.computeMercatorNumbers(latLons[index], projectionNumbers)
//                        } else {
//                            UtilityCanvasProjection.compute4326Numbers(latLons[index], projectionNumbers)
//                        }
                        val coordinates = UtilityCanvasProjection.computeMercatorNumbers(latLons[index], projectionNumbers)
                        path.lineTo(coordinates[0].toFloat(), coordinates[1].toFloat())
                    }
                    path.lineTo(firstX, firstY)
                    canvas.drawPath(path, paint)
                }
            }
        }
    }

    fun drawGeometry(
            projectionType: ProjectionType,
            bitmap: Bitmap,
            radarSite: String,
            geographyType: RadarGeometryTypeEnum,
            genericByteBuffer: ByteBuffer
    ) {
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Style.STROKE
        paint.strokeWidth = (RadarGeometry.dataByType[geographyType]!!.lineSize / 2.0).toFloat()
        paint.color = RadarGeometry.dataByType[geographyType]!!.colorInt
        if (projectionType.needsCanvasShift) {
            canvas.translate(UtilityCanvasMain.xOffset, UtilityCanvasMain.yOffset)
        }
        val path = Path()
        val projectionNumbers = ProjectionNumbers(radarSite, projectionType)
        genericByteBuffer.position(0)
        try {
            val tmpBuffer = ByteBuffer.allocateDirect(genericByteBuffer.capacity())
//            if (projectionType.isMercator) {
//                UtilityCanvasProjection.computeMercatorFloatToBuffer(genericByteBuffer, tmpBuffer, projectionNumbers)
//            } else {
//                UtilityCanvasProjection.compute4326NumbersFloatToBuffer(genericByteBuffer, tmpBuffer, projectionNumbers)
//            }
            UtilityCanvasProjection.computeMercatorFloatToBuffer(genericByteBuffer, tmpBuffer, projectionNumbers)
            tmpBuffer.position(0)
            while (tmpBuffer.position() < tmpBuffer.capacity()) {
                path.moveTo(tmpBuffer.float, tmpBuffer.float)
                path.lineTo(tmpBuffer.float, tmpBuffer.float)
            }
            canvas.drawPath(path, paint)
        } catch (e: OutOfMemoryError) {
            UtilityLog.handleException(e)
        }
    }
}
