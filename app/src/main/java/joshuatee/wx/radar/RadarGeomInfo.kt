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
import joshuatee.wx.R
import joshuatee.wx.util.Utility
import joshuatee.wx.util.UtilityLog
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RadarGeomInfo(val context: Context, private val type: RadarGeometryTypeEnum) {

    // radar geometry files are in: ./app/src/main/res/raw/
    // count values below are file size in bytes divided by 4 as these files contain binary packed floats

    var isEnabled = Utility.readPref(prefToken[type]!!, defaultPref[type]!!).startsWith("t")
    private val lineSizeDefault = 2
    var lineSize = Utility.readPrefInt(context, prefTokenLineSize[type]!!, lineSizeDefault).toFloat()
    var colorInt = Utility.readPrefInt(context, prefTokenColorInt[type]!!, prefTokenColorIntDefault[type]!!)
    var lineData: ByteBuffer = ByteBuffer.allocateDirect(0)
    var count = typeToCount[type]!!
    var fileId = typeToFileName[type]!!

    fun update() {
        UtilityLog.d("WXRADAR", type.toString() + " updateConfig")
        isEnabled = Utility.readPref(prefToken[type]!!, defaultPref[type]!!).startsWith("t")
        lineSize = Utility.readPrefInt(context, prefTokenLineSize[type]!!, lineSizeDefault).toFloat()
        colorInt = Utility.readPrefInt(context, prefTokenColorInt[type]!!, prefTokenColorIntDefault[type]!!)
    }

    private fun initBuffer() {
        lineData = ByteBuffer.allocateDirect(4 * count)
        lineData.order(ByteOrder.nativeOrder())
        lineData.position(0)
    }

    fun loadData(context: Context, isEnabled: Boolean) {
        initBuffer()
        if (isEnabled) {
            try {
                val inputStream = context.resources.openRawResource(fileId)
                val dataInputStream = DataInputStream(BufferedInputStream(inputStream))
                repeat(count) {
                    lineData.putFloat(dataInputStream.readFloat())
                }
                dataInputStream.close()
                inputStream.close()
            } catch (e: IOException) {
                UtilityLog.handleException(e)
            }
        }
    }

    companion object {
        val typeToCount = mapOf(
                RadarGeometryTypeEnum.CA_LINES to 161792,
                RadarGeometryTypeEnum.MX_LINES to 151552,
                RadarGeometryTypeEnum.STATE_LINES to 205748,
                RadarGeometryTypeEnum.COUNTY_LINES to 212992,
                RadarGeometryTypeEnum.HIGHWAYS to 862208,
                RadarGeometryTypeEnum.HIGHWAYS_EXTENDED to 770048,
                RadarGeometryTypeEnum.LAKES to 503808,
        )

        val typeToFileName = mapOf(
                RadarGeometryTypeEnum.CA_LINES to R.raw.ca,
                RadarGeometryTypeEnum.MX_LINES to R.raw.mx,
                RadarGeometryTypeEnum.STATE_LINES to R.raw.statev2,
                RadarGeometryTypeEnum.COUNTY_LINES to R.raw.county,
                RadarGeometryTypeEnum.HIGHWAYS to R.raw.hwv4,
                RadarGeometryTypeEnum.HIGHWAYS_EXTENDED to R.raw.hwv4ext,
                RadarGeometryTypeEnum.LAKES to R.raw.lakesv3,
        )

        val prefToken = mapOf(
                RadarGeometryTypeEnum.CA_LINES to "RADAR_CAMX_BORDERS",
                RadarGeometryTypeEnum.MX_LINES to "RADAR_CAMX_BORDERS",
                RadarGeometryTypeEnum.STATE_LINES to "RADAR_SHOW_STATELINES",
                RadarGeometryTypeEnum.COUNTY_LINES to "RADAR_SHOW_COUNTY",
                RadarGeometryTypeEnum.HIGHWAYS to "COD_HW_DEFAULT",
                RadarGeometryTypeEnum.HIGHWAYS_EXTENDED to "RADAR_HW_ENH_EXT",
                RadarGeometryTypeEnum.LAKES to "COD_LAKES_DEFAULT",
        )

        val defaultPref = mapOf(
                RadarGeometryTypeEnum.CA_LINES to "false",
                RadarGeometryTypeEnum.MX_LINES to "false",
                RadarGeometryTypeEnum.STATE_LINES to "true",
                RadarGeometryTypeEnum.COUNTY_LINES to "true",
                RadarGeometryTypeEnum.HIGHWAYS to "true",
                RadarGeometryTypeEnum.HIGHWAYS_EXTENDED to "false",
                RadarGeometryTypeEnum.LAKES to "false",
        )

        // TODO FIXME no separate config for CAMX
        val prefTokenLineSize = mapOf(
                RadarGeometryTypeEnum.CA_LINES to "RADAR_STATE_LINESIZE",
                RadarGeometryTypeEnum.MX_LINES to "RADAR_STATE_LINESIZE",
                RadarGeometryTypeEnum.STATE_LINES to "RADAR_STATE_LINESIZE",
                RadarGeometryTypeEnum.COUNTY_LINES to "RADAR_COUNTY_LINESIZE",
                RadarGeometryTypeEnum.HIGHWAYS to "RADAR_HW_LINESIZE",
                RadarGeometryTypeEnum.HIGHWAYS_EXTENDED to "RADAR_HWEXT_LINESIZE",
                RadarGeometryTypeEnum.LAKES to "RADAR_LAKE_LINESIZE",
        )

        val prefTokenColorInt = mapOf(
                RadarGeometryTypeEnum.CA_LINES to "RADAR_COLOR_STATE",
                RadarGeometryTypeEnum.MX_LINES to "RADAR_COLOR_STATE",
                RadarGeometryTypeEnum.STATE_LINES to "RADAR_COLOR_STATE",
                RadarGeometryTypeEnum.COUNTY_LINES to "RADAR_COLOR_COUNTY",
                RadarGeometryTypeEnum.HIGHWAYS to "RADAR_COLOR_HW",
                RadarGeometryTypeEnum.HIGHWAYS_EXTENDED to "RADAR_COLOR_HW_EXT",
                RadarGeometryTypeEnum.LAKES to "RADAR_COLOR_LAKES",
        )

        val prefTokenColorIntDefault = mapOf(
                RadarGeometryTypeEnum.CA_LINES to Color.rgb(255, 255, 255),
                RadarGeometryTypeEnum.MX_LINES to Color.rgb(255, 255, 255),
                RadarGeometryTypeEnum.STATE_LINES to Color.rgb(255, 255, 255),
                RadarGeometryTypeEnum.COUNTY_LINES to Color.rgb(75, 75, 75),
                RadarGeometryTypeEnum.HIGHWAYS to Color.rgb(135, 135, 135),
                RadarGeometryTypeEnum.HIGHWAYS_EXTENDED to Color.rgb(91, 91, 91),
                RadarGeometryTypeEnum.LAKES to Color.rgb(0, 0, 255),
        )
    }
}

/*
from wxc2 (aka wxqt)

RadarGeomInfo::RadarGeomInfo(RadarGeometryTypeEnum type)
: isEnabled{ WString::startsWith(Utility::readPref(prefToken.at(type), defaultPref.at(type)), "t") }
{
    if (isEnabled) {
        loadData(typeToFileName.at(type), lineData);
        // colorInt = Utility::readPrefInt(prefTokenColorInt.at(type), prefTokenColorIntDefault.at(type));
        // qcolor = Color::intToQColor(colorInt);
        // lineSize = Utility::readPrefInt(prefTokenLineSize.at(type), lineSizeDefault) / lineFactor;
    } else {
        lineData.clear();
    }
    colorInt = Utility::readPrefInt(prefTokenColorInt.at(type), prefTokenColorIntDefault.at(type));
    qcolor = Color::intToQColor(colorInt);
    lineSize = Utility::readPrefInt(prefTokenLineSize.at(type), lineSizeDefault) / lineFactor;
}





*/
