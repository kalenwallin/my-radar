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
import android.graphics.Color
import joshuatee.wx.external.ExternalPolygon
import joshuatee.wx.objects.LatLon
import joshuatee.wx.util.ProjectionNumbers
import joshuatee.wx.util.UtilityLog
import joshuatee.wx.util.UtilityNetworkIO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot

//
// Watches and zone-based warnings for the simple radar, shaded by county / forecast zone.
//
// These alerts are issued for whole counties or zones, so api.weather.gov gives a list of zone
// codes (UGC, e.g. NEZ052 or NEC055) instead of an outline. Zone outlines are downloaded once,
// simplified and cached in cacheDir. Storm-based warnings (tornado, severe thunderstorm, flash
// flood, snow squall) keep wX's own polygon outlines instead.
//
internal class SimpleRadarAlerts(private val context: Context) {

    // NWS hazard map colors (https://www.weather.gov/help-map). Lowest priority first: that's the
    // draw order, so where alerts overlap the more serious one ends up on top.
    enum class Kind(val event: String, val color: Int, val bannerColor: Int) {
        FLOOD_WATCH("Flood Watch", Color.rgb(46, 139, 87), Color.rgb(27, 94, 32)),
        WINTER_STORM_WATCH("Winter Storm Watch", Color.rgb(70, 130, 180), Color.rgb(40, 85, 130)),
        SEVERE_THUNDERSTORM_WATCH("Severe Thunderstorm Watch", Color.rgb(219, 112, 147), Color.rgb(160, 60, 95)),
        TORNADO_WATCH("Tornado Watch", Color.rgb(255, 255, 0), Color.rgb(140, 110, 0)),
        ICE_STORM_WARNING("Ice Storm Warning", Color.rgb(139, 0, 139), Color.rgb(123, 31, 162)),
        WINTER_STORM_WARNING("Winter Storm Warning", Color.rgb(255, 105, 180), Color.rgb(194, 24, 91)),
        BLIZZARD_WARNING("Blizzard Warning", Color.rgb(255, 69, 0), Color.rgb(216, 67, 21));

        companion object {
            val byEvent = entries.associateBy { it.event }
        }
    }

    // one alert; rings are outer boundaries of its zones (lat, lon with west negative)
    class AreaAlert(
        val kind: Kind,
        val url: String,
        val endsMillis: Long,
        val text: AlertText,
        val rings: List<List<LatLon>>
    )

    // What an alert says, from the "properties" of an api.weather.gov alert.
    class AlertText(
        val headline: String,
        val area: String,
        val sender: String,
        val description: String,
        val instruction: String
    ) {
        companion object {
            fun from(properties: JSONObject) = AlertText(
                // "...WINTER STORM WARNING REMAINS IN EFFECT UNTIL 6 AM CST SATURDAY..."
                properties.optJSONObject("parameters")?.optJSONArray("NWSheadline")?.optString(0, "") ?: "",
                string(properties, "areaDesc"),
                string(properties, "senderName"),
                reflow(string(properties, "description")),
                reflow(string(properties, "instruction"))
            )

            // The text of one alert (by its url / id) in a downloaded alert list, e.g. the
            // storm-based warnings wX keeps in PolygonWarning.
            fun find(alertsJson: String, url: String): AlertText? = try {
                val features = JSONObject(alertsJson).optJSONArray("features")
                (0 until (features?.length() ?: 0))
                    .map { features!!.getJSONObject(it) }
                    .firstOrNull { it.optString("id") == url }
                    ?.optJSONObject("properties")
                    ?.let(::from)
            } catch (e: Exception) {
                UtilityLog.handleException(e)
                null
            }

            // optString gives "null" for a JSON null
            fun string(properties: JSONObject, name: String): String =
                if (properties.isNull(name)) "" else properties.optString(name, "")

            // NWS text is hard-wrapped at ~69 columns; keep the paragraphs, drop the wrapping
            private fun reflow(text: String): String = text.trim().split(Regex("\\n\\s*\\n"))
                .joinToString("\n\n") { it.replace(Regex("\\s*\\n\\s*"), " ").trim() }
        }
    }

    companion object {
        private const val ALERTS_URL = "https://api.weather.gov/alerts/active?event="
        private const val ZONES_URL = "https://api.weather.gov/zones/"
        private const val REFRESH_MS = 3 * 60 * 1000L

        // ~300 m; plenty for county-sized shapes and keeps them small
        private const val SIMPLIFY_DEGREES = 0.003
        private const val FILL_STRENGTH = 0.3f
    }

    @Volatile
    var alerts: List<AreaAlert> = listOf()
        private set

    // bumped each time alerts is replaced, so callers know when to redraw
    @Volatile
    var version = 0
        private set
    private val refreshLock = Mutex()
    private var lastRefresh = 0L
    private var lastStates = setOf<String>()
    private val zoneDir = File(context.cacheDir, "simple_radar_zones")
    private val zoneShapes = ConcurrentHashMap<String, List<List<LatLon>>>()

    //
    // Download
    //

    // Fetch active alerts for the given states (2-letter codes) and the outlines of their zones.
    // Returns true if the alert list was replaced.
    suspend fun refresh(states: Set<String>, force: Boolean = false): Boolean = refreshLock.withLock {
        val now = System.currentTimeMillis()
        if (!force && states == lastStates && now - lastRefresh < REFRESH_MS) {
            return@withLock false
        }
        val text = UtilityNetworkIO.getStringFromUrlBaseNoHeader1(
            ALERTS_URL + Kind.entries.joinToString(",") { it.event.replace(" ", "%20") }
        )
        if (text == "") {
            return@withLock false
        }
        val parsed = try {
            parseAlerts(text, states, now)
        } catch (e: Exception) {
            UtilityLog.handleException(e)
            return@withLock false
        }
        val semaphore = Semaphore(6)
        val shapes = coroutineScope {
            parsed.flatMap { it.second }.distinct().map { code ->
                async { code to semaphore.withPermit { zoneShape(code) } }
            }.awaitAll().toMap()
        }
        alerts = parsed.map { (alert, codes) ->
            AreaAlert(alert.kind, alert.url, alert.endsMillis, alert.text, codes.flatMap { shapes[it] ?: listOf() })
        }.filter { it.rings.isNotEmpty() }.sortedBy { it.kind.ordinal }
        version += 1
        lastRefresh = now
        lastStates = states
        true
    }

    private fun parseAlerts(text: String, states: Set<String>, now: Long): List<Pair<AreaAlert, List<String>>> {
        val result = mutableListOf<Pair<AreaAlert, List<String>>>()
        val features = JSONObject(text).optJSONArray("features") ?: return result
        for (i in 0 until features.length()) {
            val feature = features.getJSONObject(i)
            val properties = feature.optJSONObject("properties") ?: continue
            val kind = Kind.byEvent[properties.optString("event")] ?: continue
            if (properties.optString("status") != "Actual" || properties.optString("messageType") == "Cancel") {
                continue
            }
            val ends = parseTime(
                AlertText.string(properties, "ends").ifEmpty { AlertText.string(properties, "expires") }
            )
            if (ends != 0L && ends < now) {
                continue
            }
            val ugc = properties.optJSONObject("geocode")?.optJSONArray("UGC") ?: continue
            val codes = (0 until ugc.length()).map { ugc.getString(it) }
                .filter { it.length == 6 && it.substring(0, 2) in states && (it[2] == 'C' || it[2] == 'Z') }
            if (codes.isNotEmpty()) {
                result.add(
                    Pair(AreaAlert(kind, feature.optString("id"), ends, AlertText.from(properties), listOf()), codes)
                )
            }
        }
        return result
    }

    private fun parseTime(time: String): Long = try {
        OffsetDateTime.parse(time).toInstant().toEpochMilli()
    } catch (e: Exception) {
        0L
    }

    // Outline of one county ("NEC055") or forecast zone ("NEZ052"), from memory, disk or the API.
    private fun zoneShape(code: String): List<List<LatLon>>? {
        zoneShapes[code]?.let { return it }
        val file = File(zoneDir, code)
        val rings = try {
            if (file.exists()) {
                decodeRings(file.readText())
            } else {
                val type = if (code[2] == 'C') "county" else "forecast"
                val text = UtilityNetworkIO.getStringFromUrlBaseNoHeader1("$ZONES_URL$type/$code")
                if (text == "") {
                    return null
                }
                val downloaded = parseGeometry(JSONObject(text).optJSONObject("geometry"))
                    .map { simplify(it, SIMPLIFY_DEGREES) }
                    .filter { it.size >= 3 }
                zoneDir.mkdirs()
                file.writeText(encodeRings(downloaded))
                downloaded
            }
        } catch (e: Exception) {
            UtilityLog.handleException(e)
            return null
        }
        zoneShapes[code] = rings
        return rings
    }

    // GeoJSON Polygon / MultiPolygon -> outer rings (holes are ignored)
    private fun parseGeometry(geometry: JSONObject?): List<List<LatLon>> {
        if (geometry == null) {
            return listOf()
        }
        val coordinates = geometry.optJSONArray("coordinates") ?: return listOf()
        val polygons = when (geometry.optString("type")) {
            "Polygon" -> listOf(coordinates)
            "MultiPolygon" -> (0 until coordinates.length()).map { coordinates.getJSONArray(it) }
            else -> listOf()
        }
        return polygons.mapNotNull { polygon -> polygon.optJSONArray(0)?.let(::parseRing) }
    }

    private fun parseRing(ring: JSONArray): List<LatLon> = (0 until ring.length()).map {
        val point = ring.getJSONArray(it)
        LatLon(point.getDouble(1), point.getDouble(0))
    }

    // "lat,lon lat,lon;lat,lon ..." with rings separated by ';'
    private fun encodeRings(rings: List<List<LatLon>>): String = rings.joinToString(";") { ring ->
        ring.joinToString(" ") { "%.4f,%.4f".format(java.util.Locale.US, it.lat, it.lon) }
    }

    private fun decodeRings(text: String): List<List<LatLon>> = text.split(";").filter { it.isNotBlank() }.map { ring ->
        ring.split(" ").map {
            val (lat, lon) = it.split(",")
            LatLon(lat.toDouble(), lon.toDouble())
        }
    }

    // Douglas-Peucker on lat/lon
    private fun simplify(points: List<LatLon>, tolerance: Double): List<LatLon> {
        if (points.size < 4) {
            return points
        }
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.lastIndex] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(Pair(0, points.lastIndex))
        while (stack.isNotEmpty()) {
            val (start, end) = stack.removeLast()
            var maxDistance = 0.0
            var index = -1
            for (i in start + 1 until end) {
                val distance = distanceToSegment(points[i], points[start], points[end])
                if (distance > maxDistance) {
                    maxDistance = distance
                    index = i
                }
            }
            if (index != -1 && maxDistance > tolerance) {
                keep[index] = true
                stack.addLast(Pair(start, index))
                stack.addLast(Pair(index, end))
            }
        }
        return points.filterIndexed { i, _ -> keep[i] }
    }

    private fun distanceToSegment(p: LatLon, a: LatLon, b: LatLon): Double {
        val dx = b.lon - a.lon
        val dy = b.lat - a.lat
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared == 0.0) {
            return hypot(p.lon - a.lon, p.lat - a.lat)
        }
        val t = (((p.lon - a.lon) * dx + (p.lat - a.lat) * dy) / lengthSquared).coerceIn(0.0, 1.0)
        return hypot(p.lon - (a.lon + t * dx), p.lat - (a.lat + t * dy))
    }

    //
    // Lookups
    //

    // The most serious alert whose area contains latLon (west longitudes negative).
    fun alertAt(latLon: LatLon): AreaAlert? = alertsAt(latLon).firstOrNull()

    // Every alert whose area contains latLon, most serious first.
    fun alertsAt(latLon: LatLon): List<AreaAlert> = alerts.asReversed().filter { alert ->
        alert.rings.any { ExternalPolygon.polygonContainsPoint(latLon, it) }
    }

    val activeKinds: List<Kind> get() = alerts.map { it.kind }.distinct().sortedByDescending { it.ordinal }

    //
    // Drawing
    //

    // Shapes in the main radar's projection: dimmed fills (drawn under the radar) and
    // full-color outlines (drawn over it).
    fun buildOverlay(projection: ProjectionNumbers, backgroundColor: Int, lineWidth: Float): NexradRender.AreaOverlay? {
        val current = alerts
        if (current.isEmpty()) {
            return null
        }
        val fillPositions = FloatList()
        val fillColors = ByteList()
        val linePositions = FloatList()
        val lineColors = ByteList()
        current.forEach { alert ->
            val fill = blend(backgroundColor, alert.kind.color, FILL_STRENGTH)
            alert.rings.forEach { ring ->
                val xs = FloatArray(ring.size)
                val ys = FloatArray(ring.size)
                ring.forEachIndexed { i, point ->
                    // projection math wants west longitudes positive; drawing has north as +y
                    val projected = Projection.computeMercatorNumbersF(point.lat, -point.lon, projection)
                    xs[i] = projected[0]
                    ys[i] = -projected[1]
                }
                triangulate(xs, ys).forEach {
                    fillPositions.add(xs[it], ys[it])
                    fillColors.add(fill)
                }
                for (i in xs.indices) {
                    val j = (i + 1) % xs.size
                    linePositions.add(xs[i], ys[i])
                    linePositions.add(xs[j], ys[j])
                    lineColors.add(alert.kind.color)
                    lineColors.add(alert.kind.color)
                }
            }
        }
        return NexradRender.AreaOverlay(
            fillPositions.toBuffer(), fillColors.toBuffer(), fillColors.count,
            linePositions.toBuffer(), lineColors.toBuffer(), lineColors.count,
            lineWidth
        )
    }

    private fun blend(background: Int, color: Int, amount: Float): Int = Color.rgb(
        (Color.red(background) + (Color.red(color) - Color.red(background)) * amount).toInt(),
        (Color.green(background) + (Color.green(color) - Color.green(background)) * amount).toInt(),
        (Color.blue(background) + (Color.blue(color) - Color.blue(background)) * amount).toInt()
    )

    // Ear clipping for a simple polygon (no holes). Returns vertex indices, 3 per triangle.
    private fun triangulate(xs: FloatArray, ys: FloatArray): List<Int> {
        var n = xs.size
        // drop a closing point that repeats the first
        if (n > 3 && xs[0] == xs[n - 1] && ys[0] == ys[n - 1]) {
            n -= 1
        }
        if (n < 3) {
            return listOf()
        }
        var area = 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            area += xs[i].toDouble() * ys[j] - xs[j].toDouble() * ys[i]
        }
        val remaining = if (area > 0) MutableList(n) { it } else MutableList(n) { n - 1 - it }
        val triangles = mutableListOf<Int>()
        var i = 0
        var misses = 0
        while (remaining.size > 3) {
            val size = remaining.size
            val a = remaining[(i + size - 1) % size]
            val b = remaining[i % size]
            val c = remaining[(i + 1) % size]
            if (isEar(a, b, c, remaining, xs, ys)) {
                triangles.add(a)
                triangles.add(b)
                triangles.add(c)
                remaining.removeAt(i % size)
                misses = 0
                if (i >= remaining.size) {
                    i = 0
                }
            } else {
                i = (i + 1) % size
                misses += 1
                if (misses > size) {
                    // degenerate leftovers (self-touching after simplification): fan them
                    for (k in 1 until remaining.size - 1) {
                        triangles.add(remaining[0])
                        triangles.add(remaining[k])
                        triangles.add(remaining[k + 1])
                    }
                    return triangles
                }
            }
        }
        triangles.addAll(remaining)
        return triangles
    }

    private fun isEar(a: Int, b: Int, c: Int, remaining: List<Int>, xs: FloatArray, ys: FloatArray): Boolean {
        val cross = (xs[b] - xs[a]) * (ys[c] - ys[b]) - (ys[b] - ys[a]) * (xs[c] - xs[b])
        if (cross <= 0.0f) {
            return false
        }
        for (p in remaining) {
            if (p == a || p == b || p == c) {
                continue
            }
            if ((xs[p] == xs[a] && ys[p] == ys[a]) || (xs[p] == xs[b] && ys[p] == ys[b]) || (xs[p] == xs[c] && ys[p] == ys[c])) {
                continue
            }
            if (inTriangle(xs[p], ys[p], xs[a], ys[a], xs[b], ys[b], xs[c], ys[c])) {
                return false
            }
        }
        return true
    }

    private fun inTriangle(
        px: Float, py: Float,
        ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float
    ): Boolean {
        val d1 = (px - bx) * (ay - by) - (ax - bx) * (py - by)
        val d2 = (px - cx) * (by - cy) - (bx - cx) * (py - cy)
        val d3 = (px - ax) * (cy - ay) - (cx - ax) * (py - ay)
        val hasNegative = d1 < 0 || d2 < 0 || d3 < 0
        val hasPositive = d1 > 0 || d2 > 0 || d3 > 0
        return !(hasNegative && hasPositive)
    }

    // small growable buffers for GL vertex data
    private class FloatList {
        private var data = FloatArray(1024)
        private var size = 0

        fun add(x: Float, y: Float) {
            if (size + 2 > data.size) {
                data = data.copyOf(data.size * 2)
            }
            data[size++] = x
            data[size++] = y
        }

        fun toBuffer(): java.nio.FloatBuffer {
            val buffer = ByteBuffer.allocateDirect(maxOf(size, 2) * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            buffer.put(data, 0, size)
            buffer.position(0)
            return buffer
        }
    }

    private class ByteList {
        private var data = ByteArray(1536)
        var count = 0
            private set

        fun add(color: Int) {
            if ((count + 1) * 3 > data.size) {
                data = data.copyOf(data.size * 2)
            }
            data[count * 3] = Color.red(color).toByte()
            data[count * 3 + 1] = Color.green(color).toByte()
            data[count * 3 + 2] = Color.blue(color).toByte()
            count += 1
        }

        fun toBuffer(): ByteBuffer {
            val buffer = ByteBuffer.allocateDirect(maxOf(count, 1) * 3).order(ByteOrder.nativeOrder())
            buffer.put(data, 0, count * 3)
            buffer.position(0)
            return buffer
        }
    }
}
