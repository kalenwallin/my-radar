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
import joshuatee.wx.objects.LatLon
import joshuatee.wx.util.UtilityLog
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

//
// Future Use
//

class RadarGeomInfo(typeEnum: GeographyType) {


    /*
        from wxc2 (aka wxqt)
    vector<float> lineData;
    vector<unsigned char> colorData;
    int colorInt{};
    QColor qcolor;
    bool isEnabled{};
    int lineSizeDefault{10};
    double lineSize{};
    double lineFactor{20.0};

     */


    // radar geometry files are in: ./app/src/main/res/raw/
    // count values below are file size in bytes divided by 4 as these files contain binary packed floats

    var isEnabled = typeEnum.pref
    var lineSize = typeEnum.lineWidth
    var colorInt = typeEnum.color
    var buffer: ByteBuffer = ByteBuffer.allocateDirect(0)
    var count = typeToCount[typeEnum]!!
    var fileId = typeToFileId[typeEnum]!!

    init {

    }

    private fun initBuffer() {
        buffer = ByteBuffer.allocateDirect(4 * count)
        buffer.order(ByteOrder.nativeOrder())
        buffer.position(0)
    }

    fun loadData(context: Context, isEnabled: Boolean) {
        initBuffer()
        if (isEnabled) {
            try {
                val inputStream = context.resources.openRawResource(fileId)
                val dataInputStream = DataInputStream(BufferedInputStream(inputStream))
                repeat(count) {
                    buffer.putFloat(dataInputStream.readFloat())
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

        val typeToFileId = mapOf(
                GeographyType.CA_LINES to R.raw.ca,
                GeographyType.MX_LINES to R.raw.mx,
                GeographyType.STATE_LINES to R.raw.statev2,
                GeographyType.COUNTY_LINES to R.raw.county,
                GeographyType.HIGHWAYS to R.raw.hwv4,
                GeographyType.HIGHWAYS_EXTENDED to R.raw.hwv4ext,
                GeographyType.LAKES to R.raw.lakesv3,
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

const unordered_map<RadarGeometryTypeEnum, string> RadarGeomInfo::typeToFileName{
    {StateLines, "statev2.bin"},
    {CountyLines, "county.bin"},
    {HwLines, "hwv4.bin"},
    {HwExtLines, "hwv4ext.bin"},
    {LakeLines, "lakesv3.bin"},
    {CaLines, "ca.bin"},
    {MxLines, "mx.bin"},
};

const unordered_map<RadarGeometryTypeEnum, string> RadarGeomInfo::prefToken{
    {StateLines, "RADAR_SHOW_STATELINES"},
    {CountyLines, "RADAR_SHOW_COUNTY"},
    {HwLines, "COD_HW_DEFAULT"},
    {HwExtLines, "RADAR_HW_ENH_EXT"},
    {LakeLines, "COD_LAKES_DEFAULT"},
    {CaLines, "RADARCANADALINES"},
    {MxLines, "RADARMEXICOLINES"},
};

const unordered_map<RadarGeometryTypeEnum, string> RadarGeomInfo::defaultPref{
    {StateLines, "true"},
    {CountyLines, "true"},
    {HwLines, "false"},
    {HwExtLines, "false"},
    {LakeLines, "false"},
    {CaLines, "false"},
    {MxLines, "false"},
};

const unordered_map<RadarGeometryTypeEnum, string> RadarGeomInfo::prefTokenLineSize{
    {StateLines, "RADAR_STATE_LINESIZE"},
    {CountyLines, "RADAR_COUNTY_LINESIZE"},
    {HwLines, "RADAR_HW_LINESIZE"},
    {HwExtLines, "RADAR_HWEXT_LINESIZE"},
    {LakeLines, "RADAR_LAKE_LINESIZE"},
    {CaLines, "RADAR_STATE_LINESIZE"},
    {MxLines, "RADAR_STATE_LINESIZE"},
};

const unordered_map<RadarGeometryTypeEnum, string> RadarGeomInfo::prefTokenColorInt{
    {StateLines, "RADAR_COLOR_STATE"},
    {CountyLines, "RADAR_COLOR_COUNTY"},
    {HwLines, "RADAR_COLOR_HW"},
    {HwExtLines, "RADAR_COLOR_HW_EXT"},
    {LakeLines, "RADAR_COLOR_LAKES"},
    {CaLines, "RADAR_COLOR_STATE"},
    {MxLines, "RADAR_COLOR_STATE"},
};

const unordered_map<RadarGeometryTypeEnum, int> RadarGeomInfo::prefTokenColorIntDefault{
    {StateLines, Color::rgb(255, 255, 255)},
    {CountyLines, Color::rgb(75, 75, 75)},
    {HwLines, Color::rgb(135, 135, 135)},
    {HwExtLines, Color::rgb(91, 91, 91)},
    {LakeLines, Color::rgb(0, 0, 255)},
    {CaLines, Color::rgb(255, 255, 255)},
    {MxLines, Color::rgb(255, 255, 255)},
};

void RadarGeomInfo::loadData(const string& fileName, vector<float>& ba) {
    const auto data = UtilityIO::readBinaryFileFromResource(GlobalVariables::resDir + fileName);
    ba.resize(data.size() / 4);
    auto j = 0;
    std::array<unsigned char, 4> c;
    for (int index = 0; index + 3 < data.size(); index += 4) {
        c[0] = data[index + 3];
        c[1] = data[index + 2];
        c[2] = data[index + 1];
        c[3] = data[index];
        // auto f = 0.0f;
        memcpy(&ba[j], c.data(), 4);
        // ba[j] = f;
        j += 1;
    }
}
*/
