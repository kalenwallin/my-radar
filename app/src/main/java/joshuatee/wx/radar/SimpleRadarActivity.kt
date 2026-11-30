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

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.Color
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.Toolbar
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import joshuatee.wx.R
import joshuatee.wx.WX
import joshuatee.wx.external.ExternalPolygon
import joshuatee.wx.objects.LatLon
import joshuatee.wx.objects.ObjectWarning
import joshuatee.wx.objects.PolygonWarning
import joshuatee.wx.objects.PolygonWarningType
import joshuatee.wx.objects.Route
import joshuatee.wx.objects.Site
import joshuatee.wx.settings.RadarPreferences
import joshuatee.wx.settings.UtilityLocation
import joshuatee.wx.util.Utility
import joshuatee.wx.util.UtilityImg
import joshuatee.wx.util.UtilityLog
import joshuatee.wx.objects.ProjectionType
import joshuatee.wx.util.ProjectionNumbers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt

class SimpleRadarActivity : VideoRecordActivity() {

    //
    // A streamlined radar screen and the app's start screen. It shows base reflectivity
    // from the radar nearest to the device (unless the user picks one) with the other
    // radars around the user drawn underneath it, the device location, warning outlines,
    // a plain color key, a loop of the past hour that runs on into a forecast for the next
    // hour (SimpleRadarNowcast) and a banner when a warning covers the user's location.
    // Everything else lives in the full app (WX).
    //
    // The drawing reuses the regular radar stack (NexradStatePane / NexradRender);
    // its prefs are kept separate so it never changes the full radar's site or view.
    //

    companion object {
        // "" means "use the radar nearest to the device"
        private const val PREF_SITE = "SIMPLE_RADAR_SITE"
        private const val PREF_HIDDEN_SITES = "SIMPLE_RADAR_HIDDEN_SITES"
        private const val PREF_ADDED_SITES = "SIMPLE_RADAR_ADDED_SITES"
        private const val PREF_SHOW_LIGHT = "SIMPLE_RADAR_SHOW_LIGHT"
        private const val PREF_HIDE_CLUTTER = "SIMPLE_RADAR_HIDE_CLUTTER"
        // index into IMAGERY_CHOICES; 0 is none (the default)
        private const val PREF_IMAGERY = "SIMPLE_RADAR_IMAGERY"

        // menu item and what it draws, bottom first
        private val IMAGERY_CHOICES = listOf(
            R.id.action_simple_radar_imagery_none to listOf(),
            R.id.action_simple_radar_imagery_clouds to listOf(SimpleRadarImagery.Kind.CLOUDS),
            R.id.action_simple_radar_imagery_aerial to listOf(SimpleRadarImagery.Kind.AERIAL),
            R.id.action_simple_radar_imagery_both to
                    listOf(SimpleRadarImagery.Kind.AERIAL, SimpleRadarImagery.Kind.CLOUDS),
        )
        private const val PREF_INITIALIZED = "SIMPLE_RADAR_INITIALIZED"
        private const val PRODUCT = "N0Q"

        // nearby radars drawn under the main one
        private const val MAX_NEIGHBORS = 5
        private const val NEIGHBOR_RANGE_MILES = 250
        private const val NEARBY_SELECTION_COUNT = 20

        // watches / zone warnings are loaded for states with a radar this close to the user
        private const val ALERT_RANGE_MILES = 400

        // loop: frames from the main radar over the last hour, each paired with the
        // closest-in-time frame from every nearby radar
        private const val LOOP_MS = 60 * 60 * 1000L
        private const val MAX_FRAMES = 12
        private const val FRAME_MATCH_MS = 8 * 60 * 1000L

        // a scan's classification is posted about when the scan is (see SimpleRadarEchoFilter)
        private const val CLASSIFICATION_MATCH_MS = 3 * 60 * 1000L

        // playback speed (index into SPEEDS), remembered between visits
        private const val PREF_SPEED = "SIMPLE_RADAR_SPEED"
        private val SPEEDS = floatArrayOf(0.5f, 1.0f, 2.0f)
        private val SPEED_LABELS = intArrayOf(
            R.string.simple_radar_speed_half,
            R.string.simple_radar_speed_normal,
            R.string.simple_radar_speed_double
        )

        private const val REFRESH_INTERVAL_MS = 2 * 60 * 1000L
        private const val CLOCK_INTERVAL_MS = 30 * 1000L
        private const val OLD_SCAN_MINUTES = 15
        private const val LOCATION_REQUEST_CODE = 2
        private val PICKER_ACCENT = Color.rgb(61, 220, 132)

        // most dangerous first; the banner shows the first one that covers the user
        private val bannerWarnings = listOf(
            PolygonWarningType.TornadoWarning,
            PolygonWarningType.ThunderstormWarning,
            PolygonWarningType.SnowSquallWarning,
            PolygonWarningType.FlashFloodWarning,
        )
        private val bannerColors = mapOf(
            PolygonWarningType.TornadoWarning to Color.rgb(198, 40, 40),
            PolygonWarningType.ThunderstormWarning to Color.rgb(230, 81, 0),
            PolygonWarningType.SnowSquallWarning to Color.rgb(106, 27, 154),
            PolygonWarningType.FlashFloodWarning to Color.rgb(27, 94, 32),
        )
    }

    private lateinit var nexradState: NexradStatePane
    private lateinit var statusView: TextView
    private lateinit var timeline: SimpleRadarTimelineView
    private lateinit var timelineRow: View
    private lateinit var speedButton: MaterialButton
    private lateinit var liveButton: MaterialButton
    private var speedIndex = 1
    private lateinit var playButton: MaterialButton
    private lateinit var warningBanner: LinearLayout
    private lateinit var warningTitle: TextView
    private lateinit var warningDetail: TextView
    private lateinit var alertKey: TextView
    private lateinit var areaAlerts: SimpleRadarAlerts
    private lateinit var imagery: SimpleRadarImagery
    private var cloudTimesJob: Job? = null
    private var alertJob: Job? = null
    private var overlaySite = ""
    private var overlayVersion = -1

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private var loopJob: Job? = null
    private var warningJob: Job? = null
    private var neighborJob: Job? = null
    private var frameFiles = listOf<String>()

    // A nearby radar: its data holder and where to draw it in the main radar's projection.
    private class Neighbor(
        val site: String,
        val render: NexradRender,
        val layer: NexradRender.MosaicLayer
    )

    // farthest first, which is the draw order (closer radars end up on top)
    private var neighbors = listOf<Neighbor>()
    private var neighborsMainSite = ""

    // Keep a holder per site so adding/removing a radar cannot reuse a holder while an
    // earlier download is still finishing. Each site also has its own download file.
    private val neighborRenders = mutableMapOf<String, NexradRender>()
    private var addedRadarSites = emptySet<String>()

    // A downloaded loop scan and the echo filter to decode it with (null shows it unfiltered).
    private class FrameFile(val name: String, val filter: SimpleRadarEchoFilter?)

    // timeMillis is the main radar's scan time
    private class LoopFrame(val timeMillis: Long, val main: FrameFile, val neighbors: List<FrameFile?>)

    // where the user is: GPS when allowed, otherwise the location saved in the full app's settings (west longitudes negative)
    private lateinit var userLatLon: LatLon
    private var userMovedMap = false

    // userMovedMap as it was before the latest touch, so a plain tap can put it back
    private var userMovedMapBeforeTouch = false
    private var alertTapJob: Job? = null
    private var latestScanMillis = 0L
    private var loadFailed = false
    private var warningUrl = ""

    // the loop is open (loading, playing or paused)
    private val isLoopOpen get() = loopJob?.isActive == true

    @SuppressLint("MissingSuperCall")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState, R.layout.activity_simple_radar, null, bottomToolbar = false)
        supportActionBar?.setDisplayHomeAsUpEnabled(false)
        toolbar.elevation = 0.0f
        toolbar.overflowIcon?.setTint(Color.WHITE)
        toolbar.setOnClickListener { showRadarPicker() }
        statusView = findViewById(R.id.simple_radar_status)
        timeline = findViewById(R.id.simple_radar_timeline)
        timelineRow = findViewById(R.id.simple_radar_timeline_row)
        speedButton = findViewById(R.id.simple_radar_speed)
        liveButton = findViewById(R.id.simple_radar_live)
        playButton = findViewById(R.id.simple_radar_play)
        warningBanner = findViewById(R.id.simple_radar_warning)
        warningTitle = findViewById(R.id.simple_radar_warning_title)
        warningDetail = findViewById(R.id.simple_radar_warning_detail)
        alertKey = findViewById(R.id.simple_radar_alert_key)
        areaAlerts = SimpleRadarAlerts(applicationContext)
        playButton.setOnClickListener { onPlayButton() }
        liveButton.setOnClickListener { closeLoop() }
        timeline.onScrubStart = { if (isPlaying) pauseLoop() }
        timeline.onScrub = { scrubLoop(it) }
        speedIndex = Utility.readPrefInt(this, PREF_SPEED, 1).coerceIn(0, SPEEDS.size - 1)
        speedButton.setOnClickListener { changeSpeed() }
        updateSpeedButton()
        compactPanelInLandscape()
        findViewById<View>(R.id.simple_radar_my_location).setOnClickListener {
            requestFreshLocation()
            resetZoom()
            centerOnUser()
        }
        warningBanner.setOnClickListener {
            if (warningUrl != "") {
                Route.hazard(this, warningUrl)
            }
        }
        turnOnWarningsOnce()
        nexradState = NexradStatePane(this, 1, listOf(R.id.rl), 1, 1)
        nexradState.render.hiddenRadarSites = Utility.readPref(this, PREF_HIDDEN_SITES, "")
            .split(",").filter { it.isNotEmpty() }.toSet()
        addedRadarSites = Utility.readPref(this, PREF_ADDED_SITES, "")
            .split(",").filter { RadarSites.getName(it).isNotEmpty() }.toSet()
        nexradState.render.data.radarBuffers.captureReflectivity = true
        val surface = nexradState.surface
        imagery = SimpleRadarImagery(applicationContext) { surface.requestRender() }
        imagery.kinds = IMAGERY_CHOICES[imageryChoice].second
        nexradState.render.imagery = imagery
        updateLightPrecipitation()
        NexradDraw.initGlView(0, nexradState, this, changeListener)
        with(nexradState.surface) {
            // the surface view hides "its" toolbars while panning; give it a spare one
            // so the title and menu stay put
            toolbar = Toolbar(this@SimpleRadarActivity)
            toolbarBottom = Toolbar(this@SimpleRadarActivity)
            simpleGestures = true
            onSimpleTap = ::onMapTap
        }
        nexradState.render.state.showGpsDot = true
        nexradState.product = PRODUCT
        resetZoom()
        userLatLon = lastKnownLatLon()
        nexradState.radarSite = pickRadarSite()
        if (hasLocationPermission()) {
            requestFreshLocation()
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                LOCATION_REQUEST_CODE
            )
        }
        getContent(centerAfter = true)
    }

    // Sideways there is little height, so the control card becomes a small one in the corner
    // (about as wide as it is on an upright phone) instead of a tall bar across the map.
    private fun compactPanelInLandscape() {
        if (resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) {
            return
        }
        fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
        val panel = findViewById<View>(R.id.simple_radar_panel)
        (panel.layoutParams as FrameLayout.LayoutParams).apply {
            width = dp(340)
            gravity = Gravity.BOTTOM or Gravity.START
            setMargins(dp(8), dp(8), dp(8), dp(8))
        }
        panel.setPadding(dp(12), dp(10), dp(12), dp(10))
        val myLocation = findViewById<View>(R.id.simple_radar_my_location)
        listOf(playButton, speedButton, myLocation).forEach { it.layoutParams.height = dp(40) }
        listOf(speedButton, myLocation).forEach { it.layoutParams.width = dp(40) }
        ((playButton.parent as View).layoutParams as LinearLayout.LayoutParams).topMargin = dp(8)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.simple_radar, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_simple_radar_show_light)?.isChecked = showLightPrecipitation
        menu.findItem(R.id.action_simple_radar_show_clutter)?.isChecked = !hideClutter
        menu.findItem(IMAGERY_CHOICES[imageryChoice].first)?.isChecked = true
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_simple_radar_refresh -> closeLoop()

            R.id.action_simple_radar_choose -> showRadarPicker()
            R.id.action_simple_radar_show_light -> {
                val show = !showLightPrecipitation
                Utility.writePrefInt(this, PREF_SHOW_LIGHT, if (show) 1 else 0)
                item.isChecked = show
                updateLightPrecipitation()
                nexradState.draw()
            }
            R.id.action_simple_radar_show_clutter -> {
                val hide = !hideClutter
                Utility.writePrefInt(this, PREF_HIDE_CLUTTER, if (hide) 1 else 0)
                item.isChecked = !hide
                // the scans have to be decoded again (and the classifications downloaded), so
                // reload the latest ones; an open loop closes like it does on refresh
                closeLoop()
            }
            R.id.action_simple_radar_imagery -> {} // opens the choices below
            R.id.action_simple_radar_imagery_none,
            R.id.action_simple_radar_imagery_clouds,
            R.id.action_simple_radar_imagery_aerial,
            R.id.action_simple_radar_imagery_both ->
                setImagery(IMAGERY_CHOICES.indexOfFirst { it.first == item.itemId })
            R.id.action_simple_radar_full_app -> Route(this, WX::class.java)
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    override fun onRestart() {
        super.onRestart()
        nexradState.wxglTextObjects.forEach {
            it.initializeLabels(this)
            it.addLabels()
        }
        getContent()
    }

    override fun onResume() {
        super.onResume()
        nexradState.onResume()
        handler.postDelayed(refreshRunnable, REFRESH_INTERVAL_MS)
        handler.postDelayed(clockRunnable, CLOCK_INTERVAL_MS)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshRunnable)
        handler.removeCallbacks(clockRunnable)
        closeLoop(after = null)
        nexradState.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        nexradState.render.imagery = null
        imagery.close()
        deleteFrameFiles()
        super.onDestroy()
    }

    //
    // Radar
    //

    // On by default; the menu can hide echoes below MODERATE_DBZ.
    private val showLightPrecipitation get() = Utility.readPrefInt(this, PREF_SHOW_LIGHT, 1) == 1

    // Off by default ("Show birds & ground clutter" checked): hiding them downloads each scan's
    // classification too (SimpleRadarEchoFilter), which doubles the downloads and slows loading.
    private val hideClutter get() = Utility.readPrefInt(this, PREF_HIDE_CLUTTER, 0) == 1

    private fun updateLightPrecipitation() {
        nexradState.render.minimumReflectivityDbz =
            if (showLightPrecipitation) null else SimpleRadarLegendView.MODERATE_DBZ
    }

    //
    // Satellite imagery under the radar (SimpleRadarImagery); none unless picked in the menu
    //

    private val imageryChoice: Int
        get() = Utility.readPrefInt(this, PREF_IMAGERY, 0).coerceIn(0, IMAGERY_CHOICES.lastIndex)

    private fun setImagery(choice: Int) {
        Utility.writePrefInt(this, PREF_IMAGERY, choice)
        imagery.kinds = IMAGERY_CHOICES[choice].second
        invalidateOptionsMenu()
        loadCloudTimes(showFailure = true)
        nexradState.draw()
    }

    // Cloud images are requested by time, so find out which times there are (a new one every few minutes).
    private fun loadCloudTimes(showFailure: Boolean = false) {
        if (SimpleRadarImagery.Kind.CLOUDS !in imagery.kinds || cloudTimesJob?.isActive == true) {
            return
        }
        cloudTimesJob = scope.launch {
            val times = withContext(Dispatchers.IO) { SimpleRadarImagery.downloadCloudTimes() }
            if (times.isNotEmpty()) {
                imagery.cloudTimes = times
                nexradState.draw()
            } else if (showFailure && imagery.cloudTimes.isEmpty()) {
                Toast.makeText(
                    this@SimpleRadarActivity,
                    R.string.simple_radar_imagery_unavailable,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun getContent(centerAfter: Boolean = false) {
        if (isLoopOpen) {
            return
        }
        updateTitle()
        if (latestScanMillis == 0L) {
            statusView.text = getString(R.string.simple_radar_loading)
        }
        NexradDraw.initGeom(
            0,
            nexradState.oldRadarSites,
            nexradState.wxglRenders,
            nexradState.wxglTextObjects,
            null,
            nexradState.wxglSurfaceViews,
            {},
            { userLatLon },
            archived = false,
            forceReset = false
        )
        val render = nexradState.render
        val latLon = userLatLon
        val site = nexradState.radarSite
        scope.launch {
            withContext(Dispatchers.IO) {
                loadLatestScan(render, site)
                render.construct.locationDot(latLon.lat, latLon.lon, false)
            }
            if (!isDestroyed && !isLoopOpen) {
                // A failed download leaves the previous file in place, which may be from another
                // radar. Only show data whose header matches the selected site.
                loadFailed = !isFromSite(render.wxglNexradLevel3, site)
                render.state.hideRadar = loadFailed
                latestScanMillis = if (loadFailed) 0L else render.wxglNexradLevel3.scanTimeMillis
                if (centerAfter) {
                    centerOnUser()
                }
                nexradState.draw()
                updateStatus()
            }
        }
        updateNeighbors()
        loadNeighbors()
        loadAreaAlerts()
        loadCloudTimes()
        NexradLayerDownload.download(
            this,
            render,
            nexradState.surface,
            nexradState.wxglTextObjects,
            ::updateWarningBanner,
            showWpcFronts = false
        )
    }

    //
    // Nearby radars
    //

    // These six sites (the main radar plus five neighbors) remain selected by default.
    private fun defaultNeighborSites(): List<Site> =
        RadarSites.getNearest(userLatLon, MAX_NEIGHBORS + 1, includeTdwr = false)
            .filter { it.codeName != nexradState.radarSite && it.distance <= NEIGHBOR_RANGE_MILES }
            .take(MAX_NEIGHBORS)

    private fun siteAtUserDistance(code: String): Site {
        val latLon = RadarSites.getLatLon(code)
        return Site.fromLatLon(code, latLon, LatLon.distance(userLatLon, latLon))
    }

    private fun selectedNeighborSites(): List<Site> =
        (defaultNeighborSites() + addedRadarSites.filter { it != nexradState.radarSite }
            .map { siteAtUserDistance(it) }).distinctBy { it.codeName }

    // Pick the radars around the user (other than the main one). Returns true if the set changed.
    private fun updateNeighbors(): Boolean {
        val main = nexradState.radarSite
        val sites = selectedNeighborSites()
            .sortedByDescending { it.distance }
            .map { it.codeName }
        if (main == neighborsMainSite && sites == neighbors.map { it.site }) {
            return false
        }
        // stop drawing the old layers before their holders get new data
        nexradState.render.mosaicLayers = listOf()
        neighborRenders.keys.retainAll(sites.toSet())
        if (main != neighborsMainSite) {
            // alert shapes are projected for the main radar; rebuilt by loadAreaAlerts
            nexradState.render.areaOverlay = null
            overlaySite = ""
        }
        val projection = ProjectionNumbers(main, ProjectionType.WX_OGL)
        val mainLatitude = RadarSites.getLatLon(main).lat
        neighbors = sites.map { site ->
            val render = neighborRender(site)
            render.state.rid = site
            render.state.product = PRODUCT
            val siteLatLon = RadarSites.getLatLon(site)
            // projection math wants west longitudes positive; drawing has north as +y
            val point = Projection.computeMercatorNumbersF(siteLatLon.lat, -siteLatLon.lon, projection)
            // radials are drawn at a fixed scale per km; Mercator stretches by 1/cos(latitude)
            val scale = cos(Math.toRadians(mainLatitude)) / cos(Math.toRadians(siteLatLon.lat))
            Neighbor(site, render, NexradRender.MosaicLayer(render, point[0], -point[1], scale.toFloat()))
        }
        neighborsMainSite = main
        return true
    }

    private fun neighborRender(site: String): NexradRender =
        neighborRenders.getOrPut(site) {
            val name = "simple$site"
            NexradRender(this, 0).also {
                it.data.radarBuffers.captureReflectivity = true
                it.state.indexString = name
                it.state.timeStampId = name
            }
        }

    // Download and decode the latest scan from each nearby radar. The downloads run side by side
    // and each radar is drawn as soon as its scan is in, so a slow one doesn't hold back the rest.
    private fun loadNeighbors() {
        val current = neighbors
        neighborJob?.cancel()
        neighborJob = scope.launch {
            current.forEach { neighbor ->
                launch {
                    val loaded = withContext(Dispatchers.IO) {
                        loadLatestScan(neighbor.render, neighbor.site)
                        isFromSite(neighbor.render.wxglNexradLevel3, neighbor.site)
                    }
                    if (!isLoopOpen && neighbors === current) {
                        showNeighbor(current, neighbor, loaded)
                    }
                }
            }
        }
    }

    // Add a nearby radar to the map (or take it off if its scan couldn't be loaded), keeping the
    // others as they are and the draw order farthest first.
    private fun showNeighbor(current: List<Neighbor>, neighbor: Neighbor, loaded: Boolean) {
        val shown = nexradState.render.mosaicLayers.toSet()
        nexradState.render.mosaicLayers = current
            .filter { if (it === neighbor) loaded else it.layer in shown }
            .map { it.layer }
        nexradState.draw()
        updateStatus()
    }

    // Download and decode a radar's newest scan. With hideClutter, its classification is
    // downloaded at the same time and the scan is decoded without birds, bugs and ground clutter
    // (SimpleRadarEchoFilter); if the classification is missing or from another time, the scan
    // is shown as is.
    private suspend fun loadLatestScan(render: NexradRender, site: String) = coroutineScope {
        val name = render.state.indexString
        val filterFile = "simple_radar_hca_$name"
        val filter = if (hideClutter) {
            async(Dispatchers.IO) {
                val latest = SimpleRadarFrames.Frame("sn.last", 0L)
                try {
                    if (SimpleRadarFrames.download(this@SimpleRadarActivity, site, SimpleRadarEchoFilter.PRODUCT, latest, filterFile)) {
                        SimpleRadarEchoFilter.read(this@SimpleRadarActivity, filterFile)
                    } else {
                        null
                    }
                } finally {
                    deleteFile(filterFile)
                }
            }
        } else {
            null
        }
        withContext(Dispatchers.IO) {
            NexradDownload.getRadarFile(this@SimpleRadarActivity, "", site, PRODUCT, name)
            val scanFile = "nids$name"
            val header = SimpleRadarNowcast.readHeader(this@SimpleRadarActivity, scanFile)
            render.data.radarBuffers.echoFilter = filter?.await()?.takeIf { header != null && it.matches(header) }
            render.constructPolygons(scanFile, true)
        }
    }

    private fun isFromSite(level3: NexradLevel3, site: String): Boolean {
        val siteLatLon = RadarSites.getLatLon(site)
        return level3.scanTimeMillis != 0L &&
                abs(level3.latitudeOfRadar - siteLatLon.lat) < 0.1 &&
                abs(level3.longitudeOfRadar - siteLatLon.lon) < 0.1
    }

    private fun resetZoom() {
        val zoom = RadarPreferences.wxoglSize / 10.0f
        nexradState.surface.scaleFactor = zoom
        nexradState.render.setViewInitial(zoom, 0.0f, 0.0f)
    }

    // Move the view so the user's location is in the middle of the screen.
    // Same math the full radar uses for "center on location" (NexradRender.onDrawFrame).
    private fun centerOnUser() {
        val state = nexradState.render.state
        val zoom = nexradState.surface.scaleFactor
        val point = Projection.computeMercatorNumbersF(
            userLatLon.lat,
            userLatLon.lon * -1.0,
            state.projectionNumbers
        )
        nexradState.render.setViewInitial(zoom, -point[0] * zoom, point[1] * zoom)
        NexradRenderTextObject.hideLabels(nexradState.wxglTextObjects)
        NexradRenderTextObject.showLabels(nexradState.wxglTextObjects)
        nexradState.draw()
        userMovedMap = false
    }

    private fun changeRadarSite(site: String) {
        nexradState.radarSite = site
        resetZoom()
        closeLoop { getContent(centerAfter = true) }
    }

    private fun pickRadarSite(): String {
        val saved = Utility.readPref(this, PREF_SITE, "")
        return saved.ifEmpty { RadarSites.getNearestCode(userLatLon) }
    }

    private val isAutomaticSite get() = Utility.readPref(this, PREF_SITE, "") == ""

    private fun isSiteVisible(site: String): Boolean = site !in nexradState.render.hiddenRadarSites

    private fun hasVisibleSites(): Boolean =
        isSiteVisible(nexradState.radarSite) || neighbors.any { isSiteVisible(it.site) }

    private fun showRadarPicker() {
        val current = nexradState.radarSite
        val defaults = (listOf(current) + defaultNeighborSites().map { it.codeName }).toSet()
        val catalog = RadarSites.getSitesByDistance(userLatLon, includeTdwr = false)
        val nearbyCodes = (catalog.take(NEARBY_SELECTION_COUNT).map { it.codeName } + defaults).toSet()
        val sites = (catalog +
                (defaults + addedRadarSites).map { siteAtUserDistance(it) })
            .distinctBy { it.codeName }.sortedBy { it.distance }
        val options = sites.map { site ->
            val id = RadarSites.nexradId(site.codeName)
            RadarPickerOption(
                site.codeName,
                friendlyName(site.codeName),
                getString(R.string.simple_radar_choose_distance, id, site.distance),
                id
            )
        }
        val dialog = BottomSheetDialog(this, R.style.SimpleRadarSheet)
        val sheet = dialog.layoutInflater.inflate(R.layout.simple_radar_picker, null)
        val list = sheet.findViewById<RecyclerView>(R.id.simple_radar_picker_list)
        val search = sheet.findViewById<EditText>(R.id.simple_radar_picker_search)
        val empty = sheet.findViewById<TextView>(R.id.simple_radar_picker_empty)
        val selectNearby = sheet.findViewById<MaterialButton>(R.id.simple_radar_picker_select_nearby)
        val deselectAll = sheet.findViewById<MaterialButton>(R.id.simple_radar_picker_deselect_all)
        fun isSelected(code: String) = isSiteVisible(code) && (code in defaults || code in addedRadarSites)
        val adapter = RadarPickerAdapter()
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        fun updateOptions(resetScroll: Boolean = false) {
            val terms = search.text.toString().split(' ', ',').filter { it.isNotBlank() }
            val matches = options.filter {
                terms.all { term -> it.title.contains(term, ignoreCase = true) || it.id.contains(term, ignoreCase = true) }
            }
            adapter.submitList(matches.map { it.copy(selected = isSelected(it.code)) }) {
                if (resetScroll) list.scrollToPosition(0)
            }
            empty.isVisible = matches.isEmpty()
            setPickerButtonEnabled(selectNearby, nearbyCodes.any { !isSelected(it) })
            setPickerButtonEnabled(deselectAll, options.any { isSelected(it.code) })
        }
        adapter.onPick = { code ->
            setRadarSitesSelected(listOf(code), !isSelected(code), defaults)
            updateOptions()
        }
        search.doAfterTextChanged { updateOptions(resetScroll = true) }
        selectNearby.setOnClickListener {
            setRadarSitesSelected(nearbyCodes, true, defaults)
            updateOptions()
        }
        deselectAll.setOnClickListener {
            setRadarSitesSelected(nearbyCodes + addedRadarSites, false, defaults)
            updateOptions()
        }
        updateOptions()
        sheet.findViewById<View>(R.id.simple_radar_picker_done).setOnClickListener { dialog.dismiss() }
        dialog.setContentView(sheet)
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        )
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.show()
    }

    // Show or hide picker sites, then refresh the map once (so bulk selection doesn't reload the
    // neighbors once per site). Sites outside the default six are remembered as additions.
    private fun setRadarSitesSelected(codes: Collection<String>, selected: Boolean, defaults: Set<String>) {
        val hidden = nexradState.render.hiddenRadarSites.toMutableSet()
        if (selected) {
            hidden.removeAll(codes.toSet())
            addedRadarSites = addedRadarSites + codes.filter { it !in defaults }
        } else {
            hidden.addAll(codes)
            addedRadarSites = addedRadarSites - codes.toSet()
        }
        nexradState.render.hiddenRadarSites = hidden.toSet()
        Utility.writePref(this, PREF_HIDDEN_SITES, hidden.sorted().joinToString(","))
        Utility.writePref(this, PREF_ADDED_SITES, addedRadarSites.sorted().joinToString(","))
        // Existing layers can toggle during playback. A newly added/removed site needs
        // fresh scans and a new loop, so return to live before changing its data holders.
        val sitesChanged = selectedNeighborSites().map { it.codeName }.toSet() !=
                neighbors.map { it.site }.toSet()
        if (sitesChanged) {
            if (isLoopOpen) {
                closeLoop()
            } else {
                updateNeighbors()
                loadNeighbors()
            }
        }
        nexradState.draw()
        val state = loop
        if (isLoopOpen && state != null) {
            showFrameStatus(state, state.index)
        } else {
            updateStatus()
        }
    }

    private fun setPickerButtonEnabled(button: MaterialButton, enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1.0f else 0.38f
    }

    private data class RadarPickerOption(
        val code: String,
        val title: String,
        val detail: String,
        val id: String,
        val selected: Boolean = false
    )

    private class RadarPickerHolder(val card: MaterialCardView) : RecyclerView.ViewHolder(card)

    private inner class RadarPickerAdapter :
        ListAdapter<RadarPickerOption, RadarPickerHolder>(object : DiffUtil.ItemCallback<RadarPickerOption>() {
            override fun areItemsTheSame(old: RadarPickerOption, new: RadarPickerOption) = old.code == new.code
            override fun areContentsTheSame(old: RadarPickerOption, new: RadarPickerOption) = old == new
        }) {
        var onPick: (String) -> Unit = {}

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RadarPickerHolder {
            val card = LayoutInflater.from(parent.context)
                .inflate(R.layout.simple_radar_picker_option, parent, false) as MaterialCardView
            card.findViewById<ImageView>(R.id.simple_radar_option_icon)
                .setImageResource(R.drawable.ic_simple_radar_site_24dp)
            card.isCheckable = true
            card.checkedIcon = null
            ViewCompat.setAccessibilityDelegate(card, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = CheckBox::class.java.name
                    info.isCheckable = true
                    info.isChecked = card.isChecked
                }
            })
            return RadarPickerHolder(card)
        }

        override fun onBindViewHolder(holder: RadarPickerHolder, position: Int) {
            val option = getItem(position)
            val card = holder.card
            card.findViewById<TextView>(R.id.simple_radar_option_title).text = option.title
            card.findViewById<TextView>(R.id.simple_radar_option_detail).text = option.detail
            card.contentDescription = "${option.title}, ${option.detail}"
            updatePickerOption(card, option.selected)
            card.setOnClickListener { onPick(option.code) }
        }
    }

    private fun updatePickerOption(card: MaterialCardView, selected: Boolean) {
        card.isChecked = selected
        val iconView = card.findViewById<ImageView>(R.id.simple_radar_option_icon)
        if (selected) {
            card.setCardBackgroundColor(Color.rgb(30, 58, 51))
            card.strokeColor = PICKER_ACCENT
            card.strokeWidth = (2 * resources.displayMetrics.density).roundToInt()
            card.findViewById<View>(R.id.simple_radar_option_icon_bg).backgroundTintList =
                ColorStateList.valueOf(PICKER_ACCENT)
            iconView.imageTintList = ColorStateList.valueOf(Color.rgb(10, 22, 34))
            card.findViewById<ImageView>(R.id.simple_radar_option_check)
                .setImageResource(R.drawable.simple_radar_checkbox_on)
        } else {
            card.setCardBackgroundColor(Color.rgb(31, 41, 52))
            card.strokeColor = Color.argb(31, 255, 255, 255)
            card.strokeWidth = resources.displayMetrics.density.roundToInt()
            card.findViewById<View>(R.id.simple_radar_option_icon_bg).backgroundTintList =
                ColorStateList.valueOf(Color.rgb(42, 54, 68))
            iconView.imageTintList = ColorStateList.valueOf(Color.WHITE)
            card.findViewById<ImageView>(R.id.simple_radar_option_check)
                .setImageResource(R.drawable.simple_radar_checkbox_off)
        }
    }

    // "NE, Omaha" -> "Omaha, NE"
    private fun friendlyName(site: String): String {
        val parts = RadarSites.getName(site).split(", ", limit = 2)
        return if (parts.size == 2) "${parts[1]}, ${parts[0]}" else site
    }

    //
    // Loop
    //

    // The loop is "open" from pressing Play until Live (or a refresh, a radar change or leaving
    // the screen). While open it is playing or paused on a frame: the timeline slider picks a
    // frame (and pauses), the speed button changes how fast it plays.

    private enum class LoopMode { LIVE, LOADING, PLAYING, PAUSED }

    // An open loop: the past hour's frames, then the forecast's once it's ready.
    private class LoopState(val frames: List<LoopFrame>, val neighbors: List<Neighbor>) {
        var forecast: SimpleRadarNowcast.Forecast? = null
        var forecastDone = false

        // which file each neighbor holder has decoded, so repeated frames aren't decoded again
        val decoded = arrayOfNulls<String>(neighbors.size)

        // the frame on screen (-1 before the first)
        var index = -1

        // frames picked on the timeline; only the newest pick matters
        val scrubRequests = Channel<Int>(Channel.CONFLATED)
        val latestIndex get() = frames.lastIndex
        val count get() = frames.size + (forecast?.validTimes?.size ?: 0)

        fun timeOf(index: Int): Long =
            if (index < frames.size) frames[index].timeMillis else forecast!!.validTimes[index - frames.size]
    }

    private var loop: LoopState? = null
    private var loopScope: CoroutineScope? = null
    private var playJob: Job? = null

    // one frame is drawn at a time (playing and the slider share the radar data holders)
    private val frameLock = Mutex()

    private val isPlaying get() = playJob?.isActive == true

    private fun onPlayButton() {
        val state = loop
        when {
            !isLoopOpen -> startLoop()
            state == null -> closeLoop() // still loading: cancel
            isPlaying -> pauseLoop()
            else -> playLoop(state)
        }
    }

    private fun startLoop() {
        setLoopMode(LoopMode.LOADING)
        statusView.text = getString(R.string.simple_radar_loading_loop)
        val render = nexradState.render
        val site = nexradState.radarSite
        val loopNeighbors = neighbors
        loopJob = scope.launch {
            // the loop decodes into the same holders, so let any refresh finish first
            neighborJob?.cancelAndJoin()
            val frames = withContext(Dispatchers.IO) { downloadLoop(site, loopNeighbors) }
            if (frames.size < 2) {
                deleteFrameFiles()
                setLoopMode(LoopMode.LIVE)
                statusView.text = getString(R.string.simple_radar_loop_unavailable)
                return@launch
            }
            render.state.hideRadar = false
            val state = LoopState(frames, loopNeighbors)
            loop = state
            loopScope = this
            updateTimeline(state)
            // the forecast is worked out while the past hour plays and joins the loop when ready
            launch {
                state.forecast = makeForecast(site, loopNeighbors, frames)
                state.forecastDone = true
                updateTimeline(state)
                if (state.index == state.latestIndex) {
                    showFrameStatus(state, state.index)
                }
            }
            playLoop(state)
            // keeps the loop open until it's closed
            for (index in state.scrubRequests) {
                showFrame(state, index)
            }
        }
    }

    // Play from the frame after the one on screen (from the start after the last one).
    private fun playLoop(state: LoopState) {
        val loopScope = loopScope ?: return
        playJob?.cancel()
        setLoopMode(LoopMode.PLAYING)
        playJob = loopScope.launch {
            var index = (state.index + 1) % state.count
            while (isActive) {
                val start = SystemClock.uptimeMillis()
                showFrame(state, index)
                val elapsed = SystemClock.uptimeMillis() - start
                val frameDelay = frameDelayMillis()
                // linger on the newest scan and the last forecast so it's clear where each part ends
                val hold = if (index == state.latestIndex || index == state.count - 1) frameDelay * 2 else 0L
                delay(max(0L, frameDelay - elapsed) + hold)
                index = (index + 1) % state.count
            }
        }
    }

    private fun pauseLoop() {
        if (loop == null) {
            return
        }
        playJob?.cancel()
        playJob = null
        setLoopMode(LoopMode.PAUSED)
    }

    // A frame picked on the timeline: pause there.
    private fun scrubLoop(index: Int) {
        val state = loop ?: return
        if (isPlaying) {
            pauseLoop()
        }
        state.scrubRequests.trySend(index)
    }

    // Close the loop (if open), wait for it to finish, clean up, then run `after` (by default
    // reload the latest scans). Pass null to just update the status line.
    private fun closeLoop(after: (() -> Unit)? = { getContent() }) {
        val job = loopJob
        loopJob = null
        loop = null
        loopScope = null
        playJob = null
        // cancel right away so a reload started after this call can't be overwritten by a loop frame
        job?.cancel()
        imagery.targetTime = 0L
        setLoopMode(LoopMode.LIVE)
        scope.launch {
            job?.join()
            deleteFrameFiles()
            if (after != null) {
                after()
            } else {
                updateStatus()
            }
        }
    }

    // Draw one frame of the loop: a past scan from each radar, or a forecast.
    private suspend fun showFrame(state: LoopState, index: Int) = frameLock.withLock {
        if (index !in 0 until state.count) {
            return@withLock
        }
        // once started a frame is finished, so the map, status line and timeline always agree
        withContext(NonCancellable) {
            val render = nexradState.render
            if (index < state.frames.size) {
                val frame = state.frames[index]
                withContext(Dispatchers.IO) {
                    coroutineScope {
                        launch { decodeFrame(render, frame.main) }
                        state.neighbors.forEachIndexed { slot, neighbor ->
                            val file = frame.neighbors[slot]
                            if (file != null && file.name != state.decoded[slot]) {
                                launch {
                                    decodeFrame(neighbor.render, file)
                                    state.decoded[slot] = file.name
                                }
                            }
                        }
                    }
                }
                // a nearby radar with no scan close to this frame's time is left out of it
                render.mosaicLayers = state.neighbors.filterIndexed { slot, neighbor ->
                    frame.neighbors[slot] != null && isFromSite(neighbor.render.wxglNexradLevel3, neighbor.site)
                }.map { it.layer }
            } else {
                val forecast = state.forecast!!
                val step = index - state.frames.size
                // the holders get forecast data, so past frames have to be decoded again
                state.decoded.fill(null)
                withContext(Dispatchers.Default) {
                    coroutineScope {
                        forecast.scans.forEachIndexed { radar, scan ->
                            val values = forecast.frames[step][radar]
                            if (scan != null && values != null) {
                                val target = if (radar == 0) render else state.neighbors[radar - 1].render
                                launch { target.constructFromBins(scan, values) }
                            }
                        }
                    }
                }
                render.mosaicLayers = state.neighbors.filterIndexed { slot, _ ->
                    forecast.frames[step][slot + 1] != null
                }.map { it.layer }
            }
            // clouds as they were at this frame's time (the newest image for forecast frames)
            imagery.targetTime = state.timeOf(index)
            nexradState.draw()
            state.index = index
            // while a finger is on the timeline its dot follows the finger
            if (!timeline.isPressed) {
                timeline.setCurrent(index)
            }
            showFrameStatus(state, index)
        }
    }

    private fun decodeFrame(render: NexradRender, file: FrameFile) {
        render.data.radarBuffers.echoFilter = file.filter
        render.constructPolygons(file.name, true)
    }

    private fun updateTimeline(state: LoopState) {
        timeline.setFrames(List(state.count) { state.timeOf(it) }, state.latestIndex)
    }

    private fun showFrameStatus(state: LoopState, index: Int) {
        if (index < 0 || index >= state.count) {
            return
        }
        val time = state.timeOf(index)
        when {
            index < state.latestIndex -> showLoopStatus(
                getString(R.string.simple_radar_loop_past, formatTime(time), minutesAgo(time)),
                isForecast = false
            )

            index == state.latestIndex -> showLoopStatus(
                getString(
                    if (state.forecastDone && state.forecast == null) {
                        R.string.simple_radar_loop_no_forecast
                    } else {
                        R.string.simple_radar_loop_latest
                    },
                    formatTime(time)
                ),
                isForecast = false
            )

            else -> {
                val minutes = ((time - System.currentTimeMillis()) / 60_000.0).roundToInt()
                showLoopStatus(
                    if (minutes <= 0) {
                        getString(R.string.simple_radar_loop_forecast_now, formatTime(time))
                    } else {
                        getString(
                            R.string.simple_radar_loop_forecast,
                            formatTime(time),
                            resources.getQuantityString(R.plurals.simple_radar_minutes, minutes, minutes)
                        )
                    },
                    isForecast = true
                )
            }
        }
    }

    // Forecast frames for the main radar and the nearby ones, from the loop's files.
    // Null if there's nothing to forecast or it failed.
    private suspend fun makeForecast(
        site: String,
        loopNeighbors: List<Neighbor>,
        frames: List<LoopFrame>
    ): SimpleRadarNowcast.Forecast? = try {
        fun radarFiles(site: String, files: List<FrameFile>) = SimpleRadarNowcast.RadarFiles(
            RadarSites.getLatLon(site),
            files.map { it.name },
            files.mapNotNull { file -> file.filter?.let { file.name to it } }.toMap()
        )
        val radars = listOf(radarFiles(site, frames.map { it.main })) +
                loopNeighbors.mapIndexed { slot, neighbor ->
                    radarFiles(neighbor.site, frames.mapNotNull { it.neighbors[slot] })
                }
        SimpleRadarNowcast.forecast(applicationContext, radars, System.currentTimeMillis())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        UtilityLog.handleException(e)
        null
    } catch (e: OutOfMemoryError) {
        UtilityLog.handleException(e)
        null
    }

    private fun showLoopStatus(text: String, isForecast: Boolean) {
        statusView.text = if (hasVisibleSites()) text else getString(R.string.simple_radar_none_selected)
        statusView.setTextColor(
            if (isForecast) SimpleRadarTimelineView.FORECAST_COLOR else Color.argb(242, 255, 255, 255)
        )
    }

    private fun minutesAgo(millis: Long): String {
        val minutes = ((System.currentTimeMillis() - millis) / 60_000).toInt()
        return when {
            minutes < 1 -> getString(R.string.simple_radar_just_now)
            minutes >= 60 -> getString(R.string.simple_radar_over_an_hour)
            else -> resources.getQuantityString(R.plurals.simple_radar_minutes_ago, minutes, minutes)
        }
    }

    //
    // Speed
    //

    // the app's animation speed setting, sped up or slowed down by the speed button
    private fun frameDelayMillis(): Long = (UtilityImg.animInterval(this) / SPEEDS[speedIndex]).toLong()

    private fun changeSpeed() {
        speedIndex = (speedIndex + 1) % SPEEDS.size
        Utility.writePrefInt(this, PREF_SPEED, speedIndex)
        updateSpeedButton()
    }

    private fun updateSpeedButton() {
        val label = getString(SPEED_LABELS[speedIndex])
        speedButton.text = label
        speedButton.contentDescription = getString(R.string.simple_radar_speed_description, label)
    }

    // List the main radar's frames from the last hour, match each nearby radar's frames to them
    // by time, and download everything (per radar, one download stream for the scans and, with
    // hideClutter, one for their classifications).
    private suspend fun downloadLoop(site: String, loopNeighbors: List<Neighbor>): List<LoopFrame> =
        coroutineScope {
            val withFilters = hideClutter
            val now = System.currentTimeMillis()
            val mainFrames = SimpleRadarFrames.thin(
                SimpleRadarFrames.list(site, PRODUCT, now - LOOP_MS),
                MAX_FRAMES
            )
            if (mainFrames.size < 2) {
                return@coroutineScope listOf()
            }
            val since = mainFrames.first().timeMillis - FRAME_MATCH_MS
            val matches = loopNeighbors.map { neighbor ->
                async {
                    val available = SimpleRadarFrames.list(neighbor.site, PRODUCT, since)
                    mainFrames.map { SimpleRadarFrames.closest(available, it.timeMillis, FRAME_MATCH_MS) }
                }
            }.awaitAll()
            val mainFiles = async { downloadFrames(site, mainFrames, since, "simple_radar_main_", withFilters) }
            val neighborFiles = loopNeighbors.mapIndexed { slot, neighbor ->
                async { downloadFrames(neighbor.site, matches[slot], since, "simple_radar_${slot}_", withFilters) }
            }
            val main = mainFiles.await()
            val nearby = neighborFiles.awaitAll()
            val allFiles = (main + nearby.flatten()).mapNotNull { it?.name }.distinct()
            withContext(Dispatchers.Main) { frameFiles = allFiles }
            mainFrames.indices.mapNotNull { index ->
                main[index]?.let { mainFile ->
                    val scanTime = SimpleRadarNowcast.readHeader(this@SimpleRadarActivity, mainFile.name)?.timeMillis
                    LoopFrame(scanTime ?: mainFrames[index].timeMillis, mainFile, nearby.map { it[index] })
                }
            }
        }

    // Download one radar's loop frames (null: no frame at that time) and, withFilters, the
    // classification of each to filter it with. Frames repeated in the list are downloaded once.
    private suspend fun downloadFrames(
        site: String,
        frames: List<SimpleRadarFrames.Frame?>,
        sinceMillis: Long,
        prefix: String,
        withFilters: Boolean
    ): List<FrameFile?> = coroutineScope {
        val unique = frames.filterNotNull().distinctBy { it.name }
        val filters = if (!withFilters) null else async {
            val classified = SimpleRadarFrames.list(site, SimpleRadarEchoFilter.PRODUCT, sinceMillis)
            unique.associate { frame ->
                frame.name to SimpleRadarFrames.closest(classified, frame.timeMillis, CLASSIFICATION_MATCH_MS)
                    ?.let { downloadFilter(site, it, prefix + frame.name + "_hca") }
            }
        }
        val names = unique.associate { frame ->
            val name = prefix + frame.name
            frame.name to name.takeIf { SimpleRadarFrames.download(this@SimpleRadarActivity, site, PRODUCT, frame, it) }
        }
        val found = filters?.await().orEmpty()
        val files = unique.associate { frame ->
            frame.name to names[frame.name]?.let { name ->
                val header = SimpleRadarNowcast.readHeader(this@SimpleRadarActivity, name)
                FrameFile(name, found[frame.name]?.takeIf { header != null && it.matches(header) })
            }
        }
        frames.map { frame -> frame?.let { files[it.name] } }
    }

    private fun downloadFilter(site: String, frame: SimpleRadarFrames.Frame, target: String): SimpleRadarEchoFilter? =
        try {
            if (SimpleRadarFrames.download(this, site, SimpleRadarEchoFilter.PRODUCT, frame, target)) {
                SimpleRadarEchoFilter.read(this, target)
            } else {
                null
            }
        } finally {
            deleteFile(target)
        }

    private fun deleteFrameFiles() {
        frameFiles.forEach { deleteFile(it) }
        frameFiles = listOf()
    }

    private fun setLoopMode(mode: LoopMode) {
        val (text, icon) = when (mode) {
            LoopMode.LIVE -> R.string.simple_radar_play to R.drawable.ic_play_arrow_24dp_white
            LoopMode.LOADING -> R.string.simple_radar_stop to R.drawable.ic_stop_24dp_white
            LoopMode.PLAYING -> R.string.simple_radar_pause to R.drawable.ic_pause_24dp_white
            LoopMode.PAUSED -> R.string.simple_radar_resume to R.drawable.ic_play_arrow_24dp_white
        }
        playButton.text = getString(text)
        playButton.setIconResource(icon)
        val open = mode == LoopMode.PLAYING || mode == LoopMode.PAUSED
        // the timeline row holds the Live button
        timelineRow.visibility = if (open) View.VISIBLE else View.GONE
        speedButton.visibility = if (open) View.VISIBLE else View.GONE
    }

    //
    // Labels
    //

    private fun updateTitle() {
        title = friendlyName(nexradState.radarSite)
        toolbar.subtitle = getString(R.string.simple_radar_subtitle)
    }

    private fun updateStatus() {
        if (isLoopOpen) {
            return
        }
        if (!hasVisibleSites()) {
            statusView.text = getString(R.string.simple_radar_none_selected)
            statusView.setTextColor(Color.argb(242, 255, 255, 255))
            return
        }
        if (loadFailed) {
            statusView.text =
                getString(R.string.simple_radar_unavailable, friendlyName(nexradState.radarSite))
            statusView.setTextColor(Color.rgb(255, 183, 77))
            return
        }
        // nearby radars can arrive before the main one; that isn't a failure
        if (latestScanMillis == 0L) {
            statusView.text = getString(R.string.simple_radar_loading)
            statusView.setTextColor(Color.argb(242, 255, 255, 255))
            return
        }
        val minutes = ((System.currentTimeMillis() - latestScanMillis) / 60000).toInt()
        val ago = when {
            minutes < 1 -> getString(R.string.simple_radar_just_now)
            minutes >= 60 -> getString(R.string.simple_radar_over_an_hour)
            else -> resources.getQuantityString(R.plurals.simple_radar_minutes_ago, minutes, minutes)
        }
        val isOld = minutes >= OLD_SCAN_MINUTES
        var text = getString(
            if (isOld) R.string.simple_radar_updated_old else R.string.simple_radar_updated,
            formatTime(latestScanMillis),
            ago
        )
        val render = nexradState.render
        val radarCount = (if (render.isRadarVisible) 1 else 0) + render.visibleMosaicLayers.size
        text += " · " + resources.getQuantityString(R.plurals.simple_radar_count, radarCount, radarCount)
        statusView.text = text
        statusView.setTextColor(if (isOld) Color.rgb(255, 183, 77) else Color.argb(242, 255, 255, 255))
    }

    // uses the phone's 12/24 hour setting
    private fun formatTime(millis: Long): String =
        if (millis == 0L) "" else DateFormat.getTimeFormat(this).format(Date(millis))

    private val refreshRunnable = object : Runnable {
        override fun run() {
            if (!isLoopOpen) {
                getContent()
            }
            handler.postDelayed(this, REFRESH_INTERVAL_MS)
        }
    }

    private val clockRunnable = object : Runnable {
        override fun run() {
            updateStatus()
            handler.postDelayed(this, CLOCK_INTERVAL_MS)
        }
    }

    //
    // Warnings
    //

    // Warning outlines are off by default in the full app. Turn on the ones that matter here once,
    // the first time this screen opens (the full app's radar settings can still change them).
    private fun turnOnWarningsOnce() {
        if (Utility.readPref(this, PREF_INITIALIZED, "false").startsWith("t")) {
            return
        }
        Utility.writePref(this, "COD_WARNINGS_DEFAULT", "true")
        PolygonWarning.byType[PolygonWarningType.SnowSquallWarning]?.let {
            Utility.writePref(this, it.prefTokenEnabled, "true")
        }
        RadarPreferences.warnings = true
        PolygonWarning.load(this)
        Utility.writePref(this, PREF_INITIALIZED, "true")
    }

    private class BannerInfo(val event: String, val url: String, val until: String, val color: Int)

    // Called each time a warning type or the area alerts finish downloading.
    private fun updateWarningBanner() {
        val latLon = userLatLon
        warningJob?.cancel()
        warningJob = scope.launch {
            val found = withContext(Dispatchers.Default) { bannerFor(latLon) }
            if (found == null) {
                warningBanner.visibility = View.GONE
                warningUrl = ""
            } else {
                warningUrl = found.url
                warningTitle.text = getString(R.string.simple_radar_warning_here, found.event)
                warningDetail.text = if (found.until != "") {
                    getString(R.string.simple_radar_warning_until, found.until)
                } else {
                    getString(R.string.simple_radar_warning_tap)
                }
                warningBanner.backgroundTintList = ColorStateList.valueOf(found.color)
                warningBanner.visibility = View.VISIBLE
            }
        }
    }

    // Storm-based warnings first (they are the most urgent), then watches / zone-based warnings.
    private fun bannerFor(latLon: LatLon): BannerInfo? {
        warningsAt(latLon, bannerWarnings).firstOrNull()?.let { (polygonWarning, warning) ->
            return BannerInfo(
                warning.event,
                warning.url,
                formatExpires(warning.expires),
                bannerColors[polygonWarning.type] ?: Color.rgb(198, 40, 40)
            )
        }
        areaAlerts.alertAt(latLon)?.let {
            return BannerInfo(it.kind.event, it.url, formatUntil(it.endsMillis), it.kind.bannerColor)
        }
        return null
    }

    // "6:00 AM" today, "tomorrow 6:00 AM", otherwise "Tue 6:00 AM"
    private fun formatUntil(millis: Long): String {
        if (millis == 0L) {
            return ""
        }
        val time = formatTime(millis)
        val zone = ZoneId.systemDefault()
        val day = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        return when (day) {
            today -> time
            today.plusDays(1) -> getString(R.string.simple_radar_tomorrow, time)
            else -> DateTimeFormatter.ofPattern("EEE", Locale.getDefault()).format(day) + " " + time
        }
    }

    //
    // Watches and zone-based warnings, shaded by county / zone
    //

    private fun loadAreaAlerts() {
        val site = nexradState.radarSite
        val states = nearbyStates()
        val lineWidth = 1.5f * resources.displayMetrics.density
        alertJob?.cancel()
        alertJob = scope.launch {
            withContext(Dispatchers.IO) { areaAlerts.refresh(states) }
            if (areaAlerts.version != overlayVersion || overlaySite != site) {
                val version = areaAlerts.version
                val overlay = withContext(Dispatchers.Default) {
                    areaAlerts.buildOverlay(
                        ProjectionNumbers(site, ProjectionType.WX_OGL),
                        RadarPreferences.nexradBackgroundColor,
                        lineWidth
                    )
                }
                if (site == nexradState.radarSite) {
                    nexradState.render.areaOverlay = overlay
                    overlaySite = site
                    overlayVersion = version
                    nexradState.draw()
                }
            }
            updateAlertKey()
            updateWarningBanner()
        }
    }

    // states (2-letter codes) with a radar within reach of the map around the user
    private fun nearbyStates(): Set<String> =
        RadarSites.getNearest(userLatLon, 30, includeTdwr = false)
            .filter { it.distance <= ALERT_RANGE_MILES }
            .map { RadarSites.getName(it.codeName).substringBefore(",").trim() }
            .filter { it.length == 2 }
            .toSet()

    // "■ Winter Storm Warning   ■ Tornado Watch", each square in the map color
    private fun updateAlertKey() {
        val kinds = areaAlerts.activeKinds
        if (kinds.isEmpty()) {
            alertKey.visibility = View.GONE
            return
        }
        val text = SpannableStringBuilder()
        kinds.forEachIndexed { index, kind ->
            if (index > 0) {
                text.append("    ")
            }
            val start = text.length
            text.append("■")
            text.setSpan(ForegroundColorSpan(kind.color), start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.append(" ").append(kind.event.replace(" ", " "))
        }
        alertKey.text = text
        alertKey.visibility = View.VISIBLE
    }

    // Current storm-based warnings of the given types (those turned on) that cover latLon.
    private fun warningsAt(
        latLon: LatLon,
        types: Collection<PolygonWarningType>
    ): List<Pair<PolygonWarning, ObjectWarning>> =
        types.mapNotNull { PolygonWarning.byType[it] }.filter { it.isEnabled }.flatMap { polygonWarning ->
            ObjectWarning.parseJson(polygonWarning.getData()).filter {
                val polygon = it.getPolygonAsLatLons(1)
                it.isCurrent && polygon.isNotEmpty() && ExternalPolygon.polygonContainsPoint(latLon, polygon)
            }.map { Pair(polygonWarning, it) }
        }

    // ObjectWarning trims "2026-11-14T17:59:00-06:00" to "2026-11-14 17:59", the local time where
    // the warning is (which is where the user is). Offsets it doesn't trim (e.g. -10:00) stay intact.
    private fun formatExpires(expires: String): String {
        val millis = try {
            OffsetDateTime.parse(expires.replace(" ", "T")).toInstant().toEpochMilli()
        } catch (e: Exception) {
            try {
                LocalDateTime.parse(expires.take(16), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            } catch (e: Exception) {
                return ""
            }
        }
        return formatUntil(millis)
    }

    //
    // Tap a warning outline or a shaded county to read the alert
    //

    private class AlertInfo(
        val event: String,
        val color: Int,
        val until: String,
        val url: String,
        val text: SimpleRadarAlerts.AlertText?
    )

    private fun onMapTap(latLon: LatLon) {
        // the touch that ended in this tap was counted as moving the map
        userMovedMap = userMovedMapBeforeTouch
        alertTapJob?.cancel()
        alertTapJob = scope.launch {
            val found = withContext(Dispatchers.Default) { alertsAt(latLon) }
            if (found.isNotEmpty() && !isFinishing && !isDestroyed) {
                showAlertSheet(found)
            }
        }
    }

    // Everything in effect at latLon: storm-based warnings (the most urgent, and the ones on the
    // banner first), then watches / zone-based warnings.
    private fun alertsAt(latLon: LatLon): List<AlertInfo> {
        val types = (bannerWarnings + PolygonWarning.byType.keys).distinct()
        return warningsAt(latLon, types).map { (polygonWarning, warning) ->
            AlertInfo(
                warning.event,
                polygonWarning.color,
                formatExpires(warning.expires),
                warning.url,
                SimpleRadarAlerts.AlertText.find(polygonWarning.getData(), warning.url)
            )
        } + areaAlerts.alertsAt(latLon).map {
            AlertInfo(it.kind.event, it.kind.color, formatUntil(it.endsMillis), it.url, it.text)
        }
    }

    private fun showAlertSheet(alerts: List<AlertInfo>) {
        val dialog = BottomSheetDialog(this, R.style.SimpleRadarSheet)
        val sheet = layoutInflater.inflate(R.layout.simple_radar_alert_sheet, null)
        val list = sheet.findViewById<LinearLayout>(R.id.simple_radar_alert_list)
        alerts.forEachIndexed { index, alert -> addAlertItem(list, alert, isFirst = index == 0) }
        sheet.findViewById<View>(R.id.simple_radar_alert_close).setOnClickListener { dialog.dismiss() }
        dialog.setContentView(sheet)
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.show()
    }

    private fun addAlertItem(list: LinearLayout, alert: AlertInfo, isFirst: Boolean) {
        val item = layoutInflater.inflate(R.layout.simple_radar_alert_item, list, false)
        fun setText(id: Int, text: String) {
            val view = item.findViewById<TextView>(id)
            view.text = text
            view.visibility = if (text == "") View.GONE else View.VISIBLE
        }
        item.findViewById<View>(R.id.simple_radar_alert_divider).visibility = if (isFirst) View.GONE else View.VISIBLE
        // "■ Winter Storm Warning", the square in the map color like the key
        val title = SpannableStringBuilder("■ ").append(alert.event)
        title.setSpan(ForegroundColorSpan(alert.color), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        item.findViewById<TextView>(R.id.simple_radar_alert_title).text = title
        val until = if (alert.until == "") "" else getString(R.string.simple_radar_alert_until, alert.until)
        val text = alert.text
        setText(
            R.id.simple_radar_alert_meta,
            listOf(until, text?.sender ?: "").filter { it != "" }.joinToString(" · ")
        )
        setText(R.id.simple_radar_alert_area, text?.area ?: "")
        setText(R.id.simple_radar_alert_headline, text?.headline ?: "")
        setText(
            R.id.simple_radar_alert_description,
            text?.description?.ifEmpty { null } ?: getString(R.string.simple_radar_alert_no_text)
        )
        setText(R.id.simple_radar_alert_instruction, text?.instruction ?: "")
        item.findViewById<View>(R.id.simple_radar_alert_instruction_label).visibility =
            if (text?.instruction.isNullOrEmpty()) View.GONE else View.VISIBLE
        item.findViewById<View>(R.id.simple_radar_alert_full).setOnClickListener {
            Route.hazard(this, alert.url)
        }
        list.addView(item)
    }

    // Long press on a warning outline or a shaded county opens that alert's full page, like the
    // full radar's long-press menu. Every other touch counts as the user moving the map (a plain
    // tap is un-counted in onMapTap).
    private val changeListener = object : NexradRenderSurfaceView.OnProgressChangeListener {
        override fun onProgressChanged(progress: Int, idx: Int, idxInt: Int) {
            if (progress == 50000) {
                userMovedMapBeforeTouch = userMovedMap
                userMovedMap = true
            } else {
                val latLon = nexradState.surface.latLon
                val url = Warnings.show(latLon).ifEmpty { areaAlerts.alertAt(latLon)?.url ?: "" }
                if (url != "") {
                    Route.hazard(this@SimpleRadarActivity, url)
                }
            }
        }
    }

    //
    // Location
    //

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun lastKnownLatLon(): LatLon {
        val gps = UtilityLocation.getGps(this)
        return if (gps[0] != 0.0 || gps[1] != 0.0) {
            LatLon(gps[0], gps[1])
        } else {
            joshuatee.wx.settings.Location.latLon
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestFreshLocation() {
        if (!hasLocationPermission()) {
            return
        }
        val locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        val enabled = locationManager.getProviders(true)
        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { it in enabled } ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            locationManager.getCurrentLocation(provider, null, mainExecutor) { location ->
                location?.let { onNewLocation(it.latitude, it.longitude) }
            }
        } else {
            @Suppress("DEPRECATION")
            locationManager.requestSingleUpdate(
                provider,
                LocationListener { onNewLocation(it.latitude, it.longitude) },
                Looper.getMainLooper()
            )
        }
    }

    private fun onNewLocation(lat: Double, lon: Double) {
        if (isDestroyed) {
            return
        }
        userLatLon = LatLon(lat, lon)
        val site = if (isAutomaticSite) RadarSites.getNearestCode(userLatLon) else nexradState.radarSite
        if (site != nexradState.radarSite) {
            changeRadarSite(site)
        } else {
            nexradState.render.construct.locationDot(lat, lon, false)
            if (!userMovedMap) {
                centerOnUser()
            }
            nexradState.draw()
            if (!isLoopOpen && updateNeighbors()) {
                loadNeighbors()
            }
            // also refreshes the banner
            loadAreaAlerts()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        if (requestCode != LOCATION_REQUEST_CODE) {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults)
            return
        }
        if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
            requestFreshLocation()
        } else {
            Toast.makeText(this, R.string.simple_radar_location_needed, Toast.LENGTH_LONG).show()
        }
    }
}
