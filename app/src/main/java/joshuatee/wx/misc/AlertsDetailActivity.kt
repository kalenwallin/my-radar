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

package joshuatee.wx.misc

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import joshuatee.wx.R
import joshuatee.wx.audio.UtilityTts
import joshuatee.wx.objects.Route
import joshuatee.wx.settings.UIPreferences
import joshuatee.wx.util.UtilityLog
import joshuatee.wx.util.UtilityShare
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AlertsDetailActivity : AppCompatActivity() {

    //
    // Displayed detailed information on severe weather alert
    //
    // Arguments:
    // 1: url
    // 2: "sound" (optional)
    //

    companion object {
        const val URL = ""
    }

    private val scope = MainScope()
    private val handler = Handler(Looper.getMainLooper())
    private var loadJob: Job? = null
    private var arguments = emptyArray<String>()
    private var capAlert = CapAlert()
    private var radarSite = ""
    private lateinit var toolbar: MaterialToolbar
    private lateinit var readButton: MaterialButton
    private lateinit var pauseButton: MaterialButton

    private val updateAudio = object : Runnable {
        override fun run() {
            val playing = runCatching { UtilityTts.mediaPlayer?.isPlaying == true }.getOrDefault(false)
            pauseButton.isEnabled = playing || UtilityTts.ttsIsPaused
            val paused = UtilityTts.ttsIsPaused
            pauseButton.setIconResource(if (paused) R.drawable.ic_play_arrow_24dp else R.drawable.ic_pause_24dp)
            pauseButton.contentDescription = getString(if (paused) R.string.simple_radar_resume else R.string.pause)
            handler.postDelayed(this, 300)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.AlertDetailsTheme)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_usalertsdetail)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        arguments = intent.getStringArrayExtra(URL) ?: emptyArray()
        toolbar = findViewById(R.id.alert_detail_toolbar)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.alert_details)
        toolbar.setOnMenuItemClickListener {
            if (it.itemId == R.id.action_share) {
                UtilityShare.text(this, capAlert.title + " " + capAlert.area, capAlert.text)
                true
            } else {
                false
            }
        }
        readButton = findViewById(R.id.alert_detail_read)
        pauseButton = findViewById(R.id.alert_detail_pause)
        readButton.setOnClickListener {
            UtilityTts.synthesizeTextAndPlay(this, capAlert.text, "alert")
        }
        pauseButton.setOnClickListener {
            try {
                UtilityTts.playMediaPlayer()
            } catch (e: Exception) {
                UtilityLog.handleException(e)
            }
        }
        findViewById<View>(R.id.alert_detail_radar).setOnClickListener {
            if (radarSite.isNotEmpty()) Route.radarBySite(this, radarSite)
        }
        findViewById<View>(R.id.alert_detail_retry).setOnClickListener { getContent() }
        listOf(R.id.alert_detail_area, R.id.alert_detail_summary, R.id.alert_detail_instructions,
            R.id.alert_detail_extended).forEach { id ->
            if (UIPreferences.textSizeNormal > 0) {
                findViewById<TextView>(id).setTextSize(TypedValue.COMPLEX_UNIT_PX, UIPreferences.textSizeNormal)
            }
        }
        UtilityTts.initTts(this)
        getContent()
    }

    private fun getContent() {
        loadJob?.cancel()
        findViewById<View>(R.id.alert_detail_loading).visibility = View.VISIBLE
        findViewById<View>(R.id.alert_detail_retry).visibility = View.GONE
        findViewById<View>(R.id.alert_detail_content).visibility = View.GONE
        findViewById<View>(R.id.alert_detail_progress).visibility = View.VISIBLE
        findViewById<TextView>(R.id.alert_detail_status).setText(R.string.alert_detail_loading)
        readButton.isEnabled = false
        toolbar.menu.findItem(R.id.action_share).isEnabled = false
        loadJob = scope.launch {
            try {
                val url = arguments.firstOrNull().orEmpty()
                val loaded = if (url.isNotBlank()) {
                    withContext(Dispatchers.IO) { CapAlert.createFromUrl(url) }
                } else null
                if (loaded == null || (loaded.title.isBlank() && loaded.summary.isBlank())) {
                    showUnavailable()
                    return@launch
                }
                capAlert = loaded
                updateContent()
                UtilityTts.conditionalPlay(arguments, 1, applicationContext, capAlert.text, "alert")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UtilityLog.handleException(e)
                showUnavailable()
            }
        }
    }

    private fun showUnavailable() {
        findViewById<View>(R.id.alert_detail_progress).visibility = View.GONE
        findViewById<TextView>(R.id.alert_detail_status).setText(R.string.alert_detail_unavailable)
        findViewById<View>(R.id.alert_detail_retry).visibility = View.VISIBLE
    }

    private fun updateContent() {
        val times = UtilityCapAlert.times(capAlert)
        findViewById<TextView>(R.id.alert_detail_title).text = times[2].ifBlank { capAlert.title }
        findViewById<TextView>(R.id.alert_detail_source).text = times[3].ifBlank {
            getString(R.string.alert_detail_source)
        }
        showText(R.id.alert_detail_start, times[0].takeIf { it.isNotBlank() }?.let {
            getString(R.string.alert_detail_issued, it)
        }.orEmpty())
        showText(R.id.alert_detail_end, times[1].takeIf { it.isNotBlank() }?.let {
            getString(R.string.simple_radar_alert_until, it)
        }.orEmpty())
        showSection(R.id.alert_detail_area_card, R.id.alert_detail_area, capAlert.area)
        showSection(R.id.alert_detail_summary_card, R.id.alert_detail_summary, capAlert.summary)
        showSection(R.id.alert_detail_instructions_card, R.id.alert_detail_instructions, capAlert.instructions)
        showSection(R.id.alert_detail_extended_card, R.id.alert_detail_extended, capAlert.extended.trim())
        radarSite = capAlert.getClosestRadar()
        findViewById<View>(R.id.alert_detail_radar).visibility = if (radarSite.isBlank()) View.GONE else View.VISIBLE
        findViewById<View>(R.id.alert_detail_loading).visibility = View.GONE
        findViewById<View>(R.id.alert_detail_content).visibility = View.VISIBLE
        readButton.isEnabled = true
        toolbar.menu.findItem(R.id.action_share).isEnabled = true
    }

    private fun showText(id: Int, text: String) {
        findViewById<TextView>(id).apply {
            this.text = text
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
    }

    private fun showSection(cardId: Int, textId: Int, text: String) {
        findViewById<TextView>(textId).text = text
        findViewById<View>(cardId).visibility = if (text.isBlank()) View.GONE else View.VISIBLE
    }

    override fun onRestart() {
        super.onRestart()
        getContent()
    }

    override fun onResume() {
        super.onResume()
        handler.post(updateAudio)
    }

    override fun onPause() {
        handler.removeCallbacks(updateAudio)
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        UtilityTts.shutdownTts()
        super.onDestroy()
    }
}
