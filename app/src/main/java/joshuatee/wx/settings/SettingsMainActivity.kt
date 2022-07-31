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

package joshuatee.wx.settings

import android.os.Bundle
import joshuatee.wx.R
import joshuatee.wx.audio.SettingsPlaylistActivity
import joshuatee.wx.MyApplication
import joshuatee.wx.notifications.UtilityWXJobService
import joshuatee.wx.objects.Route
import joshuatee.wx.ui.BaseActivity
import joshuatee.wx.ui.CardText
import joshuatee.wx.ui.UtilityTheme
import joshuatee.wx.ui.VBox
import joshuatee.wx.util.*

class SettingsMainActivity : BaseActivity() {

    private lateinit var box: VBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState, R.layout.activity_linear_layout, null, false)
        setTitle("Settings", Utility.getVersion(this) + ", tap on text for additional help.")
        box = VBox.fromResource(this)
        UtilityTheme.setPrimaryColor(this)
        val textSize = UIPreferences.textSizeLarge
        val padding = UIPreferences.paddingSettings
        val cardAbout = CardText(this, box, "About wX", textSize, padding)
        val cardCtoF = CardText(this, box, "Celsius to fahrenheit table", textSize, padding)
        val cardColors = CardText(this, box, "Colors", textSize, SettingsColorsActivity::class.java, padding)
        val cardHS = CardText(this, box, "Home Screen", textSize, SettingsHomeScreenActivity::class.java, padding)
        val cardLocations = CardText(this, box, "Locations", textSize, SettingsLocationRecyclerViewActivity::class.java, padding)
        val cardNotif = CardText(this, box, "Notifications", textSize, SettingsNotificationsActivity::class.java, padding)
        val cardPL = CardText(this, box, "PlayList", textSize, SettingsPlaylistActivity::class.java, padding)
        val cardRadar = CardText(this, box, "Radar", textSize, SettingsRadarActivity::class.java, padding)
        val cardUI = CardText(this, box, "User Interface", textSize, SettingsUIActivity::class.java, padding)
        val cardWidgets = CardText(this, box, "Widgets", textSize, SettingsWidgetsActivity::class.java, padding)

        cardCtoF.connect { Route.text(this, arrayOf(UtilityMath.celsiusToFahrenheitTable(), "Celsius to Fahrenheit table")) }
        cardAbout.connect { Route(this, SettingsAboutActivity::class.java) }

//        listOf(
//                cardAbout.get(),
//                cardCtoF.get(),
//                cardColors.get(),
//                cardHS.get(),
//                cardLocations.get(),
//                cardNotif.get(),
//                cardPL.get(),
//                cardRadar.get(),
//                cardUI.get(),
//                cardWidgets.get(),
//        ).forEach {
//            box.addWidget(it)
//        }
    }

    override fun onStop() {
        super.onStop()
        MyApplication.initPreferences(this)
        val restartNotification = Utility.readPref(this, "RESTART_NOTIF", "false")
        if (restartNotification == "true") {
            UtilityWXJobService.startService(this)
            Utility.writePref(this, "RESTART_NOTIF", "false")
        }
    }
}
