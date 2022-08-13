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
import joshuatee.wx.ui.ObjectDialogue
import joshuatee.wx.ui.ObjectImageMap
import joshuatee.wx.util.*
import kotlin.math.roundToInt
import joshuatee.wx.Extensions.*
import joshuatee.wx.common.GlobalVariables
import joshuatee.wx.objects.*
import joshuatee.wx.settings.RadarPreferences

internal object UtilityRadarUI {

    const val longPressRadarSiteRegex = "\\) ([A-Z]{3,4}) "
    private const val lastRadarTimePref = "NEXRADDOWNLOAD_TIME_LAST_RAN"

    fun updateLastRadarTime(context: Context) {
        Utility.writePref(context, lastRadarTimePref, ObjectDateTime.getCurrentLocalTimeAsString())
    }

    fun getLastRadarTime(context: Context) = Utility.readPref(context, lastRadarTimePref, "")

    private fun getRadarStatus(activity: Activity, wxglRender: WXGLRender) {
        FutureText2(activity,
                { UtilityDownload.getRadarStatusMessage(activity, wxglRender.rid) },
                { s ->
                    var radarStatus = s
                    if (radarStatus == "") {
                        radarStatus = "The current radar status for " + wxglRender.rid + " is not available."
                    }
                    ObjectDialogue(activity, Utility.fromHtml(radarStatus))
                }
        )
    }

    private fun getMetar(wxglSurfaceView: WXGLSurfaceView, activity: Activity) {
        FutureText2(activity,
                { UtilityMetar.findClosestMetar(activity, wxglSurfaceView.latLon) },
                { s -> ObjectDialogue(activity, s) }
        )
    }

    private fun showNearestForecast(context: Context, wxglSurfaceView: WXGLSurfaceView) {
        Route.forecast(context, arrayOf(wxglSurfaceView.newY.toString(), "-" + wxglSurfaceView.newX.toString()))
    }

    private fun showNearestMeteogram(context: Context, wxglSurfaceView: WXGLSurfaceView) {
        // http://www.nws.noaa.gov/mdl/gfslamp/meteoform.php
        // http://www.nws.noaa.gov/mdl/gfslamp/meteo.php?BackHour=0&TempBox=Y&DewBox=Y&SkyBox=Y&WindSpdBox=Y&WindDirBox=Y&WindGustBox=Y&CigBox=Y&VisBox=Y&ObvBox=Y&PtypeBox=N&PopoBox=Y&LightningBox=Y&ConvBox=Y&sta=KTEW
        val obsSite = UtilityMetar.findClosestObservation(context, wxglSurfaceView.latLon)
        Route.image(context, arrayOf(UtilityWXOGL.getMeteogramUrl(obsSite.name), obsSite.name + " Meteogram"))
    }

    private fun showNearestWarning(context: Context, wxglSurfaceView: WXGLSurfaceView) {
        val url = UtilityWXOGL.showTextProducts(wxglSurfaceView.latLon)
        if (url != "") {
            Route.hazard(context, arrayOf(url, ""))
        }
    }

    fun addItemsToLongPress(
            longPressList: MutableList<String>,
            lat: String,
            lon: String,
            context: Context,
            wxglSurfaceView: WXGLSurfaceView,
            wxglRender: WXGLRender,
            longPressDialogue: ObjectDialogue
    ) {
        longPressList.clear()
        val locX = To.double(lat)
        val locY = To.double(lon)
        val pointX = wxglSurfaceView.newY
        val pointY = wxglSurfaceView.newX * -1.0
        val dist = LatLon.distance(LatLon(locX, locY), LatLon(pointX, pointY), DistanceUnit.MILE)
        val ridX = To.double(Utility.getRadarSiteX(wxglRender.rid))
        val ridY = -1.0 * To.double(Utility.getRadarSiteY(wxglRender.rid))
        val distRid = LatLon.distance(LatLon(ridX, ridY), LatLon(pointX, pointY), DistanceUnit.MILE)
        val distRidKm = LatLon.distance(LatLon(ridX, ridY), LatLon(pointX, pointY), DistanceUnit.KM)
        val latLonTitle = wxglSurfaceView.newY.toString().take(6) + ", -" + wxglSurfaceView.newX.toString().take(6)
        longPressDialogue.setTitle(latLonTitle)
        longPressList.add(dist.toString().take(6) + " miles from location")
        longPressList.add(distRid.toString().take(6) + " miles from " + wxglRender.rid)
        val heightAgl = UtilityMath.getRadarBeamHeight(wxglRender.wxglNexradLevel3.degree.toDouble(), distRidKm)
        val heightMsl = wxglRender.wxglNexradLevel3.radarHeight + heightAgl
        longPressList.add("Beam Height MSL: " + heightMsl.roundToInt().toString() + " ft, AGL: " + heightAgl.roundToInt().toString() + " ft")
        if (RadarPreferences.radarShowWpcFronts) {
            var wpcFrontsTimeStamp = Utility.readPref(context,"WPC_FRONTS_TIMESTAMP", "")
            wpcFrontsTimeStamp = wpcFrontsTimeStamp.replace(ObjectDateTime.getYear().toString(), "")
            if (wpcFrontsTimeStamp.length > 6) {
                wpcFrontsTimeStamp = wpcFrontsTimeStamp.insert(4, " ")
            }
            longPressList.add(GlobalVariables.newline + "WPC Fronts: " + wpcFrontsTimeStamp)
        }
        longPressList += wxglRender.ridNewList.map {
            "Radar: (" + it.distance.roundToInt() + " mi) " + it.name + " " + Utility.getRadarSiteName(it.name)
        }
        val obsSite = UtilityMetar.findClosestObservation(context, wxglSurfaceView.latLon)
        if ((RadarPreferences.radarWarnings || ObjectPolygonWarning.areAnyEnabled()) && ObjectPolygonWarning.isCountNonZero()) {
            longPressList.add("Show Warning")
        }
        // Thanks to Ely
        if (RadarPreferences.radarWatMcd && ObjectPolygonWatch.watchLatlonCombined.value != "") {
            longPressList.add("Show Watch")
        }
        if (RadarPreferences.radarWatMcd && ObjectPolygonWatch.polygonDataByType[PolygonType.MCD]!!.latLonList.value != "") {
            longPressList.add("Show MCD")
        }
        if (RadarPreferences.radarMpd && ObjectPolygonWatch.polygonDataByType[PolygonType.MPD]!!.latLonList.value != "") {
            longPressList.add("Show MPD")
        }
        // end Thanks to Ely
        longPressList.add("Nearest observation: " + obsSite.name + " (" + obsSite.distance.roundToInt() + " mi)")
        longPressList.add("Nearest forecast: $latLonTitle")
        longPressList.add("Nearest meteogram: " + obsSite.name)
        longPressList.add("Radar status message: " + wxglRender.rid)
        longPressDialogue.show()
    }

    fun doLongPressAction(
            s: String,
            activity: Activity,
            wxglSurfaceView: WXGLSurfaceView,
            wxglRender: WXGLRender,
            function: (String) -> Unit
    ) {
        when {
            s.contains("miles from") -> {}
            s.contains("Show Warning") -> showNearestWarning(activity, wxglSurfaceView)
            s.contains("Show Watch") -> showNearestProduct(activity, PolygonType.WATCH, wxglSurfaceView)
            s.contains("Show MCD") -> showNearestProduct(activity, PolygonType.MCD, wxglSurfaceView)
            s.contains("Show MPD") -> showNearestProduct(activity, PolygonType.MPD, wxglSurfaceView)
            s.contains("Nearest observation") -> getMetar(wxglSurfaceView, activity)
            s.contains("Nearest forecast") -> showNearestForecast(activity, wxglSurfaceView)
            s.contains("Nearest meteogram") -> showNearestMeteogram(activity, wxglSurfaceView)
            s.contains("Radar status message") -> getRadarStatus(activity, wxglRender)
            else -> function(s)
        }
    }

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

    fun initWxOglGeom(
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
//            Thread {
//                wxglRender.constructGenericGeographic(wxglRender.geographicBuffers[GeographyType.STATE_LINES]!!)
//                wxglSurfaceView.requestRender()
//            }.start()
            listOf(
                    GeographyType.STATE_LINES,
                    GeographyType.LAKES,
                    GeographyType.COUNTY_LINES,
                    GeographyType.HIGHWAYS,
                    GeographyType.HIGHWAYS_EXTENDED
            ).forEach {
                Thread {
                    if (it.pref) {
                        wxglRender.constructGenericGeographic(wxglRender.geographicBuffers[it]!!)
                        wxglSurfaceView.requestRender()
                    } else {
                        wxglRender.deconstructGenericGeographic(wxglRender.geographicBuffers[it]!!)
                    }
                }.start()
            }
//            Thread {
//                if (GeographyType.LAKES.pref) {
//                    wxglRender.constructGenericGeographic(wxglRender.geographicBuffers[GeographyType.LAKES]!!)
//                } else {
//                    wxglRender.deconstructGenericGeographic(wxglRender.geographicBuffers[GeographyType.LAKES]!!)
//                }
//            }.start()
//            Thread {
//                if (GeographyType.COUNTY_LINES.pref) {
//                    wxglRender.constructGenericGeographic(wxglRender.geographicBuffers[GeographyType.COUNTY_LINES]!!)
//                    wxglSurfaceView.requestRender()
//                } else {
//                    wxglRender.deconstructGenericGeographic(wxglRender.geographicBuffers[GeographyType.COUNTY_LINES]!!)
//                }
//            }.start()
//            Thread {
//                if (GeographyType.HIGHWAYS.pref) {
//                    wxglRender.constructGenericGeographic(wxglRender.geographicBuffers[GeographyType.HIGHWAYS]!!)
//                    wxglSurfaceView.requestRender()
//                } else {
//                    wxglRender.deconstructGenericGeographic(wxglRender.geographicBuffers[GeographyType.HIGHWAYS]!!)
//                }
//            }.start()
//            Thread {
////                if (RadarPreferences.radarHwEnhExt) {
//                if (GeographyType.HIGHWAYS_EXTENDED.pref) {
//                    wxglRender.constructGenericGeographic(wxglRender.geographicBuffers[GeographyType.HIGHWAYS_EXTENDED]!!)
//                    wxglSurfaceView.requestRender()
//                } else {
//                    wxglRender.deconstructGenericGeographic(wxglRender.geographicBuffers[GeographyType.HIGHWAYS_EXTENDED]!!)
//                }
//            }.start()
            wxglTextObjects[index].addLabels()
            oldRadarSites[index] = wxglRenders[index].rid
        }
        Thread {
            if (PolygonType.TST.pref && !archiveMode) {
                wxglRender.constructWarningLines()
            } else {
                wxglRender.deconstructWarningLines()
            }
            if (PolygonType.MCD.pref && !archiveMode) {
                wxglRender.constructGenericLines(wxglRender.polygonBuffers[PolygonType.WATCH]!!)
                wxglRender.constructGenericLines(wxglRender.polygonBuffers[PolygonType.WATCH_TORNADO]!!)
//                wxglRender.constructWatchLines()
//                wxglRender.constructMcdLines()
                wxglRender.constructGenericLines(wxglRender.polygonBuffers[PolygonType.MCD]!!)

            } else {
                wxglRender.deconstructGenericLines(wxglRender.polygonBuffers[PolygonType.WATCH]!!)
                wxglRender.deconstructGenericLines(wxglRender.polygonBuffers[PolygonType.WATCH_TORNADO]!!)
//                wxglRender.deconstructWatchLines()
//                wxglRender.deconstructMcdLines()
                wxglRender.deconstructGenericLines(wxglRender.polygonBuffers[PolygonType.MCD]!!)

            }
            if (PolygonType.MPD.pref && !archiveMode) {
//                wxglRender.constructMpdLines()
                wxglRender.constructGenericLines(wxglRender.polygonBuffers[PolygonType.MPD]!!)
            } else {
//                wxglRender.deconstructMpdLines()
                wxglRender.deconstructGenericLines(wxglRender.polygonBuffers[PolygonType.MPD]!!)
            }
            wxglRender.constructGenericWarningLines()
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
            paneList.forEach { wxglSurfaceViews[it].visibility = View.VISIBLE }
        }
    }

    fun plotWarningPolygons(wxglSurfaceView: WXGLSurfaceView, wxglRender: WXGLRender, archiveMode: Boolean = false) {
        Thread {
            if (PolygonType.TST.pref && !archiveMode) {
                wxglRender.constructWarningLines()
            } else {
                wxglRender.deconstructWarningLines()
            }
            wxglRender.constructGenericWarningLines()
            wxglSurfaceView.requestRender()
        }.start()
    }

//    fun plotWatchPolygons(wxglSurfaceView: WXGLSurfaceView, wxglRender: WXGLRender, archiveMode: Boolean = false) {
//        Thread {
//            if (PolygonType.MCD.pref && !archiveMode) {
//                wxglRender.constructGenericLines(wxglRender.polygonBuffers[PolygonType.WATCH]!!)
//                wxglRender.constructGenericLines(wxglRender.polygonBuffers[PolygonType.WATCH_TORNADO]!!)
//
//            } else {
//                wxglRender.deconstructGenericLines(wxglRender.polygonBuffers[PolygonType.WATCH]!!)
//                wxglRender.deconstructGenericLines(wxglRender.polygonBuffers[PolygonType.WATCH_TORNADO]!!)
//            }
//            wxglSurfaceView.requestRender()
//        }.start()
//    }

    fun plotPolygons(polygonType: PolygonType, wxglSurfaceView: WXGLSurfaceView, wxglRender: WXGLRender, archiveMode: Boolean = false) {
        Thread {
            if (polygonType.pref && !archiveMode) {
                wxglRender.constructGenericLines(wxglRender.polygonBuffers[polygonType]!!)
            } else {
                wxglRender.deconstructGenericLines(wxglRender.polygonBuffers[polygonType]!!)
            }
            //
            // PolygonType.WATCH and PolygonType.WATCH_TORNADO need to be handled together
            //
            if (polygonType == PolygonType.WATCH && polygonType.pref && !archiveMode) {
                wxglRender.constructGenericLines(wxglRender.polygonBuffers[PolygonType.WATCH_TORNADO]!!)
            } else {
                wxglRender.deconstructGenericLines(wxglRender.polygonBuffers[PolygonType.WATCH_TORNADO]!!)
            }
            wxglSurfaceView.requestRender()
        }.start()
    }

    fun plotWpcFronts(wxglSurfaceView: WXGLSurfaceView, wxglRender: WXGLRender, archiveMode: Boolean = false) {
        Thread {
            if (RadarPreferences.radarShowWpcFronts && !archiveMode) {
                wxglRender.constructWpcFronts()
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
            showExtras: Boolean,
            archiveMode: Boolean = false
    ) {
        // TODO FIXME break up - spotters, getStateMetarArrayForWXOGL
        wxglRender.constructPolygons("", urlString, true)
        // work-around for a bug in which raster doesn't show on first launch
        if (wxglRender.product == "NCR" || wxglRender.product == "NCZ") {
            wxglRender.constructPolygons("", urlString, true)
        }
        if ((PolygonType.SPOTTER.pref || PolygonType.SPOTTER_LABELS.pref) && !archiveMode) {
            wxglRender.constructSpotters()
        } else {
            wxglRender.deconstructSpotters()
        }
        if (PolygonType.STI.pref && !archiveMode) {
            wxglRender.constructStiLines()
        } else {
            wxglRender.deconstructStiLines()
        }
        if (PolygonType.HI.pref && !archiveMode) {
            wxglRender.constructHi()
        } else {
            wxglRender.deconstructHi()
        }
        if (PolygonType.TVS.pref && !archiveMode) {
            wxglRender.constructTvs()
        } else {
            wxglRender.deconstructTvs()
        }
        if (RadarPreferences.locationDotFollowsGps && !archiveMode) {
            fnGps()
        }
        if (PolygonType.LOCDOT.pref || archiveMode || RadarPreferences.locationDotFollowsGps) {
            val latLon = fnGetLatLon()
            wxglRender.constructLocationDot(latLon.latString, latLon.lonString, archiveMode)
        } else {
            wxglRender.deconstructLocationDot()
        }
        if ((PolygonType.OBS.pref || PolygonType.WIND_BARB.pref) && !archiveMode) {
            UtilityMetar.getStateMetarArrayForWXOGL(context, wxglRender.rid, wxglRender.paneNumber)
        }
        if (PolygonType.WIND_BARB.pref && !archiveMode) {
            wxglRender.constructWBLines()
        } else {
            wxglRender.deconstructWBLines()
        }
        if (showExtras) {
            /*if ((PolygonType.OBS.pref || PolygonType.WIND_BARB.pref) && !archiveMode) {
                UtilityMetar.getStateMetarArrayForWXOGL(context, wxglRender.rid, wxglRender.paneNumber)
            }
            if (PolygonType.WIND_BARB.pref && !archiveMode) {
                wxglRender.constructWBLines()
            } else {
                wxglRender.deconstructWBLines()
            }*/
            if (PolygonType.SWO.pref && !archiveMode) {
                UtilitySwoDayOne.get(context)
                wxglRender.constructSwoLines()
            } else {
                wxglRender.deconstructSwoLines()
            }
        }
    }

    fun resetGlview(wxglSurfaceView: WXGLSurfaceView, wxglRender: WXGLRender) {
        wxglSurfaceView.scaleFactor = RadarPreferences.wxoglSize / 10.0f
        wxglRender.setViewInitial(RadarPreferences.wxoglSize / 10.0f, 0.0f, 0.0f)
        wxglSurfaceView.requestRender()
    }

    private fun showNearestProduct(context: Context, polygonType: PolygonType, wxglSurfaceView: WXGLSurfaceView) {
        val text = UtilityWatch.show(wxglSurfaceView.latLon, polygonType)
        if (text != "") {
            Route.mcd(context, arrayOf(text, "", polygonType.toString()))
        }
    }
}
