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
import joshuatee.wx.objects.GeographyType
import joshuatee.wx.util.Utility
import joshuatee.wx.util.UtilityLog
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RadarGeomInfo(val context: Context, private val typeEnum: GeographyType) {

    // radar geometry files are in: ./app/src/main/res/raw/
    // count values below are file size in bytes divided by 4 as these files contain binary packed floats

    var isEnabled = Utility.readPref(prefToken[typeEnum]!!, defaultPref[typeEnum]!!).startsWith("t")
    private val lineSizeDefault = 2
    var lineSize = Utility.readPrefInt(context, prefTokenLineSize[typeEnum]!!, lineSizeDefault).toFloat()
    var colorInt = Utility.readPrefInt(context, prefTokenColorInt[typeEnum]!!, prefTokenColorIntDefault[typeEnum]!!)
    var lineData: ByteBuffer = ByteBuffer.allocateDirect(0)
    var count = typeToCount[typeEnum]!!
    var fileId = typeToFileName[typeEnum]!!

    fun update() {
        isEnabled = Utility.readPref(prefToken[typeEnum]!!, defaultPref[typeEnum]!!).startsWith("t")
        lineSize = Utility.readPrefInt(context, prefTokenLineSize[typeEnum]!!, lineSizeDefault).toFloat()
        colorInt = Utility.readPrefInt(context, prefTokenColorInt[typeEnum]!!, prefTokenColorIntDefault[typeEnum]!!)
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
                GeographyType.CA_LINES to 161792,
                GeographyType.MX_LINES to 151552,
                GeographyType.STATE_LINES to 205748,
                GeographyType.COUNTY_LINES to 212992,
                GeographyType.HIGHWAYS to 862208,
                GeographyType.HIGHWAYS_EXTENDED to 770048,
                GeographyType.LAKES to 503808,
        )

        val typeToFileName = mapOf(
                GeographyType.CA_LINES to R.raw.ca,
                GeographyType.MX_LINES to R.raw.mx,
                GeographyType.STATE_LINES to R.raw.statev2,
                GeographyType.COUNTY_LINES to R.raw.county,
                GeographyType.HIGHWAYS to R.raw.hwv4,
                GeographyType.HIGHWAYS_EXTENDED to R.raw.hwv4ext,
                GeographyType.LAKES to R.raw.lakesv3,
        )

        val prefToken = mapOf(
                GeographyType.CA_LINES to "RADAR_CAMX_BORDERS",
                GeographyType.MX_LINES to "RADAR_CAMX_BORDERS",
                GeographyType.STATE_LINES to "RADAR_SHOW_STATELINES",
                GeographyType.COUNTY_LINES to "RADAR_SHOW_COUNTY",
                GeographyType.HIGHWAYS to "COD_HW_DEFAULT",
                GeographyType.HIGHWAYS_EXTENDED to "RADAR_HW_ENH_EXT",
                GeographyType.LAKES to "COD_LAKES_DEFAULT",
        )

        val defaultPref = mapOf(
                GeographyType.CA_LINES to "false",
                GeographyType.MX_LINES to "false",
                GeographyType.STATE_LINES to "true",
                GeographyType.COUNTY_LINES to "true",
                GeographyType.HIGHWAYS to "true",
                GeographyType.HIGHWAYS_EXTENDED to "false",
                GeographyType.LAKES to "false",
        )

        // TODO FIXME no separate config for CAMX
        val prefTokenLineSize = mapOf(
                GeographyType.CA_LINES to "RADAR_STATE_LINESIZE",
                GeographyType.MX_LINES to "RADAR_STATE_LINESIZE",
                GeographyType.STATE_LINES to "RADAR_STATE_LINESIZE",
                GeographyType.COUNTY_LINES to "RADAR_COUNTY_LINESIZE",
                GeographyType.HIGHWAYS to "RADAR_HW_LINESIZE",
                GeographyType.HIGHWAYS_EXTENDED to "RADAR_HWEXT_LINESIZE",
                GeographyType.LAKES to "RADAR_LAKE_LINESIZE",
        )

        val prefTokenColorInt = mapOf(
                GeographyType.CA_LINES to "RADAR_COLOR_STATE",
                GeographyType.MX_LINES to "RADAR_COLOR_STATE",
                GeographyType.STATE_LINES to "RADAR_COLOR_STATE",
                GeographyType.COUNTY_LINES to "RADAR_COLOR_COUNTY",
                GeographyType.HIGHWAYS to "RADAR_COLOR_HW",
                GeographyType.HIGHWAYS_EXTENDED to "RADAR_COLOR_HW_EXT",
                GeographyType.LAKES to "RADAR_COLOR_LAKES",
        )

        val prefTokenColorIntDefault = mapOf(
                GeographyType.CA_LINES to Color.rgb(255, 255, 255),
                GeographyType.MX_LINES to Color.rgb(255, 255, 255),
                GeographyType.STATE_LINES to Color.rgb(255, 255, 255),
                GeographyType.COUNTY_LINES to Color.rgb(75, 75, 75),
                GeographyType.HIGHWAYS to Color.rgb(135, 135, 135),
                GeographyType.HIGHWAYS_EXTENDED to Color.rgb(91, 91, 91),
                GeographyType.LAKES to Color.rgb(0, 0, 255),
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
