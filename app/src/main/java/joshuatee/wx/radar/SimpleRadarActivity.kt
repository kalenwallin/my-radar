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
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.Toolbar
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import joshuatee.wx.R
import joshuatee.wx.WX
import joshuatee.wx.external.ExternalPolygon
import joshuatee.wx.objects.FutureVoid
import joshuatee.wx.objects.LatLon
import joshuatee.wx.objects.ObjectWarning
import joshuatee.wx.objects.PolygonWarning
import joshuatee.wx.objects.PolygonWarningType
import joshuatee.wx.objects.Route
import joshuatee.wx.settings.RadarPreferences
import joshuatee.wx.settings.UtilityLocation
import joshuatee.wx.ui.ObjectDialogue
import joshuatee.wx.util.Utility
import joshuatee.wx.util.UtilityImg
import joshuatee.wx.objects.ProjectionType
import joshuatee.wx.util.ProjectionNumbers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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

class SimpleRadarActivity : VideoRecordActivity() {

    //
    // A streamlined radar screen and the app's start screen. It shows base reflectivity
    // from the radar nearest to the device (unless the user picks one) with the other
    // radars around the user drawn underneath it, the device location, warning outlines,
    // a plain color key, a "play last hour" loop and a banner when a warning covers the
    // user's location. Everything else lives in the full app (WX).
    //
    // The drawing reuses the regular radar stack (NexradStatePane / NexradRender);
    // its prefs are kept separate so it never changes the full radar's site or view.
    //

    companion object {
        // "" means "use the radar nearest to the device"
        private const val PREF_SITE = "SIMPLE_RADAR_SITE"
        private const val PREF_INITIALIZED = "SIMPLE_RADAR_INITIALIZED"
        private const val PRODUCT = "N0Q"

        // nearby radars drawn under the main one
        private const val MAX_NEIGHBORS = 5
        private const val NEIGHBOR_RANGE_MILES = 250

        // watches / zone warnings are loaded for states with a radar this close to the user
        private const val ALERT_RANGE_MILES = 400

        // loop: frames from the main radar over the last hour, each paired with the
        // closest-in-time frame from every nearby radar
        private const val LOOP_MS = 60 * 60 * 1000L
        private const val MAX_FRAMES = 12
        private const val FRAME_MATCH_MS = 8 * 60 * 1000L

        private const val REFRESH_INTERVAL_MS = 2 * 60 * 1000L
        private const val CLOCK_INTERVAL_MS = 30 * 1000L
        private const val OLD_SCAN_MINUTES = 15
        private const val LOCATION_REQUEST_CODE = 2
        private const val PICKER_SITE_COUNT = 8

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
    private lateinit var playButton: MaterialButton
    private lateinit var warningBanner: LinearLayout
    private lateinit var warningTitle: TextView
    private lateinit var warningDetail: TextView
    private lateinit var alertKey: TextView
    private lateinit var areaAlerts: SimpleRadarAlerts
    private var alertJob: Job? = null
    private var overlaySite = ""
    private var overlayVersion = -1

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private var animationJob: Job? = null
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

    // data holders reused by slot; each has its own file name so downloads don't collide
    private val neighborRenders = mutableListOf<NexradRender>()

    private class LoopFrame(val mainFile: String, val neighborFiles: List<String?>)

    // where the user is: GPS when allowed, otherwise the location saved in the full app's settings (west longitudes negative)
    private lateinit var userLatLon: LatLon
    private var userMovedMap = false
    private var latestScanMillis = 0L
    private var loadFailed = false
    private var warningUrl = ""

    private val isAnimating get() = animationJob?.isActive == true

    @SuppressLint("MissingSuperCall")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState, R.layout.activity_simple_radar, null, bottomToolbar = false)
        supportActionBar?.setDisplayHomeAsUpEnabled(false)
        toolbar.elevation = 0.0f
        toolbar.overflowIcon?.setTint(Color.WHITE)
        toolbar.setOnClickListener { showRadarPicker() }
        statusView = findViewById(R.id.simple_radar_status)
        playButton = findViewById(R.id.simple_radar_play)
        warningBanner = findViewById(R.id.simple_radar_warning)
        warningTitle = findViewById(R.id.simple_radar_warning_title)
        warningDetail = findViewById(R.id.simple_radar_warning_detail)
        alertKey = findViewById(R.id.simple_radar_alert_key)
        areaAlerts = SimpleRadarAlerts(applicationContext)
        playButton.setOnClickListener { toggleAnimation() }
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
        NexradDraw.initGlView(0, nexradState, this, changeListener)
        with(nexradState.surface) {
            // the surface view hides "its" toolbars while panning; give it a spare one
            // so the title and menu stay put
            toolbar = Toolbar(this@SimpleRadarActivity)
            toolbarBottom = Toolbar(this@SimpleRadarActivity)
            simpleGestures = true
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

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.simple_radar, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_simple_radar_refresh -> stopAnimation()

            R.id.action_simple_radar_choose -> showRadarPicker()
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
        stopAnimation(after = null)
        nexradState.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        deleteFrameFiles()
        super.onDestroy()
    }

    //
    // Radar
    //

    private fun getContent(centerAfter: Boolean = false) {
        if (isAnimating) {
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
        FutureVoid({
            render.constructPolygons("", true)
            render.construct.locationDot(latLon.lat, latLon.lon, false)
        }) {
            if (!isDestroyed && !isAnimating) {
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

    // Pick the radars around the user (other than the main one). Returns true if the set changed.
    private fun updateNeighbors(): Boolean {
        val main = nexradState.radarSite
        val sites = RadarSites.getNearest(userLatLon, MAX_NEIGHBORS + 1, includeTdwr = false)
            .filter { it.codeName != main && it.distance <= NEIGHBOR_RANGE_MILES }
            .take(MAX_NEIGHBORS)
            .sortedByDescending { it.distance }
            .map { it.codeName }
        if (main == neighborsMainSite && sites == neighbors.map { it.site }) {
            return false
        }
        // stop drawing the old layers before their holders get new data
        nexradState.render.mosaicLayers = listOf()
        if (main != neighborsMainSite) {
            // alert shapes are projected for the main radar; rebuilt by loadAreaAlerts
            nexradState.render.areaOverlay = null
            overlaySite = ""
        }
        val projection = ProjectionNumbers(main, ProjectionType.WX_OGL)
        val mainLatitude = RadarSites.getLatLon(main).lat
        neighbors = sites.mapIndexed { slot, site ->
            val render = neighborRender(slot)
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

    private fun neighborRender(slot: Int): NexradRender {
        while (neighborRenders.size <= slot) {
            val name = "simple" + neighborRenders.size
            neighborRenders.add(NexradRender(this, 0).also {
                it.state.indexString = name
                it.state.timeStampId = name
            })
        }
        return neighborRenders[slot]
    }

    // Download and decode the latest scan from each nearby radar, then draw the ones that worked.
    private fun loadNeighbors() {
        val current = neighbors
        neighborJob?.cancel()
        neighborJob = scope.launch {
            val loaded = current.map { neighbor ->
                async(Dispatchers.IO) {
                    neighbor.render.constructPolygons("", true)
                    neighbor.takeIf { isFromSite(it.render.wxglNexradLevel3, it.site) }
                }
            }.awaitAll().filterNotNull()
            if (!isAnimating && neighbors === current) {
                nexradState.render.mosaicLayers = loaded.map { it.layer }
                nexradState.draw()
                updateStatus()
            }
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
        stopAnimation { getContent(centerAfter = true) }
    }

    private fun pickRadarSite(): String {
        val saved = Utility.readPref(this, PREF_SITE, "")
        return saved.ifEmpty { RadarSites.getNearestCode(userLatLon) }
    }

    private val isAutomaticSite get() = Utility.readPref(this, PREF_SITE, "") == ""

    private fun showRadarPicker() {
        val sites = RadarSites.getNearest(userLatLon, PICKER_SITE_COUNT, includeTdwr = false)
        val labels = listOf(getString(R.string.simple_radar_choose_auto)) + sites.map {
            getString(
                R.string.simple_radar_choose_site,
                friendlyName(it.codeName),
                it.distance
            )
        }
        ObjectDialogue(this, labels, getString(R.string.simple_radar_choose_title)) { dialog, index ->
            if (index == 0) {
                Utility.writePref(this, PREF_SITE, "")
                changeRadarSite(RadarSites.getNearestCode(userLatLon))
            } else {
                val site = sites[index - 1].codeName
                Utility.writePref(this, PREF_SITE, site)
                changeRadarSite(site)
            }
            dialog.dismiss()
        }.show()
    }

    // "NE, Omaha" -> "Omaha, NE"
    private fun friendlyName(site: String): String {
        val parts = RadarSites.getName(site).split(", ", limit = 2)
        return if (parts.size == 2) "${parts[1]}, ${parts[0]}" else site
    }

    //
    // Loop
    //

    private fun toggleAnimation() {
        if (isAnimating) {
            stopAnimation()
        } else {
            startAnimation()
        }
    }

    private fun startAnimation() {
        setPlayButton(playing = true)
        statusView.text = getString(R.string.simple_radar_loading_loop)
        val render = nexradState.render
        val site = nexradState.radarSite
        val loopNeighbors = neighbors
        val frameDelay = UtilityImg.animInterval(this).toLong()
        animationJob = scope.launch {
            // the loop decodes into the same holders, so let any refresh finish first
            neighborJob?.cancelAndJoin()
            val frames = withContext(Dispatchers.IO) { downloadLoop(site, loopNeighbors) }
            if (frames.size < 2) {
                setPlayButton(playing = false)
                statusView.text = getString(R.string.simple_radar_loop_unavailable)
                return@launch
            }
            render.state.hideRadar = false
            // which file each neighbor holder has decoded, so repeated frames aren't decoded again
            val decoded = arrayOfNulls<String>(loopNeighbors.size)
            while (isActive) {
                for ((index, frame) in frames.withIndex()) {
                    val start = SystemClock.uptimeMillis()
                    withContext(Dispatchers.IO) {
                        coroutineScope {
                            launch { render.constructPolygons(frame.mainFile, true) }
                            loopNeighbors.forEachIndexed { slot, neighbor ->
                                val file = frame.neighborFiles[slot]
                                if (file != null && file != decoded[slot]) {
                                    launch {
                                        neighbor.render.constructPolygons(file, true)
                                        decoded[slot] = file
                                    }
                                }
                            }
                        }
                    }
                    // a nearby radar with no scan close to this frame's time is left out of it
                    render.mosaicLayers = loopNeighbors.filterIndexed { slot, neighbor ->
                        frame.neighborFiles[slot] != null && isFromSite(neighbor.render.wxglNexradLevel3, neighbor.site)
                    }.map { it.layer }
                    nexradState.draw()
                    statusView.text = getString(
                        R.string.simple_radar_loop_frame,
                        formatTime(render.wxglNexradLevel3.scanTimeMillis),
                        index + 1,
                        frames.size
                    )
                    val elapsed = SystemClock.uptimeMillis() - start
                    // linger on the newest frame so it's clear where the loop ends
                    val hold = if (index == frames.lastIndex) frameDelay * 2 else 0L
                    delay(max(0L, frameDelay - elapsed) + hold)
                }
            }
        }
    }

    // Stop the loop (if one is playing), wait for it to finish, clean up, then run `after`
    // (by default reload the latest scans). Pass null to just update the status line.
    private fun stopAnimation(after: (() -> Unit)? = { getContent() }) {
        val job = animationJob
        animationJob = null
        // cancel right away so a reload started after this call can't be overwritten by a loop frame
        job?.cancel()
        setPlayButton(playing = false)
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

    // List the main radar's frames from the last hour, match each nearby radar's frames to them
    // by time, and download everything (one download stream per radar).
    private suspend fun downloadLoop(site: String, loopNeighbors: List<Neighbor>): List<LoopFrame> =
        coroutineScope {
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
            val mainFiles = async {
                mainFrames.map { frame ->
                    val name = "simple_radar_main_" + frame.name
                    name.takeIf { SimpleRadarFrames.download(this@SimpleRadarActivity, site, PRODUCT, frame, it) }
                }
            }
            val neighborFiles = loopNeighbors.mapIndexed { slot, neighbor ->
                async {
                    // several main frames can share one neighbor frame; download it once
                    val saved = mutableMapOf<String, String?>()
                    matches[slot].map { frame ->
                        frame?.let {
                            saved.getOrPut(it.name) {
                                val name = "simple_radar_${slot}_" + it.name
                                name.takeIf { n -> SimpleRadarFrames.download(this@SimpleRadarActivity, neighbor.site, PRODUCT, it, n) }
                            }
                        }
                    }
                }
            }
            val main = mainFiles.await()
            val nearby = neighborFiles.awaitAll()
            val allFiles = (main + nearby.flatten()).filterNotNull().distinct()
            withContext(Dispatchers.Main) { frameFiles = allFiles }
            mainFrames.indices.mapNotNull { index ->
                main[index]?.let { mainFile -> LoopFrame(mainFile, nearby.map { it[index] }) }
            }
        }

    private fun deleteFrameFiles() {
        frameFiles.forEach { deleteFile(it) }
        frameFiles = listOf()
    }

    private fun setPlayButton(playing: Boolean) {
        if (playing) {
            playButton.text = getString(R.string.simple_radar_stop)
            playButton.setIconResource(R.drawable.ic_stop_24dp_white)
        } else {
            playButton.text = getString(R.string.simple_radar_play)
            playButton.setIconResource(R.drawable.ic_play_arrow_24dp_white)
        }
    }

    //
    // Labels
    //

    private fun updateTitle() {
        title = friendlyName(nexradState.radarSite)
        toolbar.subtitle = if (isAutomaticSite) {
            getString(R.string.simple_radar_subtitle_nearest)
        } else {
            getString(R.string.simple_radar_subtitle_picked)
        }
    }

    private fun updateStatus() {
        if (isAnimating) {
            return
        }
        if (loadFailed || latestScanMillis == 0L) {
            statusView.text =
                getString(R.string.simple_radar_unavailable, friendlyName(nexradState.radarSite))
            statusView.setTextColor(Color.rgb(255, 183, 77))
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
        val radarCount = 1 + nexradState.render.mosaicLayers.size
        if (radarCount > 1) {
            text += " · " + resources.getQuantityString(R.plurals.simple_radar_count, radarCount, radarCount)
        }
        statusView.text = text
        statusView.setTextColor(if (isOld) Color.rgb(255, 183, 77) else Color.argb(242, 255, 255, 255))
    }

    // uses the phone's 12/24 hour setting
    private fun formatTime(millis: Long): String =
        if (millis == 0L) "" else DateFormat.getTimeFormat(this).format(Date(millis))

    private val refreshRunnable = object : Runnable {
        override fun run() {
            if (!isAnimating) {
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
        findWarningAt(latLon)?.let { (type, warning) ->
            return BannerInfo(
                warning.event,
                warning.url,
                formatExpires(warning.expires),
                bannerColors[type] ?: Color.rgb(198, 40, 40)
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

    private fun findWarningAt(latLon: LatLon): Pair<PolygonWarningType, ObjectWarning>? {
        for (type in bannerWarnings) {
            val polygonWarning = PolygonWarning.byType[type] ?: continue
            if (!polygonWarning.isEnabled) {
                continue
            }
            val match = ObjectWarning.parseJson(polygonWarning.getData()).firstOrNull {
                val polygon = it.getPolygonAsLatLons(1)
                it.isCurrent && polygon.isNotEmpty() && ExternalPolygon.polygonContainsPoint(latLon, polygon)
            }
            if (match != null) {
                return Pair(type, match)
            }
        }
        return null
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

    // Long press on a warning outline or a shaded county opens that alert, like the full radar's
    // long-press menu. Every other touch counts as the user moving the map.
    private val changeListener = object : NexradRenderSurfaceView.OnProgressChangeListener {
        override fun onProgressChanged(progress: Int, idx: Int, idxInt: Int) {
            if (progress == 50000) {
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
            if (!isAnimating && updateNeighbors()) {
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
