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

package joshuatee.wx.radarcolorpalettes

import android.content.Context

object UtilityColorPaletteGeneric {

//    private fun generate(context: Context, colorMapProductCode: Int, code: String) {
//        // -32 to 95
//        // add 32 and double to get 255 ( prod 94 )
//        // def 2 and -32
//        val scale: Int
//        val lowerEnd: Int
//        var prodOffset = 0.0
//        var prodScale = 1.0
//        val objectColorPalette = ObjectColorPalette.colorMap[colorMapProductCode]!!
//        when (colorMapProductCode) {
//            94 -> {
//                scale = 2
//                lowerEnd = -32
//            }
//            99 -> {
//                scale = 1
//                lowerEnd = -127
//            }
//            134 -> {
//                scale = 1
//                lowerEnd = 0
//                prodOffset = 0.0
//                prodScale = 3.64
//            }
//            135 -> {
//                scale = 1
//                lowerEnd = 0
//            }
//            159 -> {
//                scale = 1
//                lowerEnd = 0
//                prodOffset = 128.0
//                prodScale = 16.0
//            }
//            161 -> {
//                scale = 1
//                lowerEnd = 0
//                prodOffset = -60.5
//                prodScale = 300.0
//            }
//            163 -> {
//                scale = 1
//                lowerEnd = 0
//                prodOffset = 43.0
//                prodScale = 20.0
//            }
//            172 -> {
//                scale = 1
//                lowerEnd = 0
//            }
//            else -> {
//                scale = 2
//                lowerEnd = -32
//            }
//        }
//        objectColorPalette.position(0)
//        val objectColorPaletteLines = mutableListOf<ObjectColorPaletteLine>()
//        var r = "0"
//        var g = "0"
//        var b = "0"
//        var priorLineHas6 = false
//        UtilityColorPalette.getColorMapStringFromDisk(context, colorMapProductCode, code).split("\n").forEach { line ->
//            if (line.contains("olor") && !line.contains("#")) {
//                val items = if (line.contains(",")) line.split(",") else line.split(" ")
//                if (items.size > 4) {
//                    if (priorLineHas6) {
//                        objectColorPaletteLines.add(ObjectColorPaletteLine(((items[1].toDoubleOrNull() ?: 0.0) * prodScale + prodOffset - 1).toInt(), r, g, b))
//                        objectColorPaletteLines.add(ObjectColorPaletteLine(((items[1].toDoubleOrNull() ?: 0.0) * prodScale + prodOffset).toInt(), items[2], items[3], items[4]))
//                        priorLineHas6 = false
//                    } else {
//                        objectColorPaletteLines.add(ObjectColorPaletteLine(((items[1].toDoubleOrNull() ?: 0.0) * prodScale + prodOffset).toInt(), items[2], items[3], items[4]))
//                    }
//                    if (items.size > 7) {
//                        priorLineHas6 = true
//                        r = items[5]
//                        g = items[6]
//                        b = items[7]
//                    }
//                }
//            }
//        }
//        if (colorMapProductCode == 161) {
//            // pad first 16, think this is needed
//            (0 until 10).forEach { _ ->
//                if (objectColorPaletteLines.size > 0) {
//                    objectColorPalette.putLine(objectColorPaletteLines[0])
//                }
//            }
//        }
//        if (colorMapProductCode == 99 || colorMapProductCode == 135) {
//            // first two levels are range folder per ICD
//            if (objectColorPaletteLines.size > 0) {
//                objectColorPalette.putLine(objectColorPaletteLines[0])
//                objectColorPalette.putLine(objectColorPaletteLines[0])
//            }
//        }
//        if (objectColorPaletteLines.size > 0) {
//            (lowerEnd until objectColorPaletteLines[0].dbz).forEach { _ ->
//                objectColorPalette.putLine(objectColorPaletteLines[0])
//                if (scale == 2) { // 94 reflectivity
//                    objectColorPalette.putLine(objectColorPaletteLines[0])
//                }
//            }
//        }
//        objectColorPaletteLines.indices.forEach { index ->
//            if (index < objectColorPaletteLines.lastIndex) {
//                val low = objectColorPaletteLines[index].dbz
//                val lowColor = objectColorPaletteLines[index].asInt
//                val high = objectColorPaletteLines[index + 1].dbz
//                val highColor = objectColorPaletteLines[index + 1].asInt
//                val diff = high - low
//                objectColorPalette.putLine(objectColorPaletteLines[index])
//                if (scale == 2) {
//                    objectColorPalette.putLine(objectColorPaletteLines[index])
//                }
//                (1 until diff).forEach { j ->
//                    if (scale == 1) {
//                        val colorInt = UtilityNexradColors.interpolateColor(lowColor, highColor, j.toDouble() / (diff * scale).toDouble())
//                        objectColorPalette.putInt(colorInt)
//                    } else if (scale == 2) {
//                        val colorInt = UtilityNexradColors.interpolateColor(lowColor, highColor, (j * scale - 1).toDouble() / (diff * scale).toDouble())
//                        val colorInt2 = UtilityNexradColors.interpolateColor(lowColor, highColor, (j * scale).toDouble() / (diff * scale).toDouble())
//                        objectColorPalette.putInt(colorInt)
//                        objectColorPalette.putInt(colorInt2)
//                    }
//                }
//            } else {
//                objectColorPalette.putLine(objectColorPaletteLines[index])
//                if (scale == 2) {
//                    objectColorPalette.putLine(objectColorPaletteLines[index])
//                }
//            }
//        }
//    }
//
//    fun loadColorMap(context: Context, product: Int) {
//        // This is the entrance method to load a colormap called at various spots
//        // http://www.usawx.com/grradarexamples.htm
//        var code = ObjectColorPalette.radarColorPalette[product] ?: ""
//        if (code == "COD") {
//            code =  "CODENH"
//        }
//        generate(context, product, code)
//    }
}


