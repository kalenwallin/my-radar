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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.SystemClock
import joshuatee.wx.util.ProjectionNumbers
import joshuatee.wx.util.UtilityLog
import joshuatee.wx.util.UtilityNetworkIO
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.tan

//
// Simple radar: satellite imagery drawn underneath the radar. Off unless picked in the menu.
//
//  - CLOUDS: GOES infrared cloud imagery from NOAA nowCOAST, a new image about every five
//    minutes. It follows the loop (each frame shows the image closest to its time).
//  - AERIAL: aerial ground photos from the USGS National Map.
//
// Both can be shown together: the photos with the clouds over them, thicker cloud hiding more.
//
// Both come as standard 256 pixel web map tiles. The radar is drawn in the same (Mercator)
// projection, so a tile is a plain rectangle in the radar's coordinates.
//
// Tiles are downloaded in the background, kept in the app's cache folder and drawn as
// textures by NexradRender.onDrawFrame (draw and onSurfaceCreated run on its GL thread).
//
internal class SimpleRadarImagery(context: Context, private val requestRender: () -> Unit) {

    // `low`..`high` is stretched to black..white and then dimmed by `brightness`, so the
    // radar colors and map lines stay readable on top
    enum class Kind(
        val folder: String,
        val maxZoom: Int,
        val low: Float,
        val high: Float,
        val brightness: Float,
        val keepMillis: Long
    ) {
        // clear ground is mid gray in the infrared image; stretch it down to near black
        CLOUDS("clouds", 7, 0.33f, 0.80f, 0.9f, 3 * 60 * 60 * 1000L),
        AERIAL("aerial", 15, 0.0f, 1.0f, 0.6f, 30 * 24 * 60 * 60 * 1000L)
    }

    companion object {
        private const val CLOUDS_URL = "https://nowcoast.noaa.gov/geoserver/satellite/wms"
        private const val CLOUDS_LAYER = "goes_longwave_imagery"
        private const val AERIAL_URL =
            "https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer/tile"
        private const val MIN_ZOOM = 2

        // tiles are drawn at up to this many screen pixels across before the next zoom level is used
        private const val MAX_TILE_SCREEN_PIXELS = 512.0
        private const val MAX_VISIBLE_TILES = 120
        private const val MAX_TEXTURES = 220
        private const val MAX_UPLOADS_PER_FRAME = 12
        private const val RETRY_MILLIS = 30_000L
        private const val MAX_CACHE_BYTES = 200L * 1024 * 1024

        // a loop frame uses the newest image that is not more than this much later than it
        private const val TIME_TOLERANCE_MILLIS = 150_000L

        // half the width of the web map world, in meters
        private const val WORLD_HALF_METERS = 20037508.342789244

        private const val VERTEX_SHADER =
            "uniform mat4 uMVPMatrix;" +
                    "attribute vec2 a_Position;" +
                    "attribute vec2 a_TexCoord;" +
                    "varying vec2 v_TexCoord;" +
                    "void main() {" +
                    "  gl_Position = uMVPMatrix * vec4(a_Position, 0.0, 1.0);" +
                    "  v_TexCoord = a_TexCoord;" +
                    "}"
        private const val FRAGMENT_SHADER =
            "precision mediump float;" +
                    "uniform sampler2D u_Texture;" +
                    "uniform vec3 u_Levels;" + // low, 1 / (high - low), brightness
                    "uniform float u_Overlay;" + // 1: how bright a pixel is is also how much it covers
                    "varying vec2 v_TexCoord;" +
                    "void main() {" +
                    "  vec3 c = texture2D(u_Texture, v_TexCoord).rgb;" +
                    "  c = clamp((c - u_Levels.x) * u_Levels.y, 0.0, 1.0);" +
                    "  gl_FragColor = vec4(c * u_Levels.z, mix(1.0, c.r, u_Overlay));" +
                    "}"

        // The times (oldest first) cloud images are available for; empty if the download failed.
        fun downloadCloudTimes(): LongArray = try {
            val xml = UtilityNetworkIO.getBytesFromUrl("$CLOUDS_URL?service=WMS&version=1.3.0&request=GetCapabilities")
                ?.toString(Charsets.UTF_8) ?: ""
            val layer = xml.indexOf("<Name>$CLOUDS_LAYER</Name>")
            val start = if (layer < 0) -1 else xml.indexOf("<Dimension name=\"time\"", layer)
            val open = if (start < 0) -1 else xml.indexOf('>', start)
            val end = if (open < 0) -1 else xml.indexOf("</Dimension>", open)
            if (end < 0) {
                LongArray(0)
            } else {
                xml.substring(open + 1, end).split(",").flatMap { parseTimes(it.trim()) }
                    .distinct().sorted().toLongArray()
            }
        } catch (e: Exception) {
            UtilityLog.handleException(e)
            LongArray(0)
        }

        // one time, or "start/end/step"
        private fun parseTimes(text: String): List<Long> {
            val parts = text.split("/")
            if (parts.size != 3) {
                return if (text.isEmpty()) listOf() else listOf(Instant.parse(text).toEpochMilli())
            }
            val start = Instant.parse(parts[0]).toEpochMilli()
            val end = Instant.parse(parts[1]).toEpochMilli()
            val step = Duration.parse(parts[2]).toMillis().coerceAtLeast(60_000L)
            // only the recent part matters
            return (maxOf(start, end - 500 * step)..end step step).toList()
        }

        // Mercator "degrees": equal to the latitude near the equator, 180 at the top of the web map
        private fun mercatorDegrees(latitude: Double): Double =
            180.0 / PI * ln(tan(PI / 4.0 + latitude * (PI / 180.0) / 2.0))
    }

    // what to draw, bottom first; empty: nothing
    @Volatile
    var kinds = listOf<Kind>()

    @Volatile
    var cloudTimes = LongArray(0)

    // show the clouds as they were at this time (0: the newest image)
    @Volatile
    var targetTime = 0L

    // time is 0 for the aerial photos
    private data class Tile(val kind: Kind, val time: Long, val zoom: Int, val x: Int, val y: Int) {
        val place get() = (kind.ordinal.toLong() shl 56) or (zoom.toLong() shl 48) or (x.toLong() shl 24) or y.toLong()
    }

    private class Loaded(val tile: Tile, val bitmap: Bitmap)

    private val cacheFolder = File(context.cacheDir, "simple_radar_imagery")
    private val executor = Executors.newFixedThreadPool(4) { Thread(it, "simple-radar-imagery").apply { isDaemon = true } }
    private val loaded = ConcurrentLinkedQueue<Loaded>()
    private val loading = ConcurrentHashMap.newKeySet<Tile>()
    private val retryAfter = ConcurrentHashMap<Tile, Long>()

    // the tiles the latest frame asked for; a queued download that is no longer wanted is skipped
    @Volatile
    private var wanted = setOf<Tile>()

    // GL thread only. Least recently drawn first.
    private val textures = LinkedHashMap<Tile, Int>(64, 0.75f, true)

    // the tile last drawn at each place, shown until a newer cloud image for that place arrives
    private val lastDrawn = HashMap<Long, Tile>()
    private var texturesKinds = listOf<Kind>()
    private var program = 0
    private var positionHandle = 0
    private var texCoordHandle = 0
    private val quad = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        executor.execute { pruneCache() }
    }

    fun close() {
        executor.shutdownNow()
    }

    // The GL context is new: every texture and program of the old one is gone.
    fun onSurfaceCreated() {
        textures.clear()
        lastDrawn.clear()
        program = 0
    }

    //
    // Draw the tiles covering the visible part of the map (given in the radar's coordinates).
    // Returns false if imagery is off. Leaves its own shader program active.
    //
    fun draw(
        matrix: FloatArray,
        left: Float,
        right: Float,
        bottom: Float,
        top: Float,
        surfaceWidth: Int,
        projection: ProjectionNumbers
    ): Boolean {
        val kinds = kinds
        if (kinds != texturesKinds) {
            deleteTextures()
            texturesKinds = kinds
        }
        if (kinds.isEmpty()) {
            wanted = setOf()
            while (true) {
                val item = loaded.poll() ?: break
                loading.remove(item.tile)
                item.bitmap.recycle()
            }
            return false
        }
        upload()
        val scale = projection.oneDegreeScaleFactor
        if (scale <= 0.0 || right <= left || surfaceWidth <= 0) {
            return true
        }
        // the radar's coordinates: x is degrees east of the radar and y Mercator degrees north of it, times scale
        val radarLon = -projection.yDbl
        val radarY = mercatorDegrees(projection.xDbl)
        val worldPixels = 360.0 * scale * surfaceWidth / (right - left)
        val layers = kinds.map { kind ->
            // no cloud tiles until the image times are known
            val time = if (kind == Kind.CLOUDS) cloudTime() ?: return@map listOf() else 0L
            val zoom = ceil(log2(worldPixels / MAX_TILE_SCREEN_PIXELS)).toInt().coerceIn(MIN_ZOOM, kind.maxZoom)
            val count = 1 shl zoom
            fun column(x: Float) = floor((x / scale + radarLon + 180.0) / 360.0 * count).toInt().coerceIn(0, count - 1)
            fun row(y: Float) = floor((180.0 - (y / scale + radarY)) / 360.0 * count).toInt().coerceIn(0, count - 1)
            val columns = column(left)..column(right)
            val rows = row(top)..row(bottom)
            if (columns.count() * rows.count() > MAX_VISIBLE_TILES) {
                listOf()
            } else {
                rows.flatMap { y -> columns.map { x -> Tile(kind, time, zoom, x, y) } }
            }
        }
        wanted = layers.flatten().toSet()
        layers.forEachIndexed { index, tiles ->
            val kind = tiles.firstOrNull()?.kind ?: return@forEachIndexed
            // a layer over another one covers it only as much as its pixels are bright
            val overlay = index > 0
            useProgram(matrix, kind, overlay)
            if (overlay) {
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            }
            val count = 1 shl tiles[0].zoom
            val size = (360.0 / count * scale).toFloat()
            tiles.forEach { tile ->
                val x = ((tile.x * 360.0 / count - 180.0 - radarLon) * scale).toFloat()
                val y = ((180.0 - tile.y * 360.0 / count - radarY) * scale).toFloat()
                val texture = textures[tile]
                if (texture != null) {
                    lastDrawn[tile.place] = tile
                    drawQuad(texture, x, y, size, 0.0f, 0.0f, 1.0f)
                } else {
                    request(tile)
                    drawStandIn(tile, x, y, size)
                }
            }
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDisableVertexAttribArray(positionHandle)
            GLES20.glDisableVertexAttribArray(texCoordHandle)
        }
        trimTextures()
        return true
    }

    // Until a tile arrives show the last image drawn there, or else part of a coarser tile.
    private fun drawStandIn(tile: Tile, x: Float, y: Float, size: Float) {
        lastDrawn[tile.place]?.let { textures[it] }?.let {
            drawQuad(it, x, y, size, 0.0f, 0.0f, 1.0f)
            return
        }
        for (levels in 1..minOf(5, tile.zoom)) {
            val parent = tile.copy(zoom = tile.zoom - levels, x = tile.x shr levels, y = tile.y shr levels)
            val texture = textures[parent] ?: lastDrawn[parent.place]?.let { textures[it] } ?: continue
            val span = 1.0f / (1 shl levels)
            drawQuad(
                texture, x, y, size,
                (tile.x - (parent.x shl levels)) * span,
                (tile.y - (parent.y shl levels)) * span,
                span
            )
            return
        }
    }

    // (x, y) is the top left corner; (u, v) and span pick the part of the texture to show
    private fun drawQuad(texture: Int, x: Float, y: Float, size: Float, u: Float, v: Float, span: Float) {
        quad.position(0)
        quad.put(x).put(y).put(u).put(v)
        quad.put(x).put(y - size).put(u).put(v + span)
        quad.put(x + size).put(y).put(u + span).put(v)
        quad.put(x + size).put(y - size).put(u + span).put(v + span)
        quad.position(0)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 16, quad)
        quad.position(2)
        GLES20.glVertexAttribPointer(texCoordHandle, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun useProgram(matrix: FloatArray, kind: Kind, overlay: Boolean) {
        if (program == 0) {
            program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, OpenGLShader.loadShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER))
            GLES20.glAttachShader(program, OpenGLShader.loadShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER))
            GLES20.glLinkProgram(program)
            positionHandle = GLES20.glGetAttribLocation(program, "a_Position")
            texCoordHandle = GLES20.glGetAttribLocation(program, "a_TexCoord")
        }
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMVPMatrix"), 1, false, matrix, 0)
        GLES20.glUniform3f(
            GLES20.glGetUniformLocation(program, "u_Levels"),
            kind.low,
            1.0f / (kind.high - kind.low),
            kind.brightness
        )
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "u_Overlay"), if (overlay) 1.0f else 0.0f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "u_Texture"), 0)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glEnableVertexAttribArray(texCoordHandle)
    }

    // The newest image that isn't later than the wanted time; null until the times are known.
    private fun cloudTime(): Long? {
        val times = cloudTimes
        if (times.isEmpty()) {
            return null
        }
        val target = targetTime
        if (target == 0L) {
            return times.last()
        }
        return times.lastOrNull { it <= target + TIME_TOLERANCE_MILLIS } ?: times.first()
    }

    //
    // Textures (GL thread)
    //

    // Turn downloaded tiles into textures, a few per frame so drawing stays smooth.
    private fun upload() {
        var uploads = 0
        while (uploads < MAX_UPLOADS_PER_FRAME) {
            val item = loaded.poll() ?: break
            loading.remove(item.tile)
            if (item.tile.kind in texturesKinds) {
                val ids = IntArray(1)
                GLES20.glGenTextures(1, ids, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, item.bitmap, 0)
                textures.put(item.tile, ids[0])?.let { deleteTexture(it) }
                uploads += 1
            }
            item.bitmap.recycle()
        }
        if (loaded.isNotEmpty()) {
            requestRender()
        }
    }

    private fun trimTextures() {
        val iterator = textures.entries.iterator()
        while (textures.size > MAX_TEXTURES && iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key !in wanted) {
                deleteTexture(entry.value)
                iterator.remove()
            }
        }
    }

    private fun deleteTextures() {
        textures.values.forEach { deleteTexture(it) }
        textures.clear()
        lastDrawn.clear()
    }

    private fun deleteTexture(id: Int) {
        GLES20.glDeleteTextures(1, intArrayOf(id), 0)
    }

    //
    // Downloads (background threads)
    //

    private fun request(tile: Tile) {
        val now = SystemClock.elapsedRealtime()
        val retry = retryAfter[tile]
        if (retry != null && now < retry || !loading.add(tile)) {
            return
        }
        try {
            executor.execute {
                val bitmap = try {
                    if (tile in wanted) load(tile) else null
                } catch (e: Exception) {
                    UtilityLog.handleException(e)
                    null
                }
                if (bitmap != null) {
                    retryAfter.remove(tile)
                    // stays in `loading` until it's a texture (see upload)
                    loaded.add(Loaded(tile, bitmap))
                    requestRender()
                } else {
                    if (tile in wanted) {
                        retryAfter[tile] = SystemClock.elapsedRealtime() + RETRY_MILLIS
                    }
                    loading.remove(tile)
                }
            }
        } catch (e: Exception) {
            // closed
            loading.remove(tile)
        }
    }

    private fun load(tile: Tile): Bitmap? {
        val file = File(File(cacheFolder, tile.kind.folder), "${tile.time}_${tile.zoom}_${tile.x}_${tile.y}")
        // no see-through parts are needed, so use half the memory
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        if (file.length() > 0) {
            BitmapFactory.decodeFile(file.path, options)?.let { return it }
        }
        val bytes = UtilityNetworkIO.getBytesFromUrl(url(tile)) ?: return null
        // an error message instead of an image doesn't decode
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        file.parentFile?.mkdirs()
        val partial = File(file.path + ".part")
        partial.writeBytes(bytes)
        partial.renameTo(file)
        return bitmap
    }

    private fun url(tile: Tile): String = when (tile.kind) {
        Kind.AERIAL -> "$AERIAL_URL/${tile.zoom}/${tile.y}/${tile.x}"
        Kind.CLOUDS -> {
            val size = 2.0 * WORLD_HALF_METERS / (1 shl tile.zoom)
            val west = -WORLD_HALF_METERS + tile.x * size
            val north = WORLD_HALF_METERS - tile.y * size
            val box = String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f", west, north - size, west + size, north)
            "$CLOUDS_URL?service=WMS&version=1.1.1&request=GetMap&layers=$CLOUDS_LAYER&styles=" +
                    "&format=image/jpeg&bgcolor=0x000000&srs=EPSG:3857&width=256&height=256" +
                    "&bbox=$box&time=${Instant.ofEpochMilli(tile.time)}"
        }
    }

    // Drop tiles that are too old to be shown again, and the oldest ones if the folder is large.
    private fun pruneCache() {
        try {
            val now = System.currentTimeMillis()
            val kept = Kind.entries.flatMap { kind ->
                val files = File(cacheFolder, kind.folder).listFiles() ?: arrayOf()
                files.filter {
                    val keep = now - it.lastModified() < kind.keepMillis && !it.name.endsWith(".part")
                    if (!keep) {
                        it.delete()
                    }
                    keep
                }
            }.sortedBy { it.lastModified() }
            var total = kept.sumOf { it.length() }
            for (file in kept) {
                if (total <= MAX_CACHE_BYTES) {
                    break
                }
                total -= file.length()
                file.delete()
            }
        } catch (e: Exception) {
            UtilityLog.handleException(e)
        }
    }
}
