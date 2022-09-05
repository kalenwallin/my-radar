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
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import joshuatee.wx.util.ProjectionNumbers
import joshuatee.wx.util.UCARRandomAccessFile
import joshuatee.wx.util.UtilityIO
import joshuatee.wx.util.UtilityLog
import joshuatee.wx.util.bzip2.Compression
import kotlin.math.*

internal object UtilityWXOGLPerf {

    private const val M_180_div_PI = (180.0 / PI).toFloat()
    private const val M_PI_div_4 = (PI / 4.0).toFloat()
    private const val M_PI_div_360 = (PI / 360.0).toFloat()

    fun decode8BitAndGenRadials(context: Context, radarBuffers: ObjectOglRadarBuffers): Int {
        var totalBins = 0
        try {
            val dataInputStream = UtilityIO.uncompress(context, radarBuffers.fileName)
            dataInputStream.skipBytes(30)
            var numberOfRleHalfWords: Int
            radarBuffers.colormap.redValues.put(0, Color.red(radarBuffers.bgColor).toByte())
            radarBuffers.colormap.greenValues.put(0, Color.green(radarBuffers.bgColor).toByte())
            radarBuffers.colormap.blueValues.put(0, Color.blue(radarBuffers.bgColor).toByte())
            radarBuffers.floatBuffer.position(0)
            radarBuffers.colorBuffer.position(0)
            var angle: Float
            var angleV: Float
            var level: Byte
            var levelCount: Int
            var binStart: Float
            var colorIndex = 0
            var radialIndex = 0
            var curLevel = 0.toByte()
            var angleSin: Float
            var angleCos: Float
            var angleVSin: Float
            var angleVCos: Float
            var angleNext = 0f
            var angle0 = 0f
            val numberOfRadials = radarBuffers.numberOfRadials
            for (radialNumber in 0 until numberOfRadials) {
                numberOfRleHalfWords = dataInputStream.readUnsignedShort()
                angle = 450.0f - dataInputStream.readUnsignedShort() / 10.0f
                dataInputStream.skipBytes(2)
                if (radialNumber < numberOfRadials - 1) {
                    dataInputStream.mark(100000)
                    dataInputStream.skipBytes(numberOfRleHalfWords + 2)
                    angleNext = 450.0f - dataInputStream.readUnsignedShort() / 10.0f
                    dataInputStream.reset()
                }
                level = 0.toByte()
                levelCount = 0
                binStart = radarBuffers.binSize
                if (radialNumber == 0) {
                    angle0 = angle
                }
                angleV = if (radialNumber < numberOfRadials - 1) {
                    angleNext
                } else {
                    angle0
                }
                angleVCos = cos(angleV / M_180_div_PI)
                angleVSin = sin(angleV / M_180_div_PI)
                angleCos = cos(angle / M_180_div_PI)
                angleSin = sin(angle / M_180_div_PI)
                for (bin in 0 until numberOfRleHalfWords) {
                    try {
                        curLevel = (dataInputStream.readUnsignedByte() and 0xFF).toByte() // was dis2!!.readUnsignedByte().toInt()
                    } catch (e: Exception) {
                        UtilityLog.handleException(e)
                    }
                    if (bin == 0) {
                        level = curLevel
                    }
                    if (curLevel == level) {
                        levelCount += 1
                    } else {
                        radarBuffers.floatBuffer.putFloat(radialIndex, binStart * angleVCos)
                        radarBuffers.floatBuffer.putFloat(radialIndex + 4, binStart * angleVSin)
                        radarBuffers.floatBuffer.putFloat(radialIndex + 8, (binStart + radarBuffers.binSize * levelCount) * angleVCos)
                        radarBuffers.floatBuffer.putFloat(radialIndex + 12, (binStart + radarBuffers.binSize * levelCount) * angleVSin)
                        radarBuffers.floatBuffer.putFloat(radialIndex + 16, (binStart + radarBuffers.binSize * levelCount) * angleCos)
                        radarBuffers.floatBuffer.putFloat(radialIndex + 20, (binStart + radarBuffers.binSize * levelCount) * angleSin)
                        radarBuffers.floatBuffer.putFloat(radialIndex + 24, binStart * angleCos)
                        radarBuffers.floatBuffer.putFloat(radialIndex + 28, binStart * angleSin)
                        radialIndex += 32
                        repeat(4) {
                            radarBuffers.colorBuffer.put(colorIndex, radarBuffers.colormap.redValues.get(level.toInt() and 0xFF))
                            radarBuffers.colorBuffer.put(colorIndex + 1, radarBuffers.colormap.greenValues.get(level.toInt() and 0xFF))
                            radarBuffers.colorBuffer.put(colorIndex + 2, radarBuffers.colormap.blueValues.get(level.toInt() and 0xFF))
                            colorIndex += 3
                        }
                        totalBins += 1
                        level = curLevel
                        binStart = bin * radarBuffers.binSize
                        levelCount = 1
                    }
                }
            }
            dataInputStream.close()
        } catch (e: Exception) {
            UtilityLog.handleException(e)
        } catch (e: OutOfMemoryError) {
            UtilityLog.handleException(e)
        }
        return totalBins
    }

    fun genRadials(radarBuffers: ObjectOglRadarBuffers, binBuff: ByteBuffer, radialStart: ByteBuffer): Int {
        radarBuffers.colormap.redValues.put(0, Color.red(radarBuffers.bgColor).toByte())
        radarBuffers.colormap.greenValues.put(0, Color.green(radarBuffers.bgColor).toByte())
        radarBuffers.colormap.blueValues.put(0, Color.blue(radarBuffers.bgColor).toByte())
        var totalBins = 0
        var angle: Float
        var angleV: Float
        var level: Int
        var levelCount: Int
        var binStart: Float
        var binIndex = 0
        var colorIndex = 0
        var radialIndex = 0
        var curLevel: Int
        var angleSin: Float
        var angleCos: Float
        var angleVSin: Float
        var angleVCos: Float
        val radarBlackHole: Float
        val radarBlackHoleAdd: Float
        when (radarBuffers.productCode.toInt()) {
            56, 30, 78, 80, 181 -> {
                radarBlackHole = 1.0f
                radarBlackHoleAdd = 0.0f
            }
            else -> {
                radarBlackHole = 4.0f
                radarBlackHoleAdd = 4.0f
            }
        }
        for (radialNumber in 0 until radarBuffers.numberOfRadials) {
            angle = radialStart.getFloat(radialNumber * 4)
            level = binBuff.get(binIndex).toInt()
            levelCount = 0
            binStart = radarBlackHole
            angleV = if (radialNumber < radarBuffers.numberOfRadials - 1) {
                radialStart.getFloat(radialNumber * 4 + 4)
            } else {
                radialStart.getFloat(0)
            }
            angleVCos = cos(angleV / M_180_div_PI)
            angleVSin = sin(angleV / M_180_div_PI)
            angleCos = cos(angle / M_180_div_PI)
            angleSin = sin(angle / M_180_div_PI)
            for (bin in 0 until radarBuffers.numRangeBins) {
                curLevel = binBuff.get(binIndex).toInt()
                binIndex += 1
                if (curLevel == level) {
                    levelCount += 1
                } else {
                    radarBuffers.floatBuffer.putFloat(radialIndex, binStart * angleVCos)
                    radarBuffers.floatBuffer.putFloat(radialIndex + 4, binStart * angleVSin)
                    radarBuffers.floatBuffer.putFloat(radialIndex + 8, (binStart + radarBuffers.binSize * levelCount) * angleVCos)
                    radarBuffers.floatBuffer.putFloat(radialIndex + 12, (binStart + radarBuffers.binSize * levelCount) * angleVSin)
                    radarBuffers.floatBuffer.putFloat(radialIndex + 16, (binStart + radarBuffers.binSize * levelCount) * angleCos)
                    radarBuffers.floatBuffer.putFloat(radialIndex + 20, (binStart + radarBuffers.binSize * levelCount) * angleSin)
                    radarBuffers.floatBuffer.putFloat(radialIndex + 24, binStart * angleCos)
                    radarBuffers.floatBuffer.putFloat(radialIndex + 28, binStart * angleSin)
                    radialIndex += 32
                    repeat(4) {
                        radarBuffers.colorBuffer.put(colorIndex, radarBuffers.colormap.redValues.get(level and 0xFF))
                        radarBuffers.colorBuffer.put(colorIndex + 1, radarBuffers.colormap.greenValues.get(level and 0xFF))
                        radarBuffers.colorBuffer.put(colorIndex + 2, radarBuffers.colormap.blueValues.get(level and 0xFF))
                        colorIndex += 3
                    }
                    totalBins += 1
                    level = curLevel
                    binStart = bin * radarBuffers.binSize + radarBlackHoleAdd
                    levelCount = 1
                }
            }
        }
        return totalBins
    }

    fun genMercator(inBuff: ByteBuffer, outBuff: ByteBuffer, pn: ProjectionNumbers, count: Int) {
        val pnXFloat = pn.xFloat
        val pnYFloat = pn.yFloat
        val pnXCenter = pn.xCenter.toFloat()
        val pnYCenter = pn.yCenter.toFloat()
        val oneDegreeScaleFactor = pn.oneDegreeScaleFactorFloat
        if (count * 4 <= outBuff.limit()) {
            for (iCount in 0 until count step 2) {
                outBuff.putFloat(iCount * 4 + 4,
                        -1.0f * (-((M_180_div_PI * log(tan((M_PI_div_4 + inBuff.getFloat(iCount * 4) * M_PI_div_360).toDouble()), E).toFloat() - M_180_div_PI * log(
                        tan((M_PI_div_4 + pnXFloat * M_PI_div_360).toDouble()), E).toFloat()) * oneDegreeScaleFactor) + pnYCenter))
                outBuff.putFloat(iCount * 4, -1.0f * ((inBuff.getFloat(iCount * 4 + 4) - pnYFloat) * oneDegreeScaleFactor) + pnXCenter)
            }
        }
    }

    fun decode8BitWX(context: Context, src: String, radialStartAngle: ByteBuffer, binWord: ByteBuffer): Short {
        var numberOfRangeBins = 0
        try {
            val ucarRandomAccessFile = UCARRandomAccessFile(UtilityIO.getFilePath(context, src))
            ucarRandomAccessFile.bigEndian = true
            // ADVANCE PAST WMO HEADER
            while (ucarRandomAccessFile.readShort().toInt() != -1) {
                // while (dis.readUnsignedShort() != 16) {
            }
            // the following chunk was added to analyze the header so that status info could be extracted
            // index 4 is radar height
            // index 0,1 is lat as Int
            // index 2,3 is long as Int
            ucarRandomAccessFile.skipBytes(100)
            val magic = ByteArray(3)
            magic[0] = 'B'.code.toByte()
            magic[1] = 'Z'.code.toByte()
            magic[2] = 'h'.code.toByte()
            val compression = Compression.getCompression(magic)
            val compressedFileSize = ucarRandomAccessFile.length() - ucarRandomAccessFile.filePointer
            val buf = ByteArray(compressedFileSize.toInt())
            ucarRandomAccessFile.read(buf)
            ucarRandomAccessFile.close()
            val decompStream = compression.decompress(ByteArrayInputStream(buf))
            val dataInputStream = DataInputStream(BufferedInputStream(decompStream))
            dataInputStream.skipBytes(20)
            numberOfRangeBins = dataInputStream.readUnsignedShort()
            dataInputStream.skipBytes(6)
            val numberOfRadials = dataInputStream.readUnsignedShort()
            var numberOfRleHalfwords: Int
            binWord.position(0)
            radialStartAngle.position(0)
            var tnMod10: Int
            var tn: Int
            for (r in 0 until numberOfRadials) {
                numberOfRleHalfwords = dataInputStream.readUnsignedShort()
                tn = dataInputStream.readUnsignedShort()
                // the code below must stay as drawing to canvas is not as precise as opengl directly for some reason
                if (tn % 2 == 1) {
                    tn += 1
                }
                tnMod10 = tn % 10
                if (tnMod10 in 1..4) {
                    tn -= tnMod10
                } else if (tnMod10 > 6) {
                    tn = tn - tnMod10 + 10
                }
                radialStartAngle.putFloat(450.0f - tn / 10.0f)
                dataInputStream.skipBytes(2)
                for (s in 0 until numberOfRleHalfwords) {
                    binWord.put((dataInputStream.readUnsignedByte() and 0xFF).toByte())
                }
            }
            dataInputStream.close()
        } catch (e: Exception) {
            UtilityLog.handleException(e)
        }
        binWord.position(0)
        radialStartAngle.position(0)
        return numberOfRangeBins.toShort()
    }

    fun rect8bitwx(rBuff: ByteBuffer, binStart: Float, binSize: Float, levelCount: Int, angle: Float, angleV: Float, centerX: Int, centerY: Int) {
        rBuff.position(0)
        rBuff.putFloat(binStart * cos(angle / M_180_div_PI) + centerX)
        rBuff.putFloat((binStart * sin(angle / M_180_div_PI) - centerY) * -1.0f)
        rBuff.putFloat((binStart + binSize * levelCount) * cos(angle / M_180_div_PI) + centerX)
        rBuff.putFloat(((binStart + binSize * levelCount) * sin(angle / M_180_div_PI) - centerY) * -1.0f)
        rBuff.putFloat((binStart + binSize * levelCount) * cos((angle - angleV) / M_180_div_PI) + centerX)
        rBuff.putFloat(((binStart + binSize * levelCount) * sin((angle - angleV) / M_180_div_PI) - centerY) * -1.0f)
        rBuff.putFloat(binStart * cos((angle - angleV) / M_180_div_PI) + centerX)
        rBuff.putFloat((binStart * sin((angle - angleV) / M_180_div_PI) - centerY) * -1.0f)
    }
}
