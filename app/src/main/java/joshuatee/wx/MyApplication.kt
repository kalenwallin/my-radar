/*

    Copyright 2013, 2014, 2015, 2016, 2017, 2018, 2019, 2020  joshua.tee@gmail.com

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

package joshuatee.wx

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import android.util.DisplayMetrics
import android.util.TypedValue
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import joshuatee.wx.audio.UtilityTts
import joshuatee.wx.objects.GeographyType
import joshuatee.wx.objects.PolygonType
import joshuatee.wx.radar.RadarGeometry
import joshuatee.wx.radar.WXGLNexrad
import joshuatee.wx.radarcolorpalettes.ObjectColorPalette
import joshuatee.wx.settings.Location
import joshuatee.wx.settings.NotificationPreferences
import joshuatee.wx.settings.RadarPreferences
import joshuatee.wx.settings.UtilityHomeScreen
import joshuatee.wx.util.UtilityLog
import okhttp3.Interceptor
import okhttp3.OkHttpClient

//
// Class that has methods that run at app start and store critical preference data structures
//
class MyApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
        preferences = PreferenceManager.getDefaultSharedPreferences(this)
        editor = preferences.edit()
        preferencesTelecine = getSharedPreferences("telecine", Context.MODE_PRIVATE)
        contentResolverLocal = contentResolver
        val res = resources
        dm = res.displayMetrics
        deviceScale = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1f, dm)
        padding = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, res.getDimension(R.dimen.padding_dynamic_tv), dm).toInt()
        paddingSettings = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, res.getDimension(R.dimen.padding_dynamic_tv_settings), dm).toInt()
        paddingSmall = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, res.getDimension(R.dimen.padding_dynamic_tv_small), dm).toInt()
        lLpadding = res.getDimension(R.dimen.padding_ll)
        val tv = TypedValue()
        if (theme.resolveAttribute(android.R.attr.actionBarSize, tv, true)) {
            actionBarHeight = TypedValue.complexToDimensionPixelSize(tv.data, res.displayMetrics)
        }
        initPreferences(this)
        Location.refreshLocationData(this)
//        System.setProperty("http.keepAlive", "false")
//        newline = System.getProperty("line.separator") ?: "\n"
        newline = System.lineSeparator()
        okhttpInit()
        if (NotificationPreferences.notifTts) {
            UtilityTts.initTts(applicationContext)
            UtilityLog.d("wx", "DEBUG: TTS init for notif" )
        }
        if (!loadedBuffers) {
            initBuffers(this)
        }
        PolygonType.refresh()
    }

    companion object {
        val HM_CLASS = mutableMapOf<String, Class<*>>()
        val HM_CLASS_ARGS = mutableMapOf<String, Array<String>>()
        val HM_CLASS_ID = mutableMapOf<String, String>()
        var httpClient: OkHttpClient? = null
        lateinit var preferences: SharedPreferences
        private lateinit var preferencesTelecine: SharedPreferences
        lateinit var editor: SharedPreferences.Editor
        lateinit var dm: DisplayMetrics
        lateinit var appContext: Context
        var deviceScale = 0.0f
        var cardCorners = 0.0f
        var padding = 0
        var paddingSettings = 0
        var paddingSmall = 0
        var lLpadding = 0.0f
        var actionBarHeight = 0
        var telecineVideoSizePercentage = 0
        var telecineSwitchShowCountdown = false
        var telecineSwitchRecordingNotification = false
        const val telecineSwitchShowTouches = false
        var contentResolverLocal: ContentResolver? = null
        var newline = ""
        var space: Pattern = Pattern.compile(" ")
        var colon: Pattern = Pattern.compile(":")
        var slash: Pattern = Pattern.compile("/")
        var comma: Pattern = Pattern.compile(",")
        val severeDashboardTor = DataStorage("SEVERE_DASHBOARD_TOR")
        val severeDashboardTst = DataStorage("SEVERE_DASHBOARD_TST")
        val severeDashboardFfw = DataStorage("SEVERE_DASHBOARD_FFW")
        val severeDashboardWat = DataStorage("SEVERE_DASHBOARD_WAT")
        val severeDashboardMcd = DataStorage("SEVERE_DASHBOARD_MCD")
        val severeDashboardMpd = DataStorage("SEVERE_DASHBOARD_MPD")
        val watchLatLon = DataStorage("WATCH_LATLON")
        val watchLatLonTor = DataStorage("WATCH_LATLON_TOR")
        val watchNoList = DataStorage("WATCH_NO_LIST")
        val watchLatLonList = DataStorage("WATCH_LATLON_LIST")
        val mcdLatLon = DataStorage("MCD_LATLON")
        val mcdNoList = DataStorage("MCD_NO_LIST")
        val mpdLatLon = DataStorage("MPD_LATLON")
        val mpdNoList = DataStorage("MPD_NO_LIST")
        val locations = mutableListOf<Location>()

        fun initPreferences(context: Context) {
            RadarPreferences.initRadarPreferences()
            UIPreferences.initPreferences(context)
            UtilityHomeScreen.setupMap()
            RadarPreferences.radarGeometrySetColors()
            NotificationPreferences.initPreferences()
            listOf(94, 99, 134, 135, 159, 161, 163, 165, 172).forEach {
                ObjectColorPalette.radarColorPalette[it] = getInitialPreferenceString("RADAR_COLOR_PALETTE_$it", "CODENH")
            }
            cardCorners = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, preferences.getInt("CARD_CORNER_RADIUS", 0).toFloat(), dm)
            telecineVideoSizePercentage = preferencesTelecine.getInt("video-size", 100)
            telecineSwitchShowCountdown = preferencesTelecine.getBoolean("show-countdown", false)
            telecineSwitchRecordingNotification = preferencesTelecine.getBoolean("recording-notification", false)
            WXGLNexrad.colorPaletteProducts.forEach {
                ObjectColorPalette.radarColorPaletteList[it] = getInitialPreferenceString("RADAR_COLOR_PALETTE_" + it + "_LIST", "")
            }
            Location.currentLocationStr = getInitialPreferenceString("CURRENT_LOC_FRAGMENT", "1")
            severeDashboardTor.update(context)
            severeDashboardTst.update(context)
            severeDashboardFfw.update(context)
            severeDashboardWat.update(context)
            severeDashboardMcd.update(context)
            severeDashboardMpd.update(context)
            watchNoList.update(context)
            watchLatLonList.update(context)
            watchLatLon.update(context)
            watchLatLonTor.update(context)
            mcdLatLon.update(context)
            mcdNoList.update(context)
            mpdLatLon.update(context)
            mpdNoList.update(context)
        }

        var loadedBuffers = false
        fun initBuffers(context: Context) {
            loadedBuffers = true
            ColorPalettes.initialize(context)
            initRadarGeometryAll(context)
            GeographyType.refresh()
        }

        private fun initRadarGeometryAll(context: Context) {
            RadarPreferences.initGenericRadarWarnings(context)
            GeographyType.values().forEach {
                RadarGeometry.initRadarGeometryByType(context, it)
            }
        }

        private fun okhttpInit() {
            val okHttp3Interceptor = Interceptor { chain ->
                val request = chain.request()
                var response = chain.proceed(request)
                var tryCount = 0
                while (!response.isSuccessful && tryCount < 3) {
                    tryCount += 1
                    response.close()
                    response = chain.proceed(request)
                }
                response
            }
            httpClient = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .addInterceptor(okHttp3Interceptor)
                    .build()
        }

        private fun getInitialPreferenceString(pref: String, initValue: String) = preferences.getString(pref, initValue) ?: initValue
    }
}
