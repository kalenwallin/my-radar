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
import joshuatee.wx.objects.FavoriteType
import joshuatee.wx.ui.BaseActivity
import joshuatee.wx.util.UtilityFavorites
import joshuatee.wx.spc.UtilitySpcMeso
import joshuatee.wx.ui.ObjectRecyclerView
import joshuatee.wx.util.Utility
import joshuatee.wx.wpc.UtilityWpcText

class FavRemoveActivity : BaseActivity() {

    //
    // called from various activities that need favorite management,
    // allows one to remove from list of favorite sites and reorder
    //
    // arg1: type such as "SND", "WFO", "SREF", "SPCMESO", "NWSTEXT", and "RID"
    //

    companion object { const val TYPE = "" }

    private var favorites = mutableListOf<String>()
    private var favoriteString = ""
    private var prefToken = ""
    private var prefTokenLocation = ""
    private var labels = mutableListOf<String>()
    private lateinit var objectRecyclerView: ObjectRecyclerView
    private lateinit var type: FavoriteType
//    private var type = ""
    private val initialValue = " : : "
    private val startIndex = 3

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState, R.layout.activity_recyclerview_toolbar, null, false)
//        val arguments = intent.getStringArrayExtra(TYPE)!!
//        type = intent.getStringArrayExtra(TYPE)!![0]
        type = FavoriteType.stringToType(intent.getStringArrayExtra(TYPE)!![0])
        var verboseTitle = ""
        when (type) {
            FavoriteType.SND -> {
                prefToken = "SND_FAV"
                prefTokenLocation = "NWS_LOCATION_"
                verboseTitle = "sounding sites"
            }
            FavoriteType.WFO -> {
                prefToken = "WFO_FAV"
                prefTokenLocation = "NWS_LOCATION_"
                verboseTitle = "NWS offices"
            }
            FavoriteType.RID -> {
                prefToken = "RID_FAV"
                prefTokenLocation = "RID_LOC_"
                verboseTitle = "radar sites"
            }
            FavoriteType.NWSTEXT -> {
                prefToken = "NWS_TEXT_FAV"
                verboseTitle = "text products"
            }
            FavoriteType.SREF -> {
                prefToken = "SREF_FAV"
                verboseTitle = "parameters"
            }
            FavoriteType.SPCMESO -> {
                prefToken = "SPCMESO_FAV"
                verboseTitle = "parameters"
            }
        }
        favoriteString = Utility.readPref(this, prefToken, UtilityFavorites.initialValue)
        title = "Modify $verboseTitle"
        toolbar.subtitle = "Tap item to delete or move."
        updateList()
        objectRecyclerView = ObjectRecyclerView(this, R.id.card_list, labels, ::itemClicked)
    }

    private fun updateList() {
        val tempList = favoriteString.split(":").dropLastWhile { it.isEmpty() }
        favorites.clear()
        // TODO FIXME use slice or subList
        favorites = (startIndex until tempList.size).map { tempList[it] }.toMutableList()
        labels.clear()
        favorites.forEach {
            when (type) {
                FavoriteType.NWSTEXT -> labels.add(getFullString(it))
                FavoriteType.SREF -> labels.add(it)
                FavoriteType.SPCMESO -> labels.add(findSpcMesoLabel(it))
                else -> labels.add(getFullString(it))
            }
        }
    }

    private fun moveUp(position: Int) {
        favoriteString = Utility.readPref(this, prefToken, "")
        val tempList = favoriteString.split(":").dropLastWhile { it.isEmpty() }
        favorites.clear()
        favorites = (startIndex until tempList.size).map { tempList[it] }.toMutableList()
        if (position != 0) {
            val tmp = favorites[position - 1]
            val tmp2 = favorites[position]
            favorites[position - 1] = tmp2
            favorites[position] = tmp
        } else {
            val tmp = favorites.last()
            val tmp2 = favorites[position]
            favorites[favorites.lastIndex] = tmp2
            favorites[0] = tmp
        }
        favoriteString = initialValue
        favorites.forEach {
            favoriteString += ":$it"
        }
        Utility.writePref(this, prefToken, "$favoriteString:")
        updateList()
        objectRecyclerView.notifyDataSetChanged()
    }

    private fun moveDown(pos: Int) {
        favoriteString = Utility.readPref(this, prefToken, "")
        val tempList = favoriteString.split(":").dropLastWhile { it.isEmpty() }
        favorites.clear()
        favorites = (startIndex until tempList.size).map { tempList[it] }.toMutableList()
        if (pos != favorites.lastIndex) {
            val tmp = favorites[pos + 1]
            val tmp2 = favorites[pos]
            favorites[pos + 1] = tmp2
            favorites[pos] = tmp
        } else {
            val tmp = favorites[0]
            favorites[0] = favorites[pos]
            favorites[favorites.lastIndex] = tmp
        }
        favoriteString = initialValue
        favorites.forEach { favoriteString += ":$it" }
        Utility.writePref(this, prefToken, "$favoriteString:")
        updateList()
        objectRecyclerView.notifyDataSetChanged()
    }

    private fun getFullString(shortCode: String): String {
        return when (type) {
            FavoriteType.SND -> Utility.getSoundingSiteName(shortCode)
            FavoriteType.WFO -> shortCode + ": " + Utility.getWfoSiteName(shortCode)
            FavoriteType.RID -> shortCode + ": " + Utility.getRadarSiteName(shortCode)
            FavoriteType.NWSTEXT -> shortCode + ": " + UtilityWpcText.getLabel(shortCode)
            FavoriteType.SREF -> shortCode
            FavoriteType.SPCMESO -> findSpcMesoLabel(shortCode)
        }
    }

    private fun saveMyApp(favorite: String) {
        when (type) {
            FavoriteType.SND -> UIPreferences.sndFav = favorite
            FavoriteType.WFO -> UIPreferences.wfoFav = favorite
            FavoriteType.RID -> UIPreferences.ridFav = favorite
            FavoriteType.NWSTEXT -> UIPreferences.nwsTextFav = favorite
            FavoriteType.SREF -> UIPreferences.srefFav = favorite
            FavoriteType.SPCMESO -> UIPreferences.spcMesoFav = favorite
        }
    }

    private fun findSpcMesoLabel(rid: String): String {
        val index = UtilitySpcMeso.params.indexOf(rid)
        return if (index == -1) {
            UtilitySpcMeso.labels[0]
        } else {
            UtilitySpcMeso.labels[index]
        }
    }

    private fun itemClicked(position: Int) {
        val bottomSheetFragment = BottomSheetFragment(this, position, objectRecyclerView.getItem(position), false)
        bottomSheetFragment.functions = listOf(::deleteItem, ::moveUpItem, ::moveDownItem)
        bottomSheetFragment.labelList = listOf("Delete Item", "Move Up", "Move Down")
        bottomSheetFragment.show(supportFragmentManager, bottomSheetFragment.tag)
    }

    private fun deleteItem(position: Int) {
        when (type) {
            FavoriteType.SPCMESO -> {
                favoriteString = Utility.readPref(this, prefToken, " : :")
                favoriteString = favoriteString.replace(favorites[position] + ":", "")
                objectRecyclerView.deleteItem(position)
                Utility.writePref(this, prefToken, favoriteString)
                saveMyApp(favoriteString)
            }
            else -> {
                favoriteString = Utility.readPref(this, prefToken, " : :")
                favoriteString = favoriteString.replace(favorites[position] + ":", "")
                objectRecyclerView.deleteItem(position)
                Utility.writePref(this, prefToken, favoriteString)
                saveMyApp(favoriteString)
            }
        }
    }

    private fun moveUpItem(position: Int) {
        moveUp(position)
        saveMyApp(favoriteString)
    }

    private fun moveDownItem(position: Int) {
        moveDown(position)
        saveMyApp(favoriteString)
    }
}
