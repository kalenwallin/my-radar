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

package joshuatee.wx.models

import android.os.Bundle
import android.content.res.Configuration
import android.os.Build
import androidx.appcompat.widget.Toolbar.OnMenuItemClickListener
import android.text.TextUtils
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import joshuatee.wx.R
import joshuatee.wx.settings.UIPreferences
import joshuatee.wx.objects.FutureVoid
import joshuatee.wx.objects.Route
import joshuatee.wx.radar.VideoRecordActivity
import joshuatee.wx.ui.Fab
import joshuatee.wx.ui.NavDrawer
import joshuatee.wx.ui.ObjectDialogue
import joshuatee.wx.ui.UtilityUI
import joshuatee.wx.ui.VBox
import joshuatee.wx.util.To
import joshuatee.wx.util.Utility
import joshuatee.wx.util.UtilityString

class ModelsSpcHrrrActivity : VideoRecordActivity(), OnMenuItemClickListener { // OnItemSelectedListener

    //
    // This code provides a native android interface to SPC HRRR
    //
    // arg1 - number of panes, 1 or 2
    // arg2 - pref model token and hash lookup
    // arg3 - title string
    //
    // arrayOf("1", "SPCHRRR", "SPC HRRR")
    //

    companion object { const val INFO = "" }

    private var fab1: Fab? = null
    private var fab2: Fab? = null
    private val overlayImg = mutableListOf<String>()
    private lateinit var miStatus: MenuItem
    private lateinit var miStatusParam1: MenuItem
    private lateinit var miStatusParam2: MenuItem
    private lateinit var navDrawer: NavDrawer
    private lateinit var om: ObjectModel
    private lateinit var timeMenuItem: MenuItem
    private lateinit var runMenuItem: MenuItem

    private var firstRunTimeSet = false
    private var prefModelToken = ""
    private var titleString = ""

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.models_spchrrr_top, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        if (om.sector == "") {
            menu.findItem(R.id.action_region).title = om.sectors[0]
        } else {
            menu.findItem(R.id.action_region).title = om.sector
        }
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // val arguments = intent.getStringArrayExtra(INFO)!!
        // title = arguments[2]
        val arguments = intent.getStringArrayExtra(INFO)
        val numberOfPanes: String
        // Keep for static pinned shortcuts
        if (arguments == null) {
            numberOfPanes = "1"
            prefModelToken = "NCEP"
            titleString = "NCEP"
        } else {
            numberOfPanes = arguments[0]
            prefModelToken = arguments[1]
            titleString = arguments[2]
        }
        title = titleString
        if (To.int(numberOfPanes) == 1) {
            super.onCreate(savedInstanceState, R.layout.activity_models_generic_nospinner, R.menu.models_spchrrr, iconsEvenlySpaced = false, bottomToolbar = true)
        } else {
            super.onCreate(savedInstanceState, R.layout.activity_models_generic_multipane_nospinner, R.menu.models_spchrrr, iconsEvenlySpaced = false, bottomToolbar = true)
            val box = VBox.fromResource(this)
            if (UtilityUI.isLandScape(this)) {
                box.makeHorizontal()
            }
        }
        // om = ObjectModel(this, arguments[1], arguments[0])
        om = ObjectModel(this, prefModelToken, numberOfPanes)
        objectToolbarBottom.connect(this)
        setupUI()
        setupModel()
    }

    private fun setupUI() {
        overlayImg.addAll(listOf(*TextUtils.split(Utility.readPref(this, "SPCHRRR_OVERLAY", ""), ":")))
        with (objectToolbarBottom) {
            timeMenuItem = find(R.id.action_time)
            runMenuItem = find(R.id.action_run)
            miStatusParam1 = find(R.id.action_status_param1)
            miStatusParam2 = find(R.id.action_status_param2)
        }
        if (om.numPanes < 2) {
            fab1 = Fab(this, R.id.fab1) { om.leftClick() }
            fab2 = Fab(this, R.id.fab2) { om.rightClick() }
            objectToolbarBottom.hide(R.id.action_img1)
            objectToolbarBottom.hide(R.id.action_img2)
            if (UIPreferences.fabInModels) {
                objectToolbarBottom.hide(R.id.action_back)
                objectToolbarBottom.hide(R.id.action_forward)
            }
            fab1?.visibility = View.GONE
            fab2?.visibility = View.GONE
            miStatusParam2.isVisible = false
        } else {
            objectToolbarBottom.hide(R.id.action_multipane)
        }
        miStatus = objectToolbarBottom.find(R.id.action_status)
        miStatus.title = "in through"
        navDrawer = NavDrawer(this, UtilityModelSpcHrrrInterface.labels, UtilityModelSpcHrrrInterface.params)
        om.setUiElements(toolbar, fab1, fab2, miStatusParam1, miStatusParam2, ::getContent)
//        navDrawer.connect { _, _, position, _ ->
//            navDrawer.setItemChecked(position)
//            navDrawer.close()
//            om.displayData.param[om.curImg] = navDrawer.tokens[position]
//            om.displayData.paramLabel[om.curImg] = navDrawer.getLabel(position)
//            getContent()
//        }
        navDrawer.connect2(::refreshSpinner)
    }

    private fun refreshSpinner(position: Int) {
        om.displayData.param[om.curImg] = navDrawer.tokens[position]
        om.displayData.paramLabel[om.curImg] = navDrawer.getLabel(position)
        getContent()
    }

    private fun getContent() {
        UtilityModels.getContent(this, om, overlayImg)
        updateMenuTitles()
    }

    private fun setupModel() {
        with (om.displayData) {
            (0 until om.numPanes).forEach {
                param[it] = om.params[0]
                param[it] = Utility.readPref(this@ModelsSpcHrrrActivity, om.prefParam + it.toString(), param[it])
                paramLabel[it] = om.labels[0]
                paramLabel[it] = Utility.readPref(this@ModelsSpcHrrrActivity, om.prefParamLabel + it.toString(), paramLabel[it])
                if (!om.params.contains(param[it])) {
                    param[it] = om.params[0]
                    paramLabel[it] = om.labels[0]
                }
            }
        }
        FutureVoid(this, ::runStatusDownload, ::runStatusUpdate)
    }

    override fun onMenuItemClick(item: MenuItem): Boolean {
        if (navDrawer.onOptionsItemSelected(item)) {
            return true
        }
        when (item.itemId) {
            R.id.action_img1 -> {
                om.curImg = 0
                om.setSubtitleRestoreZoom()
            }
            R.id.action_img2 -> {
                om.curImg = 1
                om.setSubtitleRestoreZoom()
            }
            R.id.action_layer_obs -> overlaySelected("bigsfc")
            R.id.action_layer_topo -> overlaySelected("topo")
            R.id.action_layer_rgnlrad -> overlaySelected("rgnlrad")
            R.id.action_layer_warns -> overlaySelected("warns")
            R.id.action_layer_otlk -> overlaySelected("otlk")
            R.id.action_layer_cwa -> overlaySelected("cwa")
            R.id.action_layer_hiway -> overlaySelected("hiway")
            R.id.action_layer_population -> overlaySelected("population")
            R.id.action_layer_cnty -> overlaySelected("cnty")
            R.id.action_layer_clear -> {
                overlayImg.clear()
                UtilityModels.getContent(this, om, overlayImg)
            }
            R.id.action_multipane -> Route.spcHrrrDualPane(this)
            R.id.action_back -> om.leftClick()
            R.id.action_forward -> om.rightClick()
            R.id.action_animate -> UtilityModels.getAnimate(this, om, overlayImg)
            R.id.action_time -> ObjectDialogue.generic(this, om.times, ::getContent) { om.setTimeIdx(it) }
            R.id.action_run -> ObjectDialogue.generic(this, om.rtd.listRun, ::getContent) { om.run = om.rtd.listRun[it] }
            R.id.action_share -> if (UIPreferences.recordScreenShare && Build.VERSION.SDK_INT < 33) {
                    checkOverlayPerms()
                } else {
                    UtilityModels.legacyShare(this, om)
                }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (navDrawer.onOptionsItemSelected(item)) {
            return true
        }
        when (item.itemId) {
            R.id.action_region -> ObjectDialogue.generic(this, UtilityModelSpcHrrrInterface.sectors, ::getContent) {
                om.sector = UtilityModelSpcHrrrInterface.sectors[it]
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun overlaySelected(overlay: String) {
        if (overlayImg.contains(overlay)) {
            overlayImg.remove(overlay)
        } else {
            overlayImg.add(overlay)
        }
        getContent()
    }

    private fun runStatusDownload() {
        om.rtd = om.getRunTime()
    }

    private fun runStatusUpdate() {
        miStatus.title = om.rtd.mostRecentRun + " - " + om.rtd.imageCompleteStr
        om.run = om.rtd.mostRecentRun
        (om.startStep until om.endStep).forEach {
            om.times.add(To.stringPadLeftZeros(it,2))
        }
        UtilityModels.updateTime(UtilityString.getLastXChars(om.run, 2), om.rtd.mostRecentRun, om.times, "", false)
        om.setTimeIdx(Utility.readPrefInt(this, om.prefRunPosn, 1))
        getContent()
    }

    private fun updateMenuTitles() {
        invalidateOptionsMenu()
        timeMenuItem.title = om.getTimeLabel()
        runMenuItem.title = om.run
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        navDrawer.syncState()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        navDrawer.onConfigurationChanged(newConfig)
    }

    override fun onStop() {
        Utility.writePref(this, "SPCHRRR_OVERLAY", TextUtils.join(":", overlayImg))
        om.imgSavePosnZoom()
        super.onStop()
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_J -> if (event.isCtrlPressed) om.leftClick()
            KeyEvent.KEYCODE_K -> if (event.isCtrlPressed) om.rightClick()
            else -> super.onKeyUp(keyCode, event)
        }
        return true
    }
}
