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

import android.opengl.GLES20
import joshuatee.wx.radarcolorpalettes.ColorPalette
import joshuatee.wx.util.UtilityLog
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

//
// Simple radar mosaic: the radars around the main one, drawn under it in the same view.
//
// Each radar is one small texture (a row per degree of azimuth, a column per range bin) on a
// square around its site; a shader finds the azimuth and range of every pixel. That takes about
// 1/50 of the memory of the main radar's triangles, so the whole country fits.
//
internal class SimpleRadarMosaic {

    // One scan ready to draw: 8-bit reflectivity, `rows` of `bins` values, the first row starting
    // at startAzimuth (compass degrees) and the rest evenly spaced clockwise from it.
    class Picture(val rows: Int, val bins: Int, val binKm: Float, val startAzimuth: Float, val values: ByteArray)

    // A radar's place in the main radar's projection: its offset (north is +y) and how large one
    // of its range kilometers is there. Not drawn while it has no picture.
    class Layer(val site: String, val offsetX: Float, val offsetY: Float, val unitsPerKm: Float) {
        @Volatile
        var picture: Picture? = null
    }

    // drawn in list order
    @Volatile
    var layers: List<Layer> = listOf()

    private class Texture(val id: Int) {
        var picture: Picture? = null
        var rows = 0
        var bins = 0
    }

    private val textures = mutableMapOf<Layer, Texture>()
    private var program = 0
    private var paletteTexture = 0
    private var palette = ByteArray(0)
    private val corners: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .put(floatArrayOf(-1.0f, -1.0f, 1.0f, -1.0f, -1.0f, 1.0f, 1.0f, 1.0f))

    // The GL context is new: every texture and program of the old one is gone.
    fun onSurfaceCreated() {
        textures.clear()
        program = 0
        paletteTexture = 0
        palette = ByteArray(0)
    }

    // Draw the given layers (GL thread). Leaves its own shader program active.
    // minimumLevel: weaker echoes are skipped. Echoes colored like the background are too.
    fun draw(matrix: FloatArray, shown: List<Layer>, minimumLevel: Float, background: Int) {
        try {
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            dropTextures()
            if (shown.isNotEmpty()) {
                drawLayers(matrix, shown, minimumLevel, background)
            }
        } catch (e: Exception) {
            UtilityLog.handleException(e)
        } finally {
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        }
    }

    private fun drawLayers(matrix: FloatArray, shown: List<Layer>, minimumLevel: Float, background: Int) {
        if (program == 0) {
            program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, OpenGLShader.loadShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER))
            GLES20.glAttachShader(program, OpenGLShader.loadShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER))
            GLES20.glLinkProgram(program)
        }
        fun uniform(name: String) = GLES20.glGetUniformLocation(program, name)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uniform("uMVPMatrix"), 1, false, matrix, 0)
        GLES20.glUniform1f(uniform("u_MinLevel"), minimumLevel)
        GLES20.glUniform1i(uniform("u_Scan"), 0)
        GLES20.glUniform1i(uniform("u_Palette"), 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        updatePalette(background)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val corner = GLES20.glGetAttribLocation(program, "a_Corner")
        GLES20.glEnableVertexAttribArray(corner)
        corners.position(0)
        GLES20.glVertexAttribPointer(corner, 2, GLES20.GL_FLOAT, false, 0, corners)
        val site = uniform("u_Site")
        val unitsPerKm = uniform("u_UnitsPerKm")
        val rangeKm = uniform("u_RangeKm")
        val binKm = uniform("u_BinKm")
        val startAzimuth = uniform("u_StartAzimuth")
        val size = uniform("u_Size")
        shown.forEach { layer ->
            val picture = layer.picture ?: return@forEach
            bind(layer, picture)
            GLES20.glUniform2f(site, layer.offsetX, layer.offsetY)
            GLES20.glUniform1f(unitsPerKm, layer.unitsPerKm)
            GLES20.glUniform1f(rangeKm, picture.bins * picture.binKm)
            GLES20.glUniform1f(binKm, picture.binKm)
            GLES20.glUniform1f(startAzimuth, picture.startAzimuth)
            GLES20.glUniform2f(size, picture.bins.toFloat(), picture.rows.toFloat())
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
        GLES20.glDisableVertexAttribArray(corner)
    }

    // Bind a layer's texture, uploading its picture first if that changed.
    private fun bind(layer: Layer, picture: Picture) {
        val texture = textures.getOrPut(layer) { Texture(createTexture()) }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture.id)
        if (texture.picture === picture) {
            return
        }
        val values = ByteBuffer.wrap(picture.values)
        if (texture.rows == picture.rows && texture.bins == picture.bins) {
            GLES20.glTexSubImage2D(
                GLES20.GL_TEXTURE_2D, 0, 0, 0, picture.bins, picture.rows,
                GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, values
            )
        } else {
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, picture.bins, picture.rows, 0,
                GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, values
            )
        }
        texture.picture = picture
        texture.rows = picture.rows
        texture.bins = picture.bins
    }

    private fun dropTextures() {
        val current = layers.toSet()
        val iterator = textures.entries.iterator()
        while (iterator.hasNext()) {
            val (layer, texture) = iterator.next()
            if (layer !in current) {
                GLES20.glDeleteTextures(1, intArrayOf(texture.id), 0)
                iterator.remove()
            }
        }
    }

    // The app's reflectivity colors; transparent where they match the background.
    private fun updatePalette(background: Int) {
        val colors = ColorPalette.colorMap[PRODUCT_CODE]!!
        val rgba = ByteArray(256 * 4)
        for (level in 1 until 256) {
            val red = colors.redValues.get(level)
            val green = colors.greenValues.get(level)
            val blue = colors.blueValues.get(level)
            val color = ((red.toInt() and 0xFF) shl 16) or ((green.toInt() and 0xFF) shl 8) or (blue.toInt() and 0xFF)
            if (color != background and 0xFFFFFF) {
                rgba[level * 4] = red
                rgba[level * 4 + 1] = green
                rgba[level * 4 + 2] = blue
                rgba[level * 4 + 3] = -1
            }
        }
        if (paletteTexture == 0) {
            paletteTexture = createTexture()
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, paletteTexture)
        if (!rgba.contentEquals(palette)) {
            palette = rgba
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 256, 1, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, ByteBuffer.wrap(rgba)
            )
        }
    }

    private fun createTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    companion object {
        private const val PRODUCT_CODE = 94

        private const val VERTEX_SHADER =
            "uniform mat4 uMVPMatrix;" +
                    "uniform vec2 u_Site;" +
                    "uniform float u_UnitsPerKm;" +
                    "uniform float u_RangeKm;" +
                    "attribute vec2 a_Corner;" +
                    "varying highp vec2 v_Km;" +
                    "void main() {" +
                    "  v_Km = a_Corner * u_RangeKm;" +
                    "  gl_Position = uMVPMatrix * vec4(u_Site + v_Km * u_UnitsPerKm, 0.0, 1.0);" +
                    "}"

        private const val FRAGMENT_SHADER =
            "precision highp float;" +
                    "uniform sampler2D u_Scan;" +
                    "uniform sampler2D u_Palette;" +
                    "uniform float u_RangeKm;" +
                    "uniform float u_BinKm;" +
                    "uniform float u_StartAzimuth;" +
                    "uniform vec2 u_Size;" + // bins, rows
                    "uniform float u_MinLevel;" +
                    "varying highp vec2 v_Km;" +
                    "void main() {" +
                    "  float range = length(v_Km);" +
                    "  if (range >= u_RangeKm) discard;" +
                    "  float turn = fract((degrees(atan(v_Km.x, v_Km.y)) - u_StartAzimuth) / 360.0);" +
                    "  vec2 cell = vec2(floor(range / u_BinKm), floor(turn * u_Size.y));" +
                    "  float level = floor(texture2D(u_Scan, (cell + 0.5) / u_Size).r * 255.0 + 0.5);" +
                    "  if (level < u_MinLevel) discard;" +
                    "  vec4 color = texture2D(u_Palette, vec2((level + 0.5) / 256.0, 0.5));" +
                    "  if (color.a < 0.5) discard;" +
                    "  gl_FragColor = vec4(color.rgb, 1.0);" +
                    "}"
    }
}
