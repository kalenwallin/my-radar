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
import java.util.BitSet
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

//
// Simple radar: hides radar echoes that aren't rain or snow.
//
// In clear air each radar shows a ring of light echoes around itself: birds, bats and insects
// (worst around sunset and overnight) plus ground clutter. The NWS radar map removes these with
// dual-polarization quality control. This does the same with the radar's hydrometeor
// classification (H0C, product 165), which labels every range bin as biological, ground
// clutter, rain, snow, hail and so on.
//
// The labels are noisy from bin to bin, so each base reflectivity bin (1° by 1 km) is judged by
// its neighborhood: it is hidden when, within NEIGHBORHOOD_DEGREES and NEIGHBORHOOD_KM of it,
// bins labeled biological or clutter outnumber bins labeled as precipitation. Where nothing is
// labeled (beyond the classification's range, or no data) echoes are kept.
//
internal class SimpleRadarEchoFilter private constructor(
    private val header: SimpleRadarNowcast.Header,
    private val hidden: BitSet
) {

    // azimuth: compass degrees at the middle of a base reflectivity radial; bin: its range bin
    fun hides(azimuth: Float, bin: Int): Boolean = bin < RANGE_KM && hidden.get(row(azimuth) * RANGE_KM + bin)

    // Blank out the hidden echoes of a decoded base reflectivity scan.
    fun clear(scan: SimpleRadarNowcast.Scan) {
        val bins = min(scan.bins, RANGE_KM)
        for (radial in 0 until scan.radials) {
            val row = row(scan.centerAzimuthDegrees(radial)) * RANGE_KM
            for (bin in 0 until bins) {
                if (hidden.get(row + bin)) {
                    scan.data[radial * scan.bins + bin] = 0
                }
            }
        }
    }

    // Whether this classification can be used for a base reflectivity scan: same radar, and the
    // same volume scan or the one next to it (clutter and birds barely move in that time).
    fun matches(scan: SimpleRadarNowcast.Header): Boolean =
        abs(header.lat - scan.lat) < 0.1 && abs(header.lon - scan.lon) < 0.1 &&
                abs(header.timeMillis - scan.timeMillis) <= MAX_TIME_DIFFERENCE_MS

    companion object {
        const val PRODUCT = "H0C"
        private const val PRODUCT_CODE = 165

        // the grid matches base reflectivity (N0Q): 1° radials, 460 one-km range bins
        private const val ROWS = 360
        private const val RANGE_KM = 460

        // classification range bins are 0.25 km
        private const val BINS_PER_KM = 4

        private const val NEIGHBORHOOD_DEGREES = 2
        private const val NEIGHBORHOOD_KM = 2
        private const val MAX_TIME_DIFFERENCE_MS = 10 * 60 * 1000L

        // classification codes; 0 (no data), 140 (unknown) and 150 (range folded) count as neither
        private const val BIOLOGICAL = 10
        private const val GROUND_CLUTTER = 20
        private const val FIRST_PRECIPITATION = 30 // ice crystals
        private const val LAST_PRECIPITATION = 130 // hail

        // Read a downloaded classification file. Null if it can't be read.
        fun read(context: Context, fileName: String): SimpleRadarEchoFilter? {
            val header = SimpleRadarNowcast.readHeader(context, fileName, PRODUCT_CODE) ?: return null
            val scan = SimpleRadarNowcast.readScan(context, fileName, header) ?: return null
            val notWeather = IntArray(ROWS * RANGE_KM)
            val weather = IntArray(ROWS * RANGE_KM)
            val bins = min(scan.bins, RANGE_KM * BINS_PER_KM)
            for (radial in 0 until scan.radials) {
                val row = row(scan.centerAzimuthDegrees(radial)) * RANGE_KM
                for (bin in 0 until bins) {
                    when (scan.data[radial * scan.bins + bin].toInt() and 0xFF) {
                        BIOLOGICAL, GROUND_CLUTTER -> notWeather[row + bin / BINS_PER_KM] += 1
                        in FIRST_PRECIPITATION..LAST_PRECIPITATION -> weather[row + bin / BINS_PER_KM] += 1
                    }
                }
            }
            val nearNotWeather = neighborhoodSums(notWeather)
            val nearWeather = neighborhoodSums(weather)
            val hidden = BitSet(ROWS * RANGE_KM)
            for (cell in nearNotWeather.indices) {
                if (nearNotWeather[cell] > nearWeather[cell]) {
                    hidden.set(cell)
                }
            }
            return SimpleRadarEchoFilter(header, hidden)
        }

        private fun row(azimuth: Float): Int = Math.floorMod(floor(azimuth).toInt(), ROWS)

        // each cell's sum over the cells around it (radials wrap around, range doesn't)
        private fun neighborhoodSums(counts: IntArray): IntArray {
            val alongRange = IntArray(counts.size)
            for (row in 0 until ROWS) {
                val start = row * RANGE_KM
                for (km in 0 until RANGE_KM) {
                    var sum = 0
                    for (k in max(0, km - NEIGHBORHOOD_KM)..min(RANGE_KM - 1, km + NEIGHBORHOOD_KM)) {
                        sum += counts[start + k]
                    }
                    alongRange[start + km] = sum
                }
            }
            val sums = IntArray(counts.size)
            for (row in 0 until ROWS) {
                for (km in 0 until RANGE_KM) {
                    var sum = 0
                    for (d in -NEIGHBORHOOD_DEGREES..NEIGHBORHOOD_DEGREES) {
                        sum += alongRange[Math.floorMod(row + d, ROWS) * RANGE_KM + km]
                    }
                    sums[row * RANGE_KM + km] = sum
                }
            }
            return sums
        }
    }
}
