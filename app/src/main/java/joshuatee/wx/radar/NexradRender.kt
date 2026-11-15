/*

    Copyright 2013, 2014, 2015, 2016, 2017, 2018, 2019, 2020, 2021, 2022, 2023, 2024  joshua.tee@gmail.com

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

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import android.content.Context
import android.graphics.Color
import android.opengl.GLSurfaceView.Renderer
import android.opengl.GLES20
import android.opengl.Matrix
import joshuatee.wx.Jni
import joshuatee.wx.objects.PolygonType
import joshuatee.wx.objects.PolygonWarning
import joshuatee.wx.settings.RadarPreferences
import joshuatee.wx.util.ProjectionNumbers
import joshuatee.wx.util.UtilityLog

class NexradRender(private val context: Context, val paneNumber: Int) : Renderer {

    //
    // The is the OpenGL rendering engine that is used on the main screen and the main radar interface
    // The goal is to be highly performant and configurable as such this module *used* to rely on C code accessed via JNI extensively
    // Kotlin can also be used in set in settings->radar and has been the default since 2017 as the performance is quite good
    // and it's much easier to debug issue
    //

    val data = NexradRenderData(context)
    val state = NexradRenderState(paneNumber, data, ::scaleLength)
    private val matrixProjection = FloatArray(16)
    private val matrixView = FloatArray(16)
    private var matrixProjectionAndView = FloatArray(16)
    private var radarChunkCnt = 0
    private var lineCnt = 0
    private val breakSizeLine = 30000
    private val matrixProjectionAndViewOrig = FloatArray(16)
    private var triangleIndexBuffer = ByteBuffer.allocate(0)
    private var lineIndexBuffer = ByteBuffer.allocate(0)
    private var breakSize15 = 15000
    private val breakSizeRadar = 15000
    private var positionHandle = 0
    private var colorHandle = 0
    private var chunkCount = 0
    private var totalBins = 0
    private var totalBinsOgl = 0
    private val wxglNexradLevel2 = NexradLevel2()
    val wxglNexradLevel3 = NexradLevel3()
    val construct = NexradRenderConstruct(context, state, data, ::scaleLength)

    //
    // Simple radar mosaic: other radars drawn underneath this one in the same view.
    // Each layer is another NexradRender used only as a data holder (never attached to a
    // surface); its radials are drawn shifted to that radar's position in this radar's
    // projection and scaled for the projection's stretch at that latitude.
    // Layers are drawn in list order, then this radar on top.
    //
    class MosaicLayer(
        val render: NexradRender,
        val offsetX: Float,
        val offsetY: Float,
        val scale: Float
    )

    @Volatile
    var mosaicLayers: List<MosaicLayer> = listOf()

    // Simple radar visibility is independent of downloaded scans, including loop/forecast frames.
    // Empty by default so other radar screens keep drawing every layer.
    @Volatile
    var hiddenRadarSites: Set<String> = emptySet()

    // Null keeps the full reflectivity range. Only the simple radar sets a display cutoff.
    @Volatile
    var minimumReflectivityDbz: Float? = null

    val visibleMosaicLayers get() = mosaicLayers.filter { it.render.state.rid !in hiddenRadarSites }
    val isRadarVisible get() = !state.hideRadar && state.rid !in hiddenRadarSites

    //
    // Simple radar: shaded alert areas (watches, zone-based warnings) in this radar's projection.
    // Fills are drawn before the radar, which then skips its no-echo bins so they stay visible;
    // outlines are drawn after the map lines.
    //
    class AreaOverlay(
        val fillPositions: FloatBuffer,
        val fillColors: ByteBuffer,
        val fillVertexCount: Int,
        val linePositions: FloatBuffer,
        val lineColors: ByteBuffer,
        val lineVertexCount: Int,
        val lineWidth: Float
    )

    @Volatile
    var areaOverlay: AreaOverlay? = null

    // Simple radar: satellite imagery drawn under everything else (see SimpleRadarImagery).
    @Volatile
    internal var imagery: SimpleRadarImagery? = null
    private var surfaceWidth = 0
    private var surfaceRatio = 1.0f

    val radarBinCount get() = totalBinsOgl
    private var mosaicProgram = 0
    private val mosaicMatrix = FloatArray(16)

    init {
        initializeIndexBuffers()
        PolygonWarning.polygonList.forEach {
            data.warningBuffers[it] = OglBuffers(PolygonWarning.byType[it]!!)
        }
    }

    private fun initializeIndexBuffers() {
        try {
            triangleIndexBuffer = ByteBuffer.allocateDirect(12 * breakSize15)
            lineIndexBuffer = ByteBuffer.allocateDirect(4 * breakSizeLine)
        } catch (e: Exception) {
            UtilityLog.handleException(e)
        } catch (ooo: OutOfMemoryError) {
            UtilityLog.handleException(ooo)
        }
        triangleIndexBuffer.order(ByteOrder.nativeOrder())
        triangleIndexBuffer.position(0)
        lineIndexBuffer.order(ByteOrder.nativeOrder())
        lineIndexBuffer.position(0)
        if (!RadarPreferences.useJni) {
            NexradRenderUtilities.generateIndex(triangleIndexBuffer, breakSize15, breakSize15)
            NexradRenderUtilities.generateIndexLine(
                lineIndexBuffer,
                breakSizeLine * 4,
                breakSizeLine * 2
            )
        } else {
            Jni.genIndex(triangleIndexBuffer, breakSize15, breakSize15)
            Jni.genIndexLine(lineIndexBuffer, breakSizeLine * 4, breakSizeLine * 2)
        }
    }

    // compute projection numbers based of LAT/LON of radar site
    fun initializeGeometry() {
        totalBins = 0
        if (NexradUtil.isProductTdwr(state.product)) {
            // not sure how we would get in a situation where rid == "" and a TDWR product is selected
            // but no harm to leave it around for now
            val oldRid = state.rid
            if (state.rid == "") {
                state.rid = oldRid
                state.product = "N0Q"
            }
        }
        state.projectionNumbers = ProjectionNumbers(state.rid, state.projectionType)
        NexradRenderState.oneDegreeScaleFactorGlobal =
            state.projectionNumbers.oneDegreeScaleFactorFloat
    }

    // download/decode radar file
    // 2nd to final arg is whether or not to perform decompression
    // final arg is only used for level2 archive radar files from SPC Storm reports (deprecated)
    @Synchronized
    fun constructPolygons(fileName: String, performDecomp: Boolean, urlStr: String = "") {
        totalBins = 0
        NexradRenderRadar.downloadRadarFile(context, data, state, fileName, urlStr)
        NexradRenderRadar.decodeRadarHeader(
            context,
            data,
            state,
            wxglNexradLevel2,
            wxglNexradLevel3,
            performDecomp
        )
        totalBins = NexradRenderRadar.createRadials(
            context,
            data,
            state,
            wxglNexradLevel2,
            wxglNexradLevel3
        )
        breakSize15 = 15000
        chunkCount = 1
        if (totalBins < breakSize15) {
            breakSize15 = totalBins
        } else {
            chunkCount = totalBins / breakSize15
            chunkCount += 1
        }
        data.radarBuffers.setToPositionZero()
        totalBinsOgl = totalBins
    }

    // Simple radar forecast: draw 8-bit base reflectivity values made by SimpleRadarNowcast
    // (laid out like the scan they came from) instead of a downloaded file.
    @Synchronized
    internal fun constructFromBins(scan: SimpleRadarNowcast.Scan, values: ByteArray) {
        val buffers = data.radarBuffers
        buffers.productCode = 94
        buffers.binSize = NexradUtil.getBinSize(94)
        if (buffers.floatBuffer.capacity() < 32 * scan.radials * scan.bins ||
            buffers.colorBuffer.capacity() < 12 * scan.radials * scan.bins
        ) {
            buffers.numberOfRadials = scan.radials
            buffers.numRangeBins = scan.bins
            buffers.initialize()
        }
        buffers.setToPositionZero()
        totalBins = SimpleRadarNowcast.createRadials(buffers, scan, values)
        breakSize15 = 15000
        chunkCount = 1
        if (totalBins < breakSize15) {
            breakSize15 = totalBins
        } else {
            chunkCount = totalBins / breakSize15
            chunkCount += 1
        }
        buffers.setToPositionZero()
        totalBinsOgl = totalBins
    }

    override fun onSurfaceCreated(gl: GL10, config: EGLConfig) {
        state.bgColorFRed = Color.red(RadarPreferences.nexradBackgroundColor) / 255.0f
        state.bgColorFGreen = Color.green(RadarPreferences.nexradBackgroundColor) / 255.0f
        state.bgColorFBlue = Color.blue(RadarPreferences.nexradBackgroundColor) / 255.0f
        data.radarBuffers.bgColor = RadarPreferences.nexradBackgroundColor
        GLES20.glClearColor(state.bgColorFRed, state.bgColorFGreen, state.bgColorFBlue, 1.0f)
        OpenGLShader.sp_SolidColor = GLES20.glCreateProgram()
        GLES20.glAttachShader(
            OpenGLShader.sp_SolidColor,
            OpenGLShader.loadShader(GLES20.GL_VERTEX_SHADER, OpenGLShader.VS_SOLID_COLOR)
        )
        GLES20.glAttachShader(
            OpenGLShader.sp_SolidColor,
            OpenGLShader.loadShader(GLES20.GL_FRAGMENT_SHADER, OpenGLShader.FS_SOLID_COLOR)
        )
        GLES20.glLinkProgram(OpenGLShader.sp_SolidColor)
        GLES20.glUseProgram(OpenGLShader.sp_SolidColor)
        val vertexShaderUniform = OpenGLShaderUniform.loadShader(
            GLES20.GL_VERTEX_SHADER,
            OpenGLShaderUniform.VS_SOLID_COLOR_UNIFORM
        )
        val fragmentShaderUniform = OpenGLShaderUniform.loadShader(
            GLES20.GL_FRAGMENT_SHADER,
            OpenGLShaderUniform.FS_SOLID_COLOR_UNIFORM
        )
        OpenGLShaderUniform.sp_SolidColorUniform = GLES20.glCreateProgram()
        GLES20.glAttachShader(OpenGLShaderUniform.sp_SolidColorUniform, vertexShaderUniform)
        GLES20.glAttachShader(OpenGLShaderUniform.sp_SolidColorUniform, fragmentShaderUniform)
        GLES20.glLinkProgram(OpenGLShaderUniform.sp_SolidColorUniform)
        mosaicProgram = GLES20.glCreateProgram()
        GLES20.glAttachShader(
            mosaicProgram,
            OpenGLShader.loadShader(GLES20.GL_VERTEX_SHADER, OpenGLShader.VS_RADAR_MOSAIC)
        )
        GLES20.glAttachShader(
            mosaicProgram,
            OpenGLShader.loadShader(GLES20.GL_FRAGMENT_SHADER, OpenGLShader.FS_RADAR_MOSAIC)
        )
        GLES20.glLinkProgram(mosaicProgram)
        imagery?.onSurfaceCreated()
        GLES20.glUseProgram(OpenGLShader.sp_SolidColor)
    }

    override fun onDrawFrame(gl: GL10) {
        GLES20.glUseProgram(OpenGLShader.sp_SolidColor)
        GLES20.glClearColor(state.bgColorFRed, state.bgColorFGreen, state.bgColorFBlue, 1.0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        positionHandle = GLES20.glGetAttribLocation(OpenGLShader.sp_SolidColor, "vPosition")
        colorHandle = GLES20.glGetAttribLocation(OpenGLShader.sp_SolidColor, "a_Color")
        GLES20.glEnableVertexAttribArray(positionHandle)
        // required for color on VBO basis
        GLES20.glEnableVertexAttribArray(colorHandle)
        matrixProjectionAndView = matrixProjectionAndViewOrig
        Matrix.multiplyMM(matrixProjectionAndView, 0, matrixProjection, 0, matrixView, 0)
        if (!RadarPreferences.wxoglCenterOnLocation) {
            Matrix.translateM(matrixProjectionAndView, 0, state.x, state.y, 0.0f)
        } else {
            Matrix.translateM(
                matrixProjectionAndView,
                0,
                state.gpsLatLonTransformed[0] * state.zoom,
                state.gpsLatLonTransformed[1] * state.zoom,
                0.0f
            )
        }
        Matrix.scaleM(matrixProjectionAndView, 0, state.zoom, state.zoom, 1.0f)
        GLES20.glUniformMatrix4fv(
            GLES20.glGetUniformLocation(
                OpenGLShader.sp_SolidColor,
                "uMVPMatrix"
            ), 1, false, matrixProjectionAndView, 0
        )
        //
        // Draw Nexrad radar
        //
        val hasImagery = drawImagery()
        val overlay = areaOverlay
        overlay?.let {
            if (hasImagery) {
                // the fills are already dimmed for the plain background; let the imagery show through the rest
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendColor(0.0f, 0.0f, 0.0f, SimpleRadarAlerts.FILL_STRENGTH)
                GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_CONSTANT_ALPHA)
            }
            drawAreaOverlay(it.fillPositions, it.fillColors, it.fillVertexCount, GLES20.GL_TRIANGLES)
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        val layers = visibleMosaicLayers
        // imagery also needs the no-echo bins skipped, or each radar would cover it with a blank disc
        if ((layers.isNotEmpty() || overlay != null || minimumReflectivityDbz != null || hasImagery) && !(state.displayHold && !RadarPreferences.showRadarWhenPan)) {
            drawRadarMosaic(layers)
        } else if (!(state.displayHold && !RadarPreferences.showRadarWhenPan) && isRadarVisible) {
            for (it in 0 until chunkCount) {
                radarChunkCnt = if (it < chunkCount - 1) {
                    breakSizeRadar * 6
                } else {
                    6 * (totalBinsOgl - it * breakSizeRadar)
                }
                try {
                    data.radarBuffers.floatBuffer.position(it * breakSizeRadar * 32)
                    gLSetAttribPosition(data.radarBuffers)
                    data.radarBuffers.colorBuffer.position(it * breakSizeRadar * 12)
                    gLSetAttribColor(data.radarBuffers)
                    triangleIndexBuffer.position(0)
                    glDrawTrianglesNexrad()
                } catch (e: Exception) {
                    UtilityLog.handleException(e)
                }
            }
        }
        //
        // Geography
        //
        RadarGeometry.orderedTypes.forEach {
            if (RadarGeometry.dataByType[it]!!.isEnabled && state.zoom > data.geographicBuffers[it]!!.scaleCutOff) {
                GLES20.glLineWidth(RadarGeometry.dataByType[it]!!.lineSize)
                drawElement(data.geographicBuffers[it]!!)
            }
        }
        overlay?.let {
            GLES20.glLineWidth(it.lineWidth)
            drawAreaOverlay(it.linePositions, it.lineColors, it.lineVertexCount, GLES20.GL_LINES)
        }
        // whether or not to respect the display being touched needs to be stored in object gl buffers
        if (!state.displayHold) {
            GLES20.glLineWidth(3.0f)
            //
            // storm tracks, wind barbs
            //
            listOf(data.stiBuffers).forEach {
                if (it.type.pref && state.zoom > it.scaleCutOff) {
                    GLES20.glLineWidth(it.type.size)
                    drawPolygons(it, 8)
                }
            }
            listOf(data.wbGustsBuffers, data.wbBuffers).forEach {
                if (it.type.pref && state.zoom > it.scaleCutOff) {
                    GLES20.glLineWidth(it.type.size)
                    drawPolygons(it, 16)
                }
            }
            //
            // spotters, hail index, tvs, wb circles
            //
            listOf(
                data.spotterBuffers,
                data.hiBuffers,
                data.tvsBuffers,
                data.wbCircleBuffers
            ).forEach {
                if (it.type.pref && state.zoom > it.scaleCutOff) {
                    drawTriangles(it)
                }
            }
        }
        //
        // location dots
        //
        if (PolygonType.LOCDOT.pref || RadarPreferences.locationDotFollowsGps || state.showGpsDot) {
            GLES20.glLineWidth(RadarPreferences.gpsCircleLineSize.toFloat())
            drawTriangles(data.locationDotBuffers)
        }
        if ((RadarPreferences.locationDotFollowsGps || state.showGpsDot) && data.locCircleBuffers.floatBuffer.capacity() != 0 && data.locCircleBuffers.indexBuffer.capacity() != 0 && data.locCircleBuffers.colorBuffer.capacity() != 0) {
            data.locCircleBuffers.chunkCount = 1
            drawPolygons(data.locCircleBuffers, 16)
        }
        //
        // warnings
        //
        GLES20.glLineWidth(PolygonType.TOR.size)
        data.warningBuffers.values.forEach {
            if (it.warningType!!.isEnabled) {
                drawPolygons(it, 8)
            }
        }
        //
        // MCD, Watch
        //
        if (PolygonType.MCD.pref) {
            GLES20.glLineWidth(PolygonType.WATCH_TORNADO.size)
            listOf(PolygonType.MCD, PolygonType.WATCH, PolygonType.WATCH_TORNADO).forEach {
                drawPolygons(data.polygonBuffers[it]!!, 8)
            }
        }
        //
        // MPD
        //
        if (PolygonType.MPD.pref) {
            GLES20.glLineWidth(PolygonType.WATCH_TORNADO.size)
            drawPolygons(data.polygonBuffers[PolygonType.MPD]!!, 8)
        }
        //
        // SPC Convective Outlook
        //
        if (PolygonType.SWO.pref) {
            GLES20.glLineWidth(PolygonType.SWO.size)
            drawPolygons(data.swoBuffers, 8)
        }
        //
        // SPC Fire Weather Outlook
        //
        if (PolygonType.FIRE.pref) {
            GLES20.glLineWidth(PolygonType.FIRE.size)
            drawPolygons(data.fireBuffers, 8)
        }
        //
        // WPC Fronts
        //
        if (PolygonType.WPC_FRONTS.pref && state.zoom < (0.50 / state.zoomScreenScaleFactor)) {
            GLES20.glLineWidth(PolygonType.WPC_FRONTS.size)
            data.wpcFrontBuffersList.forEach {
                drawElement(it)
            }
        }
    }

    private fun drawTriangles(buffers: OglBuffers) {
        if (buffers.isInitialized) {
            buffers.setToPositionZero()
            gLSetAttribPosition(buffers)
            gLSetAttribColor(buffers)
            glTriangles(buffers)
        }
    }

    // Simple radar satellite imagery, covering the part of the map on screen. False if it's off.
    private fun drawImagery(): Boolean {
        val imagery = imagery ?: return false
        val zoom = state.zoom
        if (zoom <= 0.0f || surfaceWidth == 0) {
            return false
        }
        // the view is the map scaled by zoom then moved by this much (see onDrawFrame)
        val centered = RadarPreferences.wxoglCenterOnLocation
        val moveX = if (centered) state.gpsLatLonTransformed[0] * zoom else state.x
        val moveY = if (centered) state.gpsLatLonTransformed[1] * zoom else state.y
        val halfWidth = state.ortInt.toFloat()
        val halfHeight = state.ortInt / surfaceRatio
        val shown = try {
            imagery.draw(
                matrixProjectionAndView,
                (-halfWidth - moveX) / zoom,
                (halfWidth - moveX) / zoom,
                (-halfHeight - moveY) / zoom,
                (halfHeight - moveY) / zoom,
                surfaceWidth,
                state.projectionNumbers
            )
        } catch (e: Exception) {
            UtilityLog.handleException(e)
            false
        }
        GLES20.glUseProgram(OpenGLShader.sp_SolidColor)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glEnableVertexAttribArray(colorHandle)
        return shown
    }

    // Simple radar mosaic: neighbouring radars first, then this one, skipping no-echo bins.
    private fun drawRadarMosaic(layers: List<MosaicLayer>) {
        GLES20.glUseProgram(mosaicProgram)
        val mosaicPosition = GLES20.glGetAttribLocation(mosaicProgram, "vPosition")
        val mosaicColor = GLES20.glGetAttribLocation(mosaicProgram, "a_Color")
        val mosaicReflectivity = GLES20.glGetAttribLocation(mosaicProgram, "a_Reflectivity")
        val mosaicMvp = GLES20.glGetUniformLocation(mosaicProgram, "uMVPMatrix")
        GLES20.glEnableVertexAttribArray(mosaicPosition)
        GLES20.glEnableVertexAttribArray(mosaicColor)
        // Product 94 stores half-dBZ steps starting at -32 dBZ (30 dBZ is level 124).
        GLES20.glUniform1f(
            GLES20.glGetUniformLocation(mosaicProgram, "u_MinReflectivity"),
            minimumReflectivityDbz?.let { (it + 32.0f) * 2.0f } ?: 0.0f
        )
        GLES20.glUniform3f(
            GLES20.glGetUniformLocation(mosaicProgram, "u_Bg"),
            state.bgColorFRed,
            state.bgColorFGreen,
            state.bgColorFBlue
        )
        layers.forEach { layer ->
            Matrix.translateM(
                mosaicMatrix,
                0,
                matrixProjectionAndView,
                0,
                layer.offsetX,
                layer.offsetY,
                0.0f
            )
            Matrix.scaleM(mosaicMatrix, 0, layer.scale, layer.scale, 1.0f)
            GLES20.glUniformMatrix4fv(mosaicMvp, 1, false, mosaicMatrix, 0)
            drawRadarBuffers(
                layer.render.data.radarBuffers,
                layer.render.radarBinCount,
                mosaicPosition,
                mosaicColor,
                mosaicReflectivity
            )
        }
        if (isRadarVisible) {
            GLES20.glUniformMatrix4fv(mosaicMvp, 1, false, matrixProjectionAndView, 0)
            drawRadarBuffers(data.radarBuffers, totalBinsOgl, mosaicPosition, mosaicColor, mosaicReflectivity)
        }
        GLES20.glDisableVertexAttribArray(mosaicReflectivity)
        GLES20.glUseProgram(OpenGLShader.sp_SolidColor)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glEnableVertexAttribArray(colorHandle)
    }

    // Simple radar alert areas: plain (non-indexed) triangles or line segments
    private fun drawAreaOverlay(positions: FloatBuffer, colors: ByteBuffer, vertexCount: Int, mode: Int) {
        if (vertexCount == 0) {
            return
        }
        positions.position(0)
        colors.position(0)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, positions)
        GLES20.glVertexAttribPointer(colorHandle, 3, GLES20.GL_UNSIGNED_BYTE, true, 0, colors)
        GLES20.glDrawArrays(mode, 0, vertexCount)
    }

    // same chunking as the single radar loop in onDrawFrame
    private fun drawRadarBuffers(
        buffers: OglRadarBuffers,
        binCount: Int,
        positionAttribute: Int,
        colorAttribute: Int,
        reflectivityAttribute: Int
    ) {
        if (binCount <= 0) {
            return
        }
        if (buffers.captureReflectivity) {
            GLES20.glEnableVertexAttribArray(reflectivityAttribute)
        } else {
            GLES20.glDisableVertexAttribArray(reflectivityAttribute)
            GLES20.glVertexAttrib1f(reflectivityAttribute, 255.0f)
        }
        val chunks = binCount / breakSizeRadar + 1
        for (it in 0 until chunks) {
            val count = if (it < chunks - 1) {
                breakSizeRadar * 6
            } else {
                6 * (binCount - it * breakSizeRadar)
            }
            if (count <= 0) {
                continue
            }
            try {
                buffers.floatBuffer.position(it * breakSizeRadar * 32)
                GLES20.glVertexAttribPointer(
                    positionAttribute,
                    2,
                    GLES20.GL_FLOAT,
                    false,
                    0,
                    buffers.floatBuffer.slice().asFloatBuffer()
                )
                buffers.colorBuffer.position(it * breakSizeRadar * 12)
                if (buffers.captureReflectivity) {
                    buffers.reflectivityBuffer.position(it * breakSizeRadar * 4)
                    GLES20.glVertexAttribPointer(
                        reflectivityAttribute, 1, GLES20.GL_UNSIGNED_BYTE, false, 0,
                        buffers.reflectivityBuffer
                    )
                }
                GLES20.glVertexAttribPointer(
                    colorAttribute,
                    3,
                    GLES20.GL_UNSIGNED_BYTE,
                    true,
                    0,
                    buffers.colorBuffer
                )
                triangleIndexBuffer.position(0)
                GLES20.glDrawElements(
                    GLES20.GL_TRIANGLES,
                    count,
                    GLES20.GL_UNSIGNED_SHORT,
                    triangleIndexBuffer.slice().asShortBuffer()
                )
            } catch (e: Exception) {
                UtilityLog.handleException(e)
            }
        }
    }

    private fun gLSetAttribPosition(buffers: OglBuffers) {
        GLES20.glVertexAttribPointer(
            positionHandle,
            2,
            GLES20.GL_FLOAT,
            false,
            0,
            buffers.floatBuffer.slice().asFloatBuffer()
        )
    }

    private fun gLSetAttribColor(buffers: OglBuffers) {
        GLES20.glVertexAttribPointer(
            colorHandle,
            3,
            GLES20.GL_UNSIGNED_BYTE,
            true,
            0,
            buffers.colorBuffer
        )
    }

    private fun glDrawElements(count: Int) {
        GLES20.glDrawElements(
            GLES20.GL_LINES,
            count,
            GLES20.GL_UNSIGNED_SHORT,
            lineIndexBuffer.slice().asShortBuffer()
        )
    }

    private fun glDrawLines(count: Int) {
        GLES20.glDrawElements(
            GLES20.GL_LINES,
            count,
            GLES20.GL_UNSIGNED_SHORT,
            lineIndexBuffer.slice().asShortBuffer()
        )
    }

    private fun glTriangles(buffers: OglBuffers) {
        GLES20.glDrawElements(
            GLES20.GL_TRIANGLES,
            buffers.floatBuffer.capacity() / 8,
            GLES20.GL_UNSIGNED_SHORT,
            buffers.indexBuffer.slice().asShortBuffer()
        )
    }

    private fun glDrawTrianglesNexrad() {
        GLES20.glDrawElements(
            GLES20.GL_TRIANGLES,
            radarChunkCnt,
            GLES20.GL_UNSIGNED_SHORT,
            triangleIndexBuffer.slice().asShortBuffer()
        )
    }

    private fun drawPolygons(buffers: OglBuffers, countDivisor: Int) {
        if (buffers.isInitialized) {
            // FIXME is chunk count ever above one? "it" is never reference in the loop
            (0 until buffers.chunkCount).forEach { _ ->
                lineIndexBuffer.position(0)
                buffers.setToPositionZero()
                gLSetAttribPosition(buffers)
                gLSetAttribColor(buffers)
                glDrawElements(buffers.floatBuffer.capacity() / countDivisor)
            }
        }
    }

    @Suppress("CatchMayIgnoreException")
    private fun drawElement(buffers: OglBuffers) {
        if (buffers.isInitialized) {
            (0 until buffers.chunkCount).forEach {
                lineCnt = if (it < buffers.chunkCount - 1) {
                    breakSizeLine * 2
                } else {
                    2 * (buffers.count / 4 - it * breakSizeLine)
                }
                try {
                    buffers.floatBuffer.position(it * 480000)
                    buffers.colorBuffer.position(0)
                    lineIndexBuffer.position(0)
                    gLSetAttribPosition(buffers)
                    gLSetAttribColor(buffers)
                    glDrawLines(lineCnt)
                } catch (e: Exception) {
                }
            }
        }
    }

    override fun onSurfaceChanged(gl: GL10, width: Int, height: Int) {
        surfaceWidth = width
        surfaceRatio = width.toFloat() / height
        for (it in 0..15) {
            matrixProjection[it] = 0.0f
            matrixView[it] = 0.0f
            matrixProjectionAndView[it] = 0.0f
        }
        Matrix.orthoM(
            matrixProjection,
            0,
            (-1.0f * state.ortInt),
            state.ortInt.toFloat(),
            -1.0f * state.ortInt * (1.0f / surfaceRatio),
            state.ortInt * (1.0f / surfaceRatio),
            1.0f,
            -1.0f
        )
        Matrix.setLookAtM(matrixView, 0, 0.0f, 0.0f, 1.0f, 0.0f, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f)
        Matrix.multiplyMM(matrixProjectionAndView, 0, matrixProjection, 0, matrixView, 0)
        Matrix.multiplyMM(matrixProjectionAndViewOrig, 0, matrixProjection, 0, matrixView, 0)
        if (!RadarPreferences.wxoglCenterOnLocation) {
            Matrix.translateM(matrixProjectionAndView, 0, state.x, state.y, 0.0f)
        } else {
            Matrix.translateM(
                matrixProjectionAndView,
                0,
                state.gpsLatLonTransformed[0] * state.zoom,
                state.gpsLatLonTransformed[1] * state.zoom,
                0.0f
            )
        }
        Matrix.scaleM(matrixProjectionAndView, 0, state.zoom, state.zoom, 1.0f)
    }

    private fun scaleLength(currentLength: Float): Float = if (state.zoom > 1.01f) {
        currentLength / state.zoom * 2.0f
    } else {
        currentLength
    }

    fun setChunkCount(chunkCount: Int) {
        this.chunkCount = chunkCount
    }

    fun setViewInitial(zoom: Float, x: Float, y: Float) {
        state.zoom = zoom
        state.x = x
        state.y = y
    }
}
