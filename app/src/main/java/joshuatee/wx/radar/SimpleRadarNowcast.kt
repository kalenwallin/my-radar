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
import joshuatee.wx.objects.LatLon
import joshuatee.wx.util.UCARRandomAccessFile
import joshuatee.wx.util.UtilityIO
import joshuatee.wx.util.UtilityLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

//
// Simple radar forecast ("future radar") by extrapolation, the way most radar apps do it for
// the next hour:
//
//   1. For each radar, compare its newest scan with one from ~15 minutes earlier (and that one
//      with one ~15 minutes before it). Cut the older scan into 32 km squares and find where
//      each square's pattern of rain/snow went in the newer scan: that gives a motion vector.
//   2. Throw out vectors that disagree with their neighbors (or that are just ground clutter
//      sitting still), then blend the rest into one smooth motion map covering every radar.
//   3. For each future time, every range bin of each radar's newest scan looks upstream along
//      the motion map and takes the value it finds there.
//
// This moves the rain and snow that is there now. It can't predict storms forming, growing or
// dying, so it gets less reliable the further ahead it goes.
//
internal object SimpleRadarNowcast {

    // range bins of the 8-bit base reflectivity product (N0Q, code 94) are 0.54 nmi = 1 km
    private const val PRODUCT_CODE = 94

    // range bins merged into each one of a coarse scan
    private const val COARSE_BINS = 4
    private const val KM_PER_DEGREE_LAT = 110.57
    private const val KM_PER_DEGREE_LON = 111.32

    // forecast frames
    const val STEP_MINUTES = 5
    const val MAX_LEAD_MINUTES = 60

    // don't forecast from a radar picture older than this
    private const val MAX_SCAN_AGE_MINUTES = 20

    // scan pairs used to measure motion: about 15 minutes apart
    private const val PAIR_TARGET_MINUTES = 15
    private const val PAIR_MIN_MINUTES = 8
    private const val PAIR_MAX_MINUTES = 25
    private const val PAIRS_PER_RADAR = 2

    // a nearby radar's newest scan must be this close in time to the main radar's
    private const val MATCH_MINUTES = 10

    // motion matching grid around each radar
    private const val CELL_KM = 4f
    private const val GRID_CELLS = 120 // 480 km across
    private const val BLOCK = 8 // cells per side of a matched square (32 km)
    private const val BLOCK_STRIDE = 4
    private const val MAX_SPEED = 2.0f // km per minute (120 km/h)
    private const val MAX_SEARCH = 10 // cells
    private const val MIN_CORRELATION = 0.5f
    private const val MIN_ECHO_CELLS = 6
    private const val ECHO_DBZ = 12f
    private const val CLUTTER_KM = 30f // skip squares this close to a radar

    // quality control of the vectors (km per minute)
    private const val NEIGHBOR_KM = 80f
    private const val MAX_DEVIATION = 0.5f
    private const val STILL_SPEED = 0.1f
    private const val MOVING_SPEED = 0.3f
    private const val MIN_VECTORS = 3

    // the smooth motion map
    private const val FIELD_SPACING_KM = 16f
    private const val FIELD_SIGMA_KM = 40f
    private const val FIELD_PRIOR_WEIGHT = 0.05f

    class Header(val lat: Double, val lon: Double, val timeMillis: Long)

    // One decoded scan: 8-bit values by radial and range bin. `angles` uses the drawing code's
    // convention (450 - azimuth, see NexradDecodeEightBit); `azimuthIndex` maps tenths of a
    // degree of compass azimuth to the radial covering it.
    class Scan(
        val header: Header,
        val radials: Int,
        val bins: Int,
        val angles: FloatArray,
        val data: ByteArray,
        private val azimuthIndex: ShortArray,
        private val centerAzimuth: FloatArray,
        val binKm: Float = 1.0f
    ) {
        // value at a point x km east and y km north of the radar (0 = no echo)
        fun valueAt(x: Float, y: Float): Int {
            val bin = (sqrt(x * x + y * y) / binKm).toInt()
            if (bin >= bins) {
                return 0
            }
            var azimuth = Math.toDegrees(atan2(x, y).toDouble())
            if (azimuth < 0.0) {
                azimuth += 360.0
            }
            val radial = azimuthIndex[(azimuth * 10.0).toInt() % 3600]
            return data[radial * bins + bin].toInt() and 0xFF
        }

        fun centerAzimuthRadians(radial: Int): Double = Math.toRadians(centerAzimuth[radial].toDouble())

        fun centerAzimuthDegrees(radial: Int): Float = centerAzimuth[radial]

        // The same scan with range bins merged, a quarter of the memory: enough for radars far
        // from the middle of the map. A merged bin has an echo when at least half of its bins do.
        fun coarsen(): Scan {
            val coarseBins = bins / COARSE_BINS
            val merged = ByteArray(radials * coarseBins)
            for (radial in 0 until radials) {
                for (bin in 0 until coarseBins) {
                    val start = radial * bins + bin * COARSE_BINS
                    var sum = 0
                    var echoes = 0
                    for (i in start until start + COARSE_BINS) {
                        val value = data[i].toInt() and 0xFF
                        // 0 and 1 are no echo and range folded
                        if (value >= 2) {
                            sum += value
                            echoes += 1
                        }
                    }
                    if (echoes * 2 >= COARSE_BINS) {
                        merged[radial * coarseBins + bin] = (sum.toFloat() / echoes).roundToInt().toByte()
                    }
                }
            }
            return Scan(header, radials, coarseBins, angles, merged, azimuthIndex, centerAzimuth, binKm * COARSE_BINS)
        }

        // where the first radial starts, when the radials are evenly spaced (they normally are)
        private val evenStart: Float? by lazy(LazyThreadSafetyMode.PUBLICATION) {
            val width = 360.0f / radials
            centerAzimuth[0].takeIf { first ->
                centerAzimuth.indices.all {
                    val off = abs(centerAzimuth[it] - first - it * width) % 360.0f
                    min(off, 360.0f - off) < 0.6f * width
                }
            }?.let { it - width / 2.0f }
        }

        // values: laid out like data (the scan's own, or a forecast made from it)
        fun picture(values: ByteArray): SimpleRadarMosaic.Picture {
            evenStart?.let { return SimpleRadarMosaic.Picture(radials, bins, binKm, it, values) }
            val rows = ByteArray(360 * bins)
            for (row in 0 until 360) {
                values.copyInto(rows, row * bins, azimuthIndex[row * 10 + 5] * bins, (azimuthIndex[row * 10 + 5] + 1) * bins)
            }
            return SimpleRadarMosaic.Picture(360, bins, binKm, 0.0f, rows)
        }
    }

    // a radar's scans from the loop (any order) and where the radar should be
    class RadarScans(val siteLatLon: LatLon, val scans: List<Scan>)

    // validTimes[step]; scans[radar] is the scan each radar's frames were made from (null if
    // that radar has no forecast); frames[step][radar] the forecast values, same layout as Scan.data
    class Forecast(
        val validTimes: List<Long>,
        val scans: List<Scan?>,
        val frames: List<List<ByteArray?>>
    )

    private class Vector(val x: Float, val y: Float, val u: Float, val v: Float, val weight: Float)

    //
    // Reading files
    //

    // productCode: the product the file has to be (base reflectivity unless given)
    fun readHeader(context: Context, fileName: String, productCode: Int = PRODUCT_CODE): Header? = try {
        val file = UCARRandomAccessFile(UtilityIO.getFilePath(context, fileName))
        try {
            file.bigEndian = true
            // advance past the WMO header (same as NexradLevel3.decodeAndPlot)
            while (file.readShort().toInt() != -1) {
                // keep reading
            }
            val lat = file.readInt() / 1000.0
            val lon = file.readInt() / 1000.0
            file.readUnsignedShort() // radar height
            val fileProductCode = file.readUnsignedShort()
            file.skipBytes(8) // operational mode, VCP, sequence number, volume scan number
            val date = file.readUnsignedShort()
            val time = file.readInt()
            if (fileProductCode == productCode) {
                Header(lat, lon, ((date - 1).toLong() * 60 * 60 * 24 + time) * 1000)
            } else {
                null
            }
        } finally {
            file.close()
        }
    } catch (e: Exception) {
        UtilityLog.handleException(e)
        null
    }

    // Any 8-bit radial product (the echo filter reads its classification product with this too).
    fun readScan(context: Context, fileName: String, header: Header): Scan? = try {
        UtilityIO.uncompress(context, fileName).use { input ->
            // same layout NexradDecodeEightBit reads
            input.skipBytes(20)
            val bins = input.readUnsignedShort()
            input.skipBytes(6)
            val radials = input.readUnsignedShort()
            if (bins !in 1..2000 || radials !in 1..1000) {
                return null
            }
            val data = ByteArray(radials * bins)
            val angles = FloatArray(radials)
            val azimuths = FloatArray(radials)
            for (radial in 0 until radials) {
                val count = input.readUnsignedShort()
                val azimuth = input.readUnsignedShort() / 10.0f
                input.skipBytes(2)
                angles[radial] = 450.0f - azimuth
                azimuths[radial] = azimuth
                val keep = min(count, bins)
                input.readFully(data, radial * bins, keep)
                if (count > keep) {
                    input.skipBytes(count - keep)
                }
            }
            val widths = FloatArray(radials) { radial ->
                val width = (azimuths[(radial + 1) % radials] - azimuths[radial] + 360.0f) % 360.0f
                if (width > 0.0f && width <= 5.0f) width else 1.0f
            }
            val centers = FloatArray(radials) { (azimuths[it] + widths[it] / 2.0f) % 360.0f }
            Scan(header, radials, bins, angles, data, azimuthTable(azimuths, widths), centers)
        }
    } catch (e: Exception) {
        UtilityLog.handleException(e)
        null
    }

    private fun azimuthTable(azimuths: FloatArray, widths: FloatArray): ShortArray {
        val table = IntArray(3600) { -1 }
        for (radial in azimuths.indices) {
            val start = (azimuths[radial] * 10.0f).roundToInt()
            val span = (widths[radial] * 10.0f).roundToInt().coerceAtLeast(1)
            for (k in 0 until span) {
                table[(start + k + 3600) % 3600] = radial
            }
        }
        // any gaps take the radial before them
        var last = table.lastOrNull { it >= 0 } ?: 0
        for (k in table.indices) {
            if (table[k] < 0) {
                table[k] = last
            } else {
                last = table[k]
            }
        }
        return ShortArray(table.size) { table[it].toShort() }
    }

    //
    // Forecast
    //

    // Forecast frames every STEP_MINUTES from the main radar's newest scan up to an hour from
    // now. radars[0] is the main radar. Returns null when there isn't enough moving rain or snow
    // to measure motion from (or the data is too old).
    suspend fun forecast(radars: List<RadarScans>, nowMillis: Long): Forecast? =
        withContext(Dispatchers.Default) {
            // newest scan of each radar, plus older ones to measure motion against
            val chains = radars.map { radar ->
                pickChain(radar.scans.filter { isFrom(it.header, radar.siteLatLon) }.sortedBy { it.header.timeMillis })
            }
            val mainLatest = chains[0].firstOrNull()?.header ?: return@withContext null
            if (nowMillis - mainLatest.timeMillis > MAX_SCAN_AGE_MINUTES * 60_000L) {
                return@withContext null
            }
            // radars whose newest scan is far off the main radar's are left out
            val scans = chains.map { chain ->
                if (chain.isEmpty() || abs(chain[0].header.timeMillis - mainLatest.timeMillis) > MATCH_MINUTES * 60_000L) {
                    listOf()
                } else {
                    chain
                }
            }
            if (scans[0].isEmpty()) {
                return@withContext null
            }
            coroutineContext.ensureActive()
            val offsets = scans.map { chain ->
                chain.firstOrNull()?.let { offsetKm(it.header, mainLatest) }
            }
            // motion vectors from every radar, in km east/north of the main radar
            val vectors = scans.indices.map { radar ->
                async {
                    val chain = scans[radar]
                    val offset = offsets[radar] ?: return@async listOf<Vector>()
                    val grids = chain.map { toGrid(it) }
                    val found = mutableListOf<Vector>()
                    for (pair in 0 until chain.size - 1) {
                        val minutes = (chain[pair].header.timeMillis - chain[pair + 1].header.timeMillis) / 60_000f
                        // older pairs count a little less
                        val weight = if (pair == 0) 1.0f else 0.7f
                        matchBlocks(grids[pair + 1], grids[pair], minutes, offset, weight, found)
                    }
                    found
                }
            }.awaitAll().flatten()
            coroutineContext.ensureActive()
            val field = motionField(cleanVectors(vectors), scans, offsets) ?: return@withContext null
            coroutineContext.ensureActive()
            val validTimes = generateSequence(mainLatest.timeMillis + STEP_MINUTES * 60_000L) {
                it + STEP_MINUTES * 60_000L
            }.takeWhile {
                it <= nowMillis + MAX_LEAD_MINUTES * 60_000L &&
                        it - mainLatest.timeMillis <= (MAX_LEAD_MINUTES + MAX_SCAN_AGE_MINUTES) * 60_000L
            }.toList()
            if (validTimes.isEmpty()) {
                return@withContext null
            }
            val perRadar = scans.indices.map { radar ->
                async {
                    val scan = scans[radar].firstOrNull()
                    val offset = offsets[radar]
                    if (scan == null || offset == null) {
                        null
                    } else {
                        val leads = FloatArray(validTimes.size) { (validTimes[it] - scan.header.timeMillis) / 60_000f }
                        advect(scan, offset, field, leads)
                    }
                }
            }.awaitAll()
            Forecast(
                validTimes,
                scans.map { it.firstOrNull() },
                validTimes.indices.map { step -> perRadar.map { it?.get(step) } }
            )
        }

    fun isFrom(header: Header, siteLatLon: LatLon): Boolean =
        abs(header.lat - siteLatLon.lat) < 0.1 && abs(header.lon - siteLatLon.lon) < 0.1

    // newest first: the newest scan, then ones roughly PAIR_TARGET_MINUTES apart before it
    private fun pickChain(sorted: List<Scan>): List<Scan> {
        val chain = mutableListOf(sorted.lastOrNull() ?: return listOf())
        while (chain.size <= PAIRS_PER_RADAR) {
            val newer = chain.last().header.timeMillis
            val older = sorted.filter {
                val gap = (newer - it.header.timeMillis) / 60_000f
                gap >= PAIR_MIN_MINUTES && gap <= PAIR_MAX_MINUTES
            }.minByOrNull {
                abs((newer - it.header.timeMillis) / 60_000f - PAIR_TARGET_MINUTES)
            } ?: break
            chain.add(older)
        }
        return chain
    }

    // where a radar is, in km east and north of the main radar
    private fun offsetKm(header: Header, main: Header): FloatArray {
        val meanLat = Math.toRadians((header.lat + main.lat) / 2.0)
        return floatArrayOf(
            ((header.lon - main.lon) * KM_PER_DEGREE_LON * cos(meanLat)).toFloat(),
            ((header.lat - main.lat) * KM_PER_DEGREE_LAT).toFloat()
        )
    }

    //
    // Motion
    //

    // GRID_CELLS x GRID_CELLS cells around the radar (row 0 furthest south), each the average of
    // four samples of reflectivity above ECHO_DBZ (no echo = 0).
    private fun toGrid(scan: Scan): FloatArray {
        val grid = FloatArray(GRID_CELLS * GRID_CELLS)
        val half = GRID_CELLS / 2.0f
        for (row in 0 until GRID_CELLS) {
            for (column in 0 until GRID_CELLS) {
                var sum = 0.0f
                for (sub in 0 until 4) {
                    val x = (column - half + 0.25f + 0.5f * (sub % 2)) * CELL_KM
                    val y = (row - half + 0.25f + 0.5f * (sub / 2)) * CELL_KM
                    val value = scan.valueAt(x, y)
                    if (value >= 2) {
                        sum += (value / 2.0f - 32.0f - ECHO_DBZ).coerceAtLeast(0.0f)
                    }
                }
                grid[row * GRID_CELLS + column] = sum / 4.0f
            }
        }
        return grid
    }

    // Find where each square of `older` moved to in `newer` (best correlation within the
    // distance it could have traveled) and add a vector for each confident match.
    private fun matchBlocks(
        older: FloatArray,
        newer: FloatArray,
        minutes: Float,
        offset: FloatArray,
        weight: Float,
        out: MutableList<Vector>
    ) {
        if (minutes < PAIR_MIN_MINUTES - 1 || minutes > PAIR_MAX_MINUTES + 1) {
            return
        }
        val n = GRID_CELLS
        val search = min(MAX_SEARCH, ceil(MAX_SPEED * minutes / CELL_KM).toInt())
        val side = 2 * search + 1
        val scores = FloatArray(side * side)
        val count = (BLOCK * BLOCK).toFloat()
        var top = 0
        while (top + BLOCK <= n) {
            var left = 0
            while (left + BLOCK <= n) {
                val centerX = (left + BLOCK / 2.0f - n / 2.0f) * CELL_KM
                val centerY = (top + BLOCK / 2.0f - n / 2.0f) * CELL_KM
                if (hypot(centerX, centerY) >= CLUTTER_KM) {
                    var sumA = 0.0f
                    var sumAA = 0.0f
                    var echoes = 0
                    for (j in 0 until BLOCK) {
                        val rowStart = (top + j) * n + left
                        for (i in 0 until BLOCK) {
                            val a = older[rowStart + i]
                            sumA += a
                            sumAA += a * a
                            if (a > 0.0f) {
                                echoes += 1
                            }
                        }
                    }
                    val varianceA = sumAA - sumA * sumA / count
                    if (echoes >= MIN_ECHO_CELLS && varianceA > 1e-3f) {
                        var best = -2.0f
                        var bestIndex = -1
                        for (dy in -search..search) {
                            for (dx in -search..search) {
                                val index = (dy + search) * side + dx + search
                                val shiftedLeft = left + dx
                                val shiftedTop = top + dy
                                var score = -2.0f
                                if (shiftedLeft >= 0 && shiftedTop >= 0 && shiftedLeft + BLOCK <= n && shiftedTop + BLOCK <= n) {
                                    var sumB = 0.0f
                                    var sumBB = 0.0f
                                    var sumAB = 0.0f
                                    for (j in 0 until BLOCK) {
                                        val rowA = (top + j) * n + left
                                        val rowB = (shiftedTop + j) * n + shiftedLeft
                                        for (i in 0 until BLOCK) {
                                            val a = older[rowA + i]
                                            val b = newer[rowB + i]
                                            sumB += b
                                            sumBB += b * b
                                            sumAB += a * b
                                        }
                                    }
                                    val varianceB = sumBB - sumB * sumB / count
                                    if (varianceB > 1e-3f) {
                                        score = (sumAB - sumA * sumB / count) / sqrt(varianceA * varianceB)
                                    }
                                }
                                scores[index] = score
                                if (score > best) {
                                    best = score
                                    bestIndex = index
                                }
                            }
                        }
                        val bestDx = bestIndex % side - search
                        val bestDy = bestIndex / side - search
                        // a best match on the edge of the search area means the real one may be further away
                        if (best >= MIN_CORRELATION && abs(bestDx) < search && abs(bestDy) < search) {
                            val moveX = bestDx + peakOffset(scores[bestIndex - 1], best, scores[bestIndex + 1])
                            val moveY = bestDy + peakOffset(scores[bestIndex - side], best, scores[bestIndex + side])
                            out.add(
                                Vector(
                                    offset[0] + centerX,
                                    offset[1] + centerY,
                                    moveX * CELL_KM / minutes,
                                    moveY * CELL_KM / minutes,
                                    best * weight
                                )
                            )
                        }
                    }
                }
                left += BLOCK_STRIDE
            }
            top += BLOCK_STRIDE
        }
    }

    // sub-cell position of a correlation peak from a parabola through it and its neighbors
    private fun peakOffset(before: Float, peak: Float, after: Float): Float {
        if (before < -1.5f || after < -1.5f) {
            return 0.0f
        }
        val curvature = before - 2.0f * peak + after
        return if (curvature < 0.0f) ((before - after) / (2.0f * curvature)).coerceIn(-0.5f, 0.5f) else 0.0f
    }

    // Drop vectors that disagree with the ones around them, and still ones (ground clutter)
    // when everything else is moving.
    private fun cleanVectors(vectors: List<Vector>): List<Vector> {
        if (vectors.size < MIN_VECTORS) {
            return vectors
        }
        val buckets = vectors.groupBy { bucketKey(it.x, it.y) }
        val consistent = vectors.filter { vector ->
            val column = Math.floorDiv(vector.x.toInt(), NEIGHBOR_KM.toInt())
            val row = Math.floorDiv(vector.y.toInt(), NEIGHBOR_KM.toInt())
            val near = mutableListOf<Vector>()
            for (dRow in -1..1) {
                for (dColumn in -1..1) {
                    buckets[keyOf(column + dColumn, row + dRow)]?.forEach {
                        if (it !== vector && hypot(it.x - vector.x, it.y - vector.y) <= NEIGHBOR_KM) {
                            near.add(it)
                        }
                    }
                }
            }
            if (near.size < 3) {
                true
            } else {
                val u = weightedMedian(near) { it.u }
                val v = weightedMedian(near) { it.v }
                hypot(vector.u - u, vector.v - v) <= MAX_DEVIATION
            }
        }
        if (consistent.size < MIN_VECTORS) {
            return consistent
        }
        val u = weightedMedian(consistent) { it.u }
        val v = weightedMedian(consistent) { it.v }
        return if (hypot(u, v) >= MOVING_SPEED) {
            consistent.filter { hypot(it.u, it.v) >= STILL_SPEED }
        } else {
            consistent
        }
    }

    private fun bucketKey(x: Float, y: Float): Long =
        keyOf(Math.floorDiv(x.toInt(), NEIGHBOR_KM.toInt()), Math.floorDiv(y.toInt(), NEIGHBOR_KM.toInt()))

    private fun keyOf(column: Int, row: Int): Long = (column.toLong() shl 32) or (row.toLong() and 0xFFFFFFFFL)

    private fun weightedMedian(vectors: List<Vector>, value: (Vector) -> Float): Float {
        val sorted = vectors.sortedBy(value)
        val half = sorted.sumOf { it.weight.toDouble() } / 2.0
        var total = 0.0
        for (vector in sorted) {
            total += vector.weight
            if (total >= half) {
                return value(vector)
            }
        }
        return value(sorted.last())
    }

    // Smooth motion map over all the radars: a Gaussian-weighted average of nearby vectors,
    // leaning towards the overall motion where there are few or none.
    private fun motionField(vectors: List<Vector>, scans: List<List<Scan>>, offsets: List<FloatArray?>): MotionField? {
        if (vectors.size < MIN_VECTORS) {
            return null
        }
        val overallU = weightedMedian(vectors) { it.u }
        val overallV = weightedMedian(vectors) { it.v }
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        scans.forEachIndexed { radar, chain ->
            val scan = chain.firstOrNull() ?: return@forEachIndexed
            val offset = offsets[radar] ?: return@forEachIndexed
            val reach = scan.bins * scan.binKm
            minX = min(minX, offset[0] - reach)
            minY = min(minY, offset[1] - reach)
            maxX = maxOf(maxX, offset[0] + reach)
            maxY = maxOf(maxY, offset[1] + reach)
        }
        val columns = ceil((maxX - minX) / FIELD_SPACING_KM).toInt() + 1
        val rows = ceil((maxY - minY) / FIELD_SPACING_KM).toInt() + 1
        val u = FloatArray(columns * rows)
        val v = FloatArray(columns * rows)
        val reach = 3.0f * FIELD_SIGMA_KM
        val twoSigmaSquared = 2.0f * FIELD_SIGMA_KM * FIELD_SIGMA_KM
        val buckets = vectors.groupBy {
            keyOf(Math.floorDiv((it.x - minX).toInt(), reach.toInt()), Math.floorDiv((it.y - minY).toInt(), reach.toInt()))
        }
        for (row in 0 until rows) {
            val y = minY + row * FIELD_SPACING_KM
            for (column in 0 until columns) {
                val x = minX + column * FIELD_SPACING_KM
                var sumU = FIELD_PRIOR_WEIGHT * overallU
                var sumV = FIELD_PRIOR_WEIGHT * overallV
                var sumWeight = FIELD_PRIOR_WEIGHT
                val bucketColumn = Math.floorDiv((x - minX).toInt(), reach.toInt())
                val bucketRow = Math.floorDiv((y - minY).toInt(), reach.toInt())
                for (dRow in -1..1) {
                    for (dColumn in -1..1) {
                        buckets[keyOf(bucketColumn + dColumn, bucketRow + dRow)]?.forEach {
                            val dx = it.x - x
                            val dy = it.y - y
                            val distanceSquared = dx * dx + dy * dy
                            if (distanceSquared < reach * reach) {
                                val weight = it.weight * exp(-distanceSquared / twoSigmaSquared)
                                sumU += weight * it.u
                                sumV += weight * it.v
                                sumWeight += weight
                            }
                        }
                    }
                }
                u[row * columns + column] = sumU / sumWeight
                v[row * columns + column] = sumV / sumWeight
            }
        }
        return MotionField(minX, minY, columns, rows, u, v)
    }

    // motion in km per minute (east, north) on a regular grid, sampled with bilinear interpolation
    private class MotionField(
        private val originX: Float,
        private val originY: Float,
        private val columns: Int,
        private val rows: Int,
        private val u: FloatArray,
        private val v: FloatArray
    ) {
        fun sample(x: Float, y: Float, out: FloatArray) {
            val fx = ((x - originX) / FIELD_SPACING_KM).coerceIn(0.0f, columns - 1.001f)
            val fy = ((y - originY) / FIELD_SPACING_KM).coerceIn(0.0f, rows - 1.001f)
            val column = fx.toInt()
            val row = fy.toInt()
            val tx = fx - column
            val ty = fy - row
            val i00 = row * columns + column
            val i10 = i00 + 1
            val i01 = i00 + columns
            val i11 = i01 + 1
            out[0] = (u[i00] * (1 - tx) + u[i10] * tx) * (1 - ty) + (u[i01] * (1 - tx) + u[i11] * tx) * ty
            out[1] = (v[i00] * (1 - tx) + v[i10] * tx) * (1 - ty) + (v[i01] * (1 - tx) + v[i11] * tx) * ty
        }
    }

    // One forecast per lead time (minutes after the scan): each bin takes the value found
    // upstream along the motion at its position.
    private suspend fun advect(scan: Scan, offset: FloatArray, field: MotionField, leads: FloatArray): List<ByteArray> {
        val size = scan.radials * scan.bins
        val east = FloatArray(scan.radials) { sin(scan.centerAzimuthRadians(it)).toFloat() }
        val north = FloatArray(scan.radials) { cos(scan.centerAzimuthRadians(it)).toFloat() }
        // the motion at each bin doesn't change with lead time
        val us = FloatArray(size)
        val vs = FloatArray(size)
        val motion = FloatArray(2)
        for (radial in 0 until scan.radials) {
            for (bin in 0 until scan.bins) {
                val index = radial * scan.bins + bin
                val range = (bin + 0.5f) * scan.binKm
                field.sample(range * east[radial] + offset[0], range * north[radial] + offset[1], motion)
                us[index] = motion[0]
                vs[index] = motion[1]
            }
        }
        return leads.map { lead ->
            coroutineContext.ensureActive()
            val out = ByteArray(size)
            for (radial in 0 until scan.radials) {
                for (bin in 0 until scan.bins) {
                    val index = radial * scan.bins + bin
                    val range = (bin + 0.5f) * scan.binKm
                    out[index] = scan.valueAt(
                        range * east[radial] - us[index] * lead,
                        range * north[radial] - vs[index] * lead
                    ).toByte()
                }
            }
            out
        }
    }

    //
    // Drawing
    //

    // Fill a render's radar buffers from 8-bit values laid out like Scan.data. Same geometry as
    // NexradDecodeEightBit.andCreateRadials (runs of equal values become one quad), so forecast
    // frames line up exactly with decoded ones. Returns the number of quads.
    fun createRadials(buffers: OglRadarBuffers, scan: Scan, values: ByteArray): Int {
        buffers.putBackgroundColor()
        val binSize = buffers.binSize
        var totalBins = 0
        var positionIndex = 0
        var colorIndex = 0
        for (radial in 0 until scan.radials) {
            val angle = scan.angles[radial]
            val angleNext = if (radial < scan.radials - 1) scan.angles[radial + 1] else scan.angles[0]
            val angleCos = cos(Math.toRadians(angle.toDouble())).toFloat()
            val angleSin = sin(Math.toRadians(angle.toDouble())).toFloat()
            val angleNextCos = cos(Math.toRadians(angleNext.toDouble())).toFloat()
            val angleNextSin = sin(Math.toRadians(angleNext.toDouble())).toFloat()
            val start = radial * scan.bins
            var level = values[start]
            var levelCount = 0
            var binStart = binSize
            for (bin in 0 until scan.bins) {
                val current = values[start + bin]
                if (current == level) {
                    levelCount += 1
                } else {
                    val binEnd = binStart + binSize * levelCount
                    buffers.floatBuffer.putFloat(positionIndex, binStart * angleNextCos)
                    buffers.floatBuffer.putFloat(positionIndex + 4, binStart * angleNextSin)
                    buffers.floatBuffer.putFloat(positionIndex + 8, binEnd * angleNextCos)
                    buffers.floatBuffer.putFloat(positionIndex + 12, binEnd * angleNextSin)
                    buffers.floatBuffer.putFloat(positionIndex + 16, binEnd * angleCos)
                    buffers.floatBuffer.putFloat(positionIndex + 20, binEnd * angleSin)
                    buffers.floatBuffer.putFloat(positionIndex + 24, binStart * angleCos)
                    buffers.floatBuffer.putFloat(positionIndex + 28, binStart * angleSin)
                    positionIndex += 32
                    repeat(4) {
                        buffers.putColorsByIndex(colorIndex, level.toInt())
                        colorIndex += 3
                    }
                    totalBins += 1
                    level = current
                    binStart = bin * binSize
                    levelCount = 1
                }
            }
        }
        return totalBins
    }
}
