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

import android.app.Activity
import android.content.Context
import android.opengl.GLSurfaceView
import android.view.View
import androidx.appcompat.widget.Toolbar
import joshuatee.wx.ui.ObjectImageMap
import joshuatee.wx.util.*
import joshuatee.wx.objects.*
import joshuatee.wx.settings.RadarPreferences

internal object NexradDraw {

    fun initGlviewFragment(
            wxglSurfaceView: WXGLSurfaceView,
            index: Int,
            wxglRenders: List<WXGLRender>,
            wxglSurfaceViews: List<WXGLSurfaceView>,
            wxglTextObjects: List<WXGLTextObject>,
            changeListener: WXGLSurfaceView.OnProgressChangeListener
    ): Boolean {
        wxglSurfaceView.setEGLContextClientVersion(2)
        wxglTextObjects[index].setWXGLRender(wxglRenders[index])
        wxglRenders[index].indexString = index.toString()
        wxglSurfaceView.setRenderer(wxglRenders[index])
        wxglSurfaceView.setRenderVar(wxglRenders[index], wxglRenders, wxglSurfaceViews)
        wxglSurfaceView.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        wxglSurfaceView.setOnProgressChangeListener(changeListener)
        wxglRenders[index].zoom = RadarPreferences.wxoglSize / 10.0f
        wxglSurfaceView.scaleFactor = RadarPreferences.wxoglSize / 10.0f
        return true
    }

    fun initGlView(
            wxglSurfaceView: WXGLSurfaceView,
            wxglSurfaceViews: List<WXGLSurfaceView>,
            wxglRender: WXGLRender,
            wxglRenders: List<WXGLRender>,
            activity: Activity,
            toolbar: Toolbar,
            toolbarBottom: Toolbar,
            changeListener: WXGLSurfaceView.OnProgressChangeListener,
            archiveMode: Boolean = false
    ) {
        wxglSurfaceView.setEGLContextClientVersion(2)
        wxglSurfaceView.setRenderer(wxglRender)
        wxglSurfaceView.setRenderVar(wxglRender, wxglRenders, wxglSurfaceViews, activity)
        wxglSurfaceView.fullScreen = true
        wxglSurfaceView.setOnProgressChangeListener(changeListener)
        wxglSurfaceView.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        wxglSurfaceView.toolbar = toolbar
        wxglSurfaceView.toolbarBottom = toolbarBottom
        wxglSurfaceView.archiveMode = archiveMode
    }

    fun initGeom(
            wxglSurfaceView: WXGLSurfaceView,
            wxglRender: WXGLRender,
            index: Int,
            oldRadarSites: Array<String>,
            wxglRenders: List<WXGLRender>,
            wxglTextObjects: List<WXGLTextObject>,
            paneList: List<Int>,
            imageMap: ObjectImageMap?,
            wxglSurfaceViews: List<WXGLSurfaceView>,
            fnGps: () -> Unit,
            fnGetLatLon: () -> LatLon,
            archiveMode: Boolean = false
    ) {
        wxglRender.initializeGeometry()
        if (oldRadarSites[index] != wxglRenders[index].rid) {
            wxglRender.setChunkCount(0)
            wxglRender.setChunkCountSti(0)
            wxglRender.setHiInit(false)
            wxglRender.setTvsInit(false)
            listOf(
                    GeographyType.STATE_LINES,
                    GeographyType.LAKES,
                    GeographyType.COUNTY_LINES,
                    GeographyType.HIGHWAYS,
                    GeographyType.HIGHWAYS_EXTENDED
            ).forEach {
                Thread {
                    if (it.pref) {
                        wxglRender.constructGeographic(wxglRender.geographicBuffers[it]!!)
                        wxglSurfaceView.requestRender()
                    } else {
                        wxglRender.deconstructGeographic(wxglRender.geographicBuffers[it]!!)
                    }
                }.start()
            }
            wxglTextObjects[index].addLabels()
            oldRadarSites[index] = wxglRenders[index].rid
        }
        Thread {
            ObjectPolygonWarning.polygonDataByType.values.forEach {
                if (it.isEnabled) {
                    wxglRender.constructWarningLines(it.type)
                }
            }
            if (PolygonType.MCD.pref && !archiveMode) {
                wxglRender.constructLines(wxglRender.polygonBuffers[PolygonType.WATCH]!!)
                wxglRender.constructLines(wxglRender.polygonBuffers[PolygonType.WATCH_TORNADO]!!)
                wxglRender.constructLines(wxglRender.polygonBuffers[PolygonType.MCD]!!)

            } else {
                wxglRender.deconstructLines(wxglRender.polygonBuffers[PolygonType.WATCH]!!)
                wxglRender.deconstructLines(wxglRender.polygonBuffers[PolygonType.WATCH_TORNADO]!!)
                wxglRender.deconstructLines(wxglRender.polygonBuffers[PolygonType.MCD]!!)
            }
            if (PolygonType.MPD.pref && !archiveMode) {
                wxglRender.constructLines(wxglRender.polygonBuffers[PolygonType.MPD]!!)
            } else {
                wxglRender.deconstructLines(wxglRender.polygonBuffers[PolygonType.MPD]!!)
            }
            try {
                wxglSurfaceView.requestRender()
            } catch (e: Exception) {
                UtilityLog.handleException(e)
            }
        }.start()
        if (RadarPreferences.locationDotFollowsGps) {
            fnGps()
        }
        if (PolygonType.LOCDOT.pref || RadarPreferences.locationDotFollowsGps) {
            val latLon = fnGetLatLon()
            wxglRender.constructLocationDot(latLon.latString, latLon.lonString, archiveMode)
        } else {
            wxglRender.deconstructLocationDot()
        }
        if (imageMap != null && imageMap.visibility != View.VISIBLE) {
            paneList.forEach {
                wxglSurfaceViews[it].visibility = View.VISIBLE
            }
        }
    }

    fun plotWarningPolygon(polygonWarningType: PolygonWarningType, wxglSurfaceView: WXGLSurfaceView, wxglRender: WXGLRender) {
        Thread {
            wxglRender.constructWarningLines(polygonWarningType)
            wxglSurfaceView.requestRender()
        }.start()
    }

    fun plotPolygons(polygonType: PolygonType, wxglSurfaceView: WXGLSurfaceView, wxglRender: WXGLRender, archiveMode: Boolean = false) {
        Thread {
            if (polygonType.pref && !archiveMode) {
                wxglRender.constructLines(wxglRender.polygonBuffers[polygonType]!!)
            } else {
                wxglRender.deconstructLines(wxglRender.polygonBuffers[polygonType]!!)
            }
            //
            // PolygonType.WATCH and PolygonType.WATCH_TORNADO need to be handled together
            //
            if (polygonType == PolygonType.WATCH && polygonType.pref && !archiveMode) {
                wxglRender.constructLines(wxglRender.polygonBuffers[PolygonType.WATCH_TORNADO]!!)
            } else {
                wxglRender.deconstructLines(wxglRender.polygonBuffers[PolygonType.WATCH_TORNADO]!!)
            }
            wxglSurfaceView.requestRender()
        }.start()
    }

    fun plotWpcFronts(wxglSurfaceView: WXGLSurfaceView, wxglRender: WXGLRender, archiveMode: Boolean = false) {
        Thread {
            if (RadarPreferences.radarShowWpcFronts && !archiveMode) {
                try {
                    wxglRender.constructWpcFronts()
                } catch (e: Exception) {
                    UtilityLog.handleException(e)
                }
            } else {
                wxglRender.deconstructWpcFronts()
            }
            wxglSurfaceView.requestRender()
        }.start()
    }

    fun plotRadar(
            wxglRender: WXGLRender,
            urlString: String,
            context: Context,
            fnGps: () -> Unit,
            fnGetLatLon: () -> LatLon,
            archiveMode: Boolean
    ) {
        //  TODO FIXME break up - spotters, getStateMetarArrayForWXOGL
        wxglRender.constructPolygons("", urlString, true)
        // work-around for a bug in which raster doesn't show on first launch
        if (wxglRender.product == "NCR" || wxglRender.product == "NCZ") {
            wxglRender.constructPolygons("", urlString, true)
        }
        if ((PolygonType.SPOTTER.pref || PolygonType.SPOTTER_LABELS.pref)) {
            wxglRender.constructSpotters()
        } else {
            wxglRender.deconstructSpotters()
        }
        if (PolygonType.STI.pref) {
            wxglRender.constructStiLines()
        } else {
            wxglRender.deconstructStiLines()
        }
        if (PolygonType.HI.pref) {
            wxglRender.constructHi()
        } else {
            wxglRender.deconstructHi()
        }
        if (PolygonType.TVS.pref) {
            wxglRender.constructTvs()
        } else {
            wxglRender.deconstructTvs()
        }
        if (RadarPreferences.locationDotFollowsGps) {
            fnGps()
        }
        if (PolygonType.LOCDOT.pref || RadarPreferences.locationDotFollowsGps) {
            val latLon = fnGetLatLon()
            wxglRender.constructLocationDot(latLon.latString, latLon.lonString, archiveMode)
        } else {
            wxglRender.deconstructLocationDot()
        }
        if ((PolygonType.OBS.pref || PolygonType.WIND_BARB.pref)) {
            UtilityMetar.getStateMetarArrayForWXOGL(context, wxglRender.rid, wxglRender.paneNumber)
        }
        if (PolygonType.WIND_BARB.pref) {
            wxglRender.constructWBLines()
        } else {
            wxglRender.deconstructWBLines()
        }
        if (PolygonType.SWO.pref) {
            UtilitySwoDayOne.get(context)
            wxglRender.constructSwoLines()
        } else {
            wxglRender.deconstructSwoLines()
        }
    }

    fun resetGlview(wxglSurfaceView: WXGLSurfaceView, wxglRender: WXGLRender) {
        wxglSurfaceView.scaleFactor = RadarPreferences.wxoglSize / 10.0f
        wxglRender.setViewInitial(RadarPreferences.wxoglSize / 10.0f, 0.0f, 0.0f)
        wxglSurfaceView.requestRender()
    }
}
