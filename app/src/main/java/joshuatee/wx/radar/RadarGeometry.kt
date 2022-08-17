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
import joshuatee.wx.util.UtilityLog
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

object RadarGeometry {

    // radar geometry files are in: ./app/src/main/res/raw/
    // count values below are file size in bytes divided by 4 as these files contain binary packed floats
    // TODO FIXME lots of room for improvement including how it's structured and reading file size dynamically
    const val canadaResId = R.raw.ca
    const val mexicoResId = R.raw.mx
    const val caCnt = 161792
    const val mxCnt = 151552
//    private var countStateUs = 205748
    var countState = 205748
    var countHw = 862208
    const val countHwExt = 770048
    private const val hwExtFileResId = R.raw.hwv4ext
    const val countLakes = 503808
    var countCounty = 212992
    private var hwFileResId = R.raw.hwv4
    private const val lakesFileResId = R.raw.lakesv3
    private var countyFileResId = R.raw.county

//    var stateRelativeBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)
//    var hwRelativeBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)
//    var hwExtRelativeBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)
//    var lakesRelativeBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)
//    var countyRelativeBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)

    val dataByType = mutableMapOf(
            GeographyType.STATE_LINES to RadarGeomInfo(GeographyType.STATE_LINES),
            GeographyType.HIGHWAYS to RadarGeomInfo(GeographyType.HIGHWAYS),
            GeographyType.HIGHWAYS_EXTENDED to RadarGeomInfo(GeographyType.HIGHWAYS_EXTENDED),
            GeographyType.LAKES to RadarGeomInfo(GeographyType.LAKES),
            GeographyType.COUNTY_LINES to RadarGeomInfo(GeographyType.COUNTY_LINES),
            GeographyType.CA_LINES to RadarGeomInfo(GeographyType.CA_LINES),
            GeographyType.MX_LINES to RadarGeomInfo(GeographyType.MX_LINES),
    )

    val orderedTypes = listOf(
            GeographyType.COUNTY_LINES,
            GeographyType.STATE_LINES,
            GeographyType.CA_LINES,
            GeographyType.MX_LINES,
            GeographyType.HIGHWAYS,
            GeographyType.HIGHWAYS_EXTENDED,
            GeographyType.LAKES,
    )

    fun initialize(context: Context, type: GeographyType) {
        var stateLinesFileResId = R.raw.statev2
        countState = 205748
        if (RadarPreferences.stateHires) {
            stateLinesFileResId = R.raw.statev3
            countState = 1166552
//            countStateUs = 1166552
        }
//        if (RadarPreferences.camxBorders) {
//            countState += caCnt + mxCnt
//        }
        if (RadarPreferences.countyHires) {
            countyFileResId = R.raw.countyv2
            countCounty = 820852
        }
//        val fileIds = listOf(
//                lakesFileResId,
//                hwFileResId,
//                countyFileResId,
//                stateLinesFileResId,
//                canadaResId,
//                mexicoResId,
//                hwExtFileResId
//        )
//        val countArr = listOf(countLakes, countHw, countCounty, countStateUs, caCnt, mxCnt, countHwExt)
//        val prefArr = listOf(true, true, true, true, RadarPreferences.camxBorders, RadarPreferences.camxBorders, RadarPreferences.hwEnhExt)
        when (type) {
            GeographyType.STATE_LINES -> {
                dataByType[type]!!.buffer = ByteBuffer.allocateDirect(4 * countState)
                dataByType[type]!!.buffer.order(ByteOrder.nativeOrder())
                dataByType[type]!!.buffer.position(0)
                loadBuffer(context, stateLinesFileResId, dataByType[type]!!.buffer, countState, true)
            }
            GeographyType.CA_LINES -> {
                dataByType[type]!!.buffer = ByteBuffer.allocateDirect(4 * caCnt)
                dataByType[type]!!.buffer.order(ByteOrder.nativeOrder())
                dataByType[type]!!.buffer.position(0)
                loadBuffer(context, canadaResId, dataByType[type]!!.buffer, caCnt, RadarPreferences.camxBorders)
            }
            GeographyType.MX_LINES -> {
                dataByType[type]!!.buffer = ByteBuffer.allocateDirect(4 * mxCnt)
                dataByType[type]!!.buffer.order(ByteOrder.nativeOrder())
                dataByType[type]!!.buffer.position(0)
                loadBuffer(context, mexicoResId, dataByType[type]!!.buffer, mxCnt, RadarPreferences.camxBorders)
            }
            GeographyType.HIGHWAYS -> {
                dataByType[type]!!.buffer = ByteBuffer.allocateDirect(4 * countHw)
                dataByType[type]!!.buffer.order(ByteOrder.nativeOrder())
                dataByType[type]!!.buffer.position(0)
                loadBuffer(context, hwFileResId, dataByType[type]!!.buffer, countHw, true)
            }
            GeographyType.HIGHWAYS_EXTENDED -> {
                if (type.pref) {
                    dataByType[type]!!.buffer = ByteBuffer.allocateDirect(4 * countHwExt)
                    dataByType[type]!!.buffer.order(ByteOrder.nativeOrder())
                    dataByType[type]!!.buffer.position(0)
                }
                loadBuffer(context, hwExtFileResId, dataByType[type]!!.buffer, countHwExt, RadarPreferences.hwEnhExt)
            }
            GeographyType.LAKES -> {
                dataByType[type]!!.buffer = ByteBuffer.allocateDirect(4 * countLakes)
                dataByType[type]!!.buffer.order(ByteOrder.nativeOrder())
                dataByType[type]!!.buffer.position(0)
                loadBuffer(context, lakesFileResId, dataByType[type]!!.buffer, countLakes, true)
            }
            GeographyType.COUNTY_LINES -> {
                dataByType[type]!!.buffer = ByteBuffer.allocateDirect(4 * countCounty)
                dataByType[type]!!.buffer.order(ByteOrder.nativeOrder())
                dataByType[type]!!.buffer.position(0)
                loadBuffer(context, countyFileResId, dataByType[type]!!.buffer, countCounty, true)
            }
            else -> {}
        }
    }

    private fun loadBuffer(context: Context, fileID: Int, byteBuffer: ByteBuffer, count: Int, isEnabled: Boolean) {
        if (isEnabled) {
            try {
                val inputStream = context.resources.openRawResource(fileID)
                val dataInputStream = DataInputStream(BufferedInputStream(inputStream))
                repeat(count) {
                    byteBuffer.putFloat(dataInputStream.readFloat())
                }
                dataInputStream.close()
                inputStream.close()
            } catch (e: IOException) {
                UtilityLog.handleException(e)
            }
        }
    }
}

/*

from wxc2 (aka wxqt)

unordered_map<RadarGeometryTypeEnum, RadarGeomInfo> RadarGeometry::dataByType;

void RadarGeometry::initialize() {
    for (auto t : {
        StateLines,
        CountyLines,
        HwLines,
        HwExtLines,
        LakeLines,
        CaLines,
        MxLines,
    }) {
        dataByType[t] = RadarGeomInfo{t};
    }
}

 */
