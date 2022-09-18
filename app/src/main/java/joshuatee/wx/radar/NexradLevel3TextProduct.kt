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
import joshuatee.wx.Extensions.getInputStream
import java.io.EOFException
import java.io.IOException
import joshuatee.wx.util.UCARRandomAccessFile
import joshuatee.wx.util.UtilityIO
import joshuatee.wx.util.UtilityLog
import java.io.DataInputStream
import java.io.File
import java.io.InputStream

object NexradLevel3TextProduct {

    fun downloadAndRead(product: String, radarSite: String, ): String {
        val url = NexradDownload.getRadarFileUrl(radarSite, product)
        val inputStream = url.getInputStream()
        return if (inputStream != null) {
            readInputStream(DataInputStream(inputStream))
        } else {
            ""
        }
    }

    fun readFile(context: Context, fileName: String): String {
        val ucarRandomAccessFile = UCARRandomAccessFile(UtilityIO.getFilePath(context, fileName))
        ucarRandomAccessFile.bigEndian = true
        return read(ucarRandomAccessFile)
    }

    private fun read(ucarRandomAccessFile: UCARRandomAccessFile?): String {
        val stringBuilder = StringBuilder(1500)
        try {
            ucarRandomAccessFile?.let {
                while (true) {
                    if (it.readShort().toInt() == -1) {
                        break
                    }
                }
                it.skipBytes(26)
                while (true) {
                    if (it.readShort().toInt() == -1) {
                        break
                    }
                }
                try {
                    while (!it.isAtEndOfFile) {
                        stringBuilder.append(String(byteArrayOf(it.readByte()), charset("ISO-8859-1")))
                    }
                } catch (e: EOFException) {
                    UtilityLog.handleException(e)
                } catch (e: OutOfMemoryError) {
                    UtilityLog.handleException(e)
                } finally {
                    try {
                        it.close()
                    } catch (e: IOException) {
                        UtilityLog.handleException(e)
                    }
                }
            }
        } catch (e: Exception) {
            UtilityLog.handleException(e)
        }
        return stringBuilder.toString()
    }

    private fun readInputStream(ucarRandomAccessFile: DataInputStream): String {
        val stringBuilder = StringBuilder(1500)
        try {
            ucarRandomAccessFile?.let {
                while (true) {
                    if (it.readShort().toInt() == -1) {
                        break
                    }
                }
                it.skipBytes(26)
                while (true) {
                    if (it.readShort().toInt() == -1) {
                        break
                    }
                }
                try {
                    while (it.available() > 0) {
                        stringBuilder.append(String(byteArrayOf(it.readByte()), charset("ISO-8859-1")))
                    }
                } catch (e: EOFException) {
                    UtilityLog.handleException(e)
                } catch (e: OutOfMemoryError) {
                    UtilityLog.handleException(e)
                } finally {
                    try {
                        it.close()
                    } catch (e: IOException) {
                        UtilityLog.handleException(e)
                    }
                }
            }
        } catch (e: Exception) {
            UtilityLog.handleException(e)
        }
        return stringBuilder.toString()
    }

    fun getVwp(context: Context, radarSite: String): String {
        // https://tgftp.nws.noaa.gov/SL.us008001/DF.of/DC.radar/DS.48vwp/SI.kccx/
        val product = "VWP"
        val l3BaseFn = "nidsVWP"
        val indexString = "0"
        val url = NexradDownload.getRadarFileUrl(radarSite, product)
        val inputStream = url.getInputStream()
        if (inputStream != null) {
            UtilityIO.saveInputStream(context, inputStream, l3BaseFn + indexString + "_d")
        } else {
            return ""
        }
        val file = File(context.filesDir, l3BaseFn + indexString + "_d")
        if (!file.renameTo(File(context.filesDir, l3BaseFn + indexString))) {
            UtilityLog.d("wx", "Problem moving file to $l3BaseFn$indexString")
        }
        var output = ""
        try {
            val dis = UCARRandomAccessFile(UtilityIO.getFilePath(context, l3BaseFn + indexString))
            dis.bigEndian = true
            // ADVANCE PAST WMO HEADER
            while (true) {
                if (dis.readShort().toInt() == -1) {
                    break
                }
            }
            dis.skipBytes(26) // 3 int (12) + 7*2 (14)
            while (true) {
                if (dis.readShort().toInt() == -1) {
                    break
                }
            }
            var byte: Byte?
            var vSpotted = false
            output += "<font face=monospace><small>"
            try {
                while (!dis.isAtEndOfFile) {
                    byte = dis.readByte()
                    if (byte.toInt().toChar() == 'V') {
                        vSpotted = true
                    }
                    if (Character.isAlphabetic(byte.toInt()) || Character.isWhitespace(byte.toInt())
                            || Character.isDigit(byte.toInt()) || Character.isISOControl(byte.toInt()) || Character.isDefined(byte.toInt())) {
                        if (vSpotted) {
                            output += if (byte == 0.toByte()) {
                                "<br>"
                            } else {
                                String(byteArrayOf(byte))
                            }
                        }
                    }
                }
            } catch (e: EOFException) {
                UtilityLog.handleException(e)
            } finally {
                try {
                    dis.close()
                } catch (e: IOException) {
                    UtilityLog.handleException(e)
                }
            }
        } catch (e: Exception) {
            UtilityLog.handleException(e)
        }
        output += "</small></font>"
        return output
    }
}
