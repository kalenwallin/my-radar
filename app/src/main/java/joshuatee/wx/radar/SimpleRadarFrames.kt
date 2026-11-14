/*

    This file is part of wX.

    wX is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    wX is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with wX.  If not, see <http://www.gnu.org/licenses/>.

 */

package joshuatee.wx.radar

import android.content.Context
import joshuatee.wx.getHtml
import joshuatee.wx.getInputStream
import joshuatee.wx.util.UtilityIO
import joshuatee.wx.util.UtilityLog
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.abs

//
// Level 3 frame lists for the simple radar loop. Unlike NexradDownload.getRadarFilesForAnimation
// this keeps each file's time (so frames from different radars can be matched up) and saves to
// caller-chosen names (so several radars can download at the same time).
//
internal object SimpleRadarFrames {

    // name is the file on the server ("sn.0123"); time is when it was posted, epoch millis
    class Frame(val name: String, val timeMillis: Long)

    // one row of the server's directory listing, e.g.
    // <a href="sn.0248">sn.0248</a></td><td align="right">14-Nov-2026 09:47  </td>
    private val rowPattern: Pattern = Pattern.compile(
        "href=\"(sn\\.[0-9]{4})\">.*?([0-9]{2}-[A-Za-z]{3}-[0-9]{4} [0-9]{2}:[0-9]{2})"
    )
    private val listingTimeFormat = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm", Locale.US)

    private fun directoryUrl(site: String, product: String): String =
        NexradDownload.getRadarFileUrl(site, product).removeSuffix("sn.last")

    // Frames posted at or after sinceMillis, oldest first.
    fun list(site: String, product: String, sinceMillis: Long): List<Frame> {
        val frames = mutableListOf<Frame>()
        try {
            val matcher = rowPattern.matcher(directoryUrl(site, product).getHtml())
            while (matcher.find()) {
                // the listing is in UTC
                val time = LocalDateTime.parse(matcher.group(2), listingTimeFormat)
                    .toInstant(ZoneOffset.UTC).toEpochMilli()
                if (time >= sinceMillis) {
                    frames.add(Frame(matcher.group(1)!!, time))
                }
            }
        } catch (e: Exception) {
            UtilityLog.handleException(e)
        }
        return frames.sortedBy { it.timeMillis }
    }

    // Save a frame to filesDir/target. Returns false if nothing was downloaded.
    fun download(context: Context, site: String, product: String, frame: Frame, target: String): Boolean {
        context.deleteFile(target)
        val inputStream = (directoryUrl(site, product) + frame.name).getInputStream() ?: return false
        UtilityIO.saveInputStream(context, inputStream, target)
        return File(context.filesDir, target).length() > 0
    }

    // Keep at most maxCount frames, evenly spaced and always including the newest.
    fun thin(frames: List<Frame>, maxCount: Int): List<Frame> {
        if (frames.size <= maxCount) {
            return frames
        }
        val last = frames.lastIndex
        return (0 until maxCount).map { frames[last - (last.toLong() * (maxCount - 1 - it) / (maxCount - 1)).toInt()] }
            .distinct()
    }

    // The frame closest in time to timeMillis, if one is within toleranceMillis.
    fun closest(frames: List<Frame>, timeMillis: Long, toleranceMillis: Long): Frame? =
        frames.minByOrNull { abs(it.timeMillis - timeMillis) }
            ?.takeIf { abs(it.timeMillis - timeMillis) <= toleranceMillis }
}
