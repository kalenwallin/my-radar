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

package joshuatee.wx.radar

import android.content.Context
import joshuatee.wx.MyApplication
import joshuatee.wx.R
import joshuatee.wx.objects.GeographyType
import joshuatee.wx.util.UtilityLog
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

object RadarGeometry {

    // TODO FIXME move resid/count/buffer from MyApp here
    // TODO FIXME rename to initialize
    fun initRadarGeometryByType(context: Context, type: GeographyType) {
//        if (!MyApplication.radarHwEnh) {
//            MyApplication.hwFileResId = R.raw.hw
//            MyApplication.countHw = 112640
//        }
        var stateLinesFileResId = R.raw.statev2
        MyApplication.countState = 205748
        if (MyApplication.radarStateHires) {
            stateLinesFileResId = R.raw.statev3
            MyApplication.countState = 1166552
        }
        if (MyApplication.radarCamxBorders) MyApplication.countState += MyApplication.caCnt + MyApplication.mxCnt
        if (MyApplication.radarCountyHires) {
            MyApplication.countyFileResId = R.raw.countyv2
            MyApplication.countCounty = 820852
        }
        val fileIds = listOf(
                MyApplication.lakesFileResId,
                MyApplication.hwFileResId,
                MyApplication.countyFileResId,
                stateLinesFileResId,
                MyApplication.canadaResId,
                MyApplication.mexicoResId,
                MyApplication.hwExtFileResId
        )
        val countArr = listOf(MyApplication.countLakes, MyApplication.countHw, MyApplication.countCounty, MyApplication.countState, MyApplication.caCnt, MyApplication.mxCnt, MyApplication.countHwExt)
        val prefArr = listOf(true, true, true, true, MyApplication.radarCamxBorders, MyApplication.radarCamxBorders, MyApplication.radarHwEnhExt)
        when (type) {
            GeographyType.STATE_LINES -> {
                MyApplication.stateRelativeBuffer = ByteBuffer.allocateDirect(4 * MyApplication.countState)
                MyApplication.stateRelativeBuffer.order(ByteOrder.nativeOrder())
                MyApplication.stateRelativeBuffer.position(0)
                listOf(3, 4, 5).forEach { loadBuffer(context, fileIds[it], MyApplication.stateRelativeBuffer, countArr[it], prefArr[it]) }
            }
            GeographyType.HIGHWAYS -> {
                MyApplication.hwRelativeBuffer = ByteBuffer.allocateDirect(4 * MyApplication.countHw)
                MyApplication.hwRelativeBuffer.order(ByteOrder.nativeOrder())
                MyApplication.hwRelativeBuffer.position(0)
                for (s in intArrayOf(1)) {
                    loadBuffer(context, fileIds[s], MyApplication.hwRelativeBuffer, countArr[s], prefArr[s])
                }
            }
            GeographyType.HIGHWAYS_EXTENDED -> {
                if (MyApplication.radarHwEnhExt) {
                    MyApplication.hwExtRelativeBuffer = ByteBuffer.allocateDirect(4 * MyApplication.countHwExt)
                    MyApplication.hwExtRelativeBuffer.order(ByteOrder.nativeOrder())
                    MyApplication.hwExtRelativeBuffer.position(0)
                }
                for (s in intArrayOf(6)) {
                    loadBuffer(context, fileIds[s], MyApplication.hwExtRelativeBuffer, countArr[s], prefArr[s])
                }
            }
            GeographyType.LAKES -> {
                MyApplication.lakesRelativeBuffer = ByteBuffer.allocateDirect(4 * MyApplication.countLakes)
                MyApplication.lakesRelativeBuffer.order(ByteOrder.nativeOrder())
                MyApplication.lakesRelativeBuffer.position(0)
                val s = 0
                loadBuffer(context, fileIds[s], MyApplication.lakesRelativeBuffer, countArr[s], prefArr[s])
            }
            GeographyType.COUNTY_LINES -> {
                MyApplication.countyRelativeBuffer = ByteBuffer.allocateDirect(4 * MyApplication.countCounty)
                MyApplication.countyRelativeBuffer.order(ByteOrder.nativeOrder())
                MyApplication.countyRelativeBuffer.position(0)
                val s = 2
                loadBuffer(context, fileIds[s], MyApplication.countyRelativeBuffer, countArr[s], prefArr[s])
            }
            else -> {}
        }
    }

    private fun loadBuffer(context: Context, fileID: Int, byteBuffer: ByteBuffer, count: Int, isEnabled: Boolean) {
        if (isEnabled) {
            try {
                val inputStream = context.resources.openRawResource(fileID)
                val dataInputStream = DataInputStream(BufferedInputStream(inputStream))
                for (index in 0 until count) {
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
