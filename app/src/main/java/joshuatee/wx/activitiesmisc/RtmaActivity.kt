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

package joshuatee.wx.activitiesmisc

import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import joshuatee.wx.R
import joshuatee.wx.objects.*
import joshuatee.wx.settings.UIPreferences
import joshuatee.wx.radar.VideoRecordActivity
import joshuatee.wx.settings.Location
import joshuatee.wx.settings.RadarPreferences
import joshuatee.wx.ui.NavDrawer
import joshuatee.wx.ui.TouchImage
import joshuatee.wx.util.Utility
import joshuatee.wx.util.UtilityShare
import joshuatee.wx.util.UtilityShortcut
import joshuatee.wx.util.To
import joshuatee.wx.vis.UtilityGoes

class RtmaActivity : VideoRecordActivity() {

    //
    // GOES 16 / GOES 17 image viewer
    // https://www.star.nesdis.noaa.gov/GOES/index.php
    //
    // Misc tab, ObjectWidgetGeneric.kt have: arrayOf("CONUS", "09")
    // NHC has arrayOf(url, "")
    // Cloud icon has arrayOf("")
    //
    //  arg1: sector or url(NHC) (ie "CONUS") or ""
    //  arg2 (optional): product (ie "09", "23" is lightning) or for NHC ""
    //

    companion object { const val RID = "" }

    private lateinit var objectAnimate: ObjectAnimate
    private lateinit var touchImage: TouchImage
    private lateinit var navDrawer: NavDrawer
    private var sector = "cgl"
    private var oldSector = "cgl"
    private var savePrefs = true
    private lateinit var arguments: Array<String>
    private val prefImagePosition = "GOES16_IMG"
    // NHC
    var goesFloater = false
    private var goesFloaterUrl = ""
    private var runTimes = listOf<String>()

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.rtma, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        objectAnimate.setButton(menu)
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState, R.layout.activity_image_show_navdrawer, R.menu.rtma, iconsEvenlySpaced = true, bottomToolbar = false)
        UtilityShortcut.hidePinIfNeeded(toolbarBottom)
        arguments = intent.getStringArrayExtra(RID)!!
        navDrawer = NavDrawer(this, UtilityRtma.labels, UtilityRtma.codes) { getContent() }
        touchImage = TouchImage(this, toolbar, R.id.iv, navDrawer, "")
        objectAnimate = ObjectAnimate(this, touchImage)
        objectToolbar.connectClick { navDrawer.open() }
        touchImage.setMaxZoom(8.0f)
        touchImage.connect(navDrawer) { getContent() }
        //readPrefs()
        sector = UtilityRtma.getNearest(Location.latLon)
        FutureVoid(this, ::getRunTime, ::getContent)
        //getContent(sector)
    }

    private fun getRunTime() {
        runTimes = UtilityRtma.getTimes()
    }

    private fun getContent() {
//        this.sector = sector
        //writePrefs()
        //setTitle(UtilityGoes.sectorToName[sector] ?: "","RTMA" + navDrawer.getLabel())
        FutureBytes(this, UtilityRtma.getUrl(navDrawer.url, sector, runTimes.getOrNull(0) ?: ""), ::display)
    }

    private fun getContentBySector(sector: String) {
        this.sector = sector
        //setTitle(UtilityGoes.sectorToName[sector] ?: "","RTMA" + navDrawer.getLabel())
        FutureBytes(this, UtilityRtma.getUrl(navDrawer.url, sector, runTimes.getOrNull(0) ?: ""), ::display)
    }

    private fun display(bitmap: Bitmap) {
        touchImage.set(bitmap)
        touchImage.firstRun(prefImagePosition)
        if (oldSector != sector) {
            touchImage.setZoom(1.0f)
            oldSector = sector
        }
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        navDrawer.syncState()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        navDrawer.onConfigurationChanged(newConfig)
    }

    private fun writePrefs() {
//        if (savePrefs) {
//            Utility.writePref(this, "GOES16_SECTOR", sector)
//            Utility.writePrefInt(this, "GOES16_IMG_FAV_IDX", navDrawer.index)
//        }
    }

    private fun readPrefs() {
        if (arguments.isNotEmpty() && arguments[0] == "") {
            sector = Utility.readPref(this, "GOES16_SECTOR", sector)
            navDrawer.index = Utility.readPrefInt(this, "GOES16_IMG_FAV_IDX", 0)
        } else if (arguments.size > 1 && arguments[0].contains("http")) {
            // NHC floater
            goesFloater = true
            goesFloaterUrl = arguments[0]
            navDrawer.index = 0
            sector = goesFloaterUrl
            savePrefs = false
        } else {
            if (arguments.size > 1) {
                sector = arguments[0]
                navDrawer.index = To.int(arguments[1])
                savePrefs = false
            }
        }
        oldSector = sector
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (navDrawer.onOptionsItemSelected(item)) {
            return true
        }
        when (item.itemId) {
            R.id.action_pin -> UtilityShortcut.create(this, ShortcutType.GOES16)
            R.id.action_animate -> {
                if (objectAnimate.isRunning()) {
                    objectAnimate.stop()
                } else {
                    getAnimate(To.int(RadarPreferences.uiAnimIconFrames))
                }
            }
//            R.id.action_a12 -> getAnimate(12)
//            R.id.action_pause -> objectAnimate.pause()


            R.id.action_alaska -> getContentBySector("alaska")
            R.id.action_ca -> getContentBySector("ca")
            R.id.action_co -> getContentBySector("co")
            R.id.action_fl -> getContentBySector("fl")
            R.id.action_guam -> getContentBySector("guam")
            R.id.action_gulf_coast -> getContentBySector("gulf-coast")
            R.id.action_mi -> getContentBySector("mi")
            R.id.action_mid_atl -> getContentBySector("mid-atl")
            R.id.action_mid_west -> getContentBySector("mid-west")
            R.id.action_mt -> getContentBySector("mt")
            R.id.action_nc_sc -> getContentBySector("nc_sc")
            R.id.action_nd_sd -> getContentBySector("nd_sd")
            R.id.action_new_eng -> getContentBySector("new-eng")
            R.id.action_nw_pacific -> getContentBySector("nw-pacific")
            R.id.action_ohio_valley -> getContentBySector("ohio-valley")
            R.id.action_sw_us -> getContentBySector("sw_us")
            R.id.action_tx -> getContentBySector("tx")
            R.id.action_wi -> getContentBySector("wi")


            R.id.action_share -> {
                if (UIPreferences.recordScreenShare && Build.VERSION.SDK_INT < 33) {
                    checkOverlayPerms()
                } else {
                    UtilityShare.bitmap(this, navDrawer.getLabel(), touchImage)
                }
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    // TODO FIXME
//    override fun onRestart() {
//        getContent(sector)
//        super.onRestart()
//    }

    override fun onStop() {
        touchImage.imgSavePosnZoom(prefImagePosition)
        super.onStop()
    }

    private fun getAnimate(frameCount: Int) {
        if (!goesFloater) {
            objectAnimate.animateClicked({}) { UtilityGoes.getAnimation(navDrawer.url, sector, frameCount) }
        } else {
            objectAnimate.animateClicked({}) { UtilityGoes.getAnimationGoesFloater(navDrawer.url, sector, frameCount) }
        }
    }
}
