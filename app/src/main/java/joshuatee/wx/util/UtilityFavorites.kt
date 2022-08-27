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

package joshuatee.wx.util

import android.content.Context
import android.view.MenuItem
import joshuatee.wx.settings.UIPreferences
import joshuatee.wx.common.GlobalVariables
import joshuatee.wx.objects.FavoriteType
import joshuatee.wx.spc.UtilitySpcMeso
import joshuatee.wx.wpc.UtilityWpcText

object UtilityFavorites {

    private const val DELIM_TOKEN = " "
    private const val ADD_STR = "Add..."
    private const val MODIFY_STR = "Modify..."
    const val initialValue = " : : :"

    // TODO refactor method/var names
    private fun checkAndCorrect(context: Context, type: FavoriteType) {
        if (UIPreferences.favorites[type]!!.contains("::")) {
            val newFav = UIPreferences.favorites[type]!!.replace(":{2,}".toRegex(), ":")
            savePref(context, newFav, type)
        }
        if (!UIPreferences.favorites[type]!!.contains(GlobalVariables.prefSeparator)) {
            val newFav = GlobalVariables.prefSeparator + UIPreferences.favorites[type]!!.trimStart()
            savePref(context, newFav, type)
        }
    }

    private fun savePref(context: Context, value: String, type: FavoriteType) {
        Utility.writePref(context, getPrefToken(type), value)
        UIPreferences.favorites[type] = value
//        when (type) {
//            FavoriteType.WFO -> UIPreferences.wfoFav = value
//            FavoriteType.RID -> UIPreferences.ridFav = value
//            FavoriteType.SND -> UIPreferences.sndFav = value
//            FavoriteType.SREF -> UIPreferences.srefFav = value
//            FavoriteType.NWS_TEXT -> UIPreferences.nwsTextFav = value
//            FavoriteType.SPCMESO -> UIPreferences.spcMesoFav = value
//        }
    }

    fun setupMenu(context: Context, value: String, type: FavoriteType): List<String> {
        checkAndCorrect(context, type)
        var favorites = UIPreferences.favorites[type]!!.split(":").dropLastWhile { it.isEmpty() }.toMutableList()
        if (favorites.size < 3) {
            favorites = MutableList(3) { "" }
        }
        favorites[0] = value
        favorites[1] = ADD_STR
        favorites[2] = MODIFY_STR
        val returnList = MutableList(favorites.size) { "" }
        favorites.indices.forEach { k ->
            val name = when (type) {
                FavoriteType.RID -> Utility.getRadarSiteName(favorites[k])
                FavoriteType.WFO -> Utility.getWfoSiteName(favorites[k])
                FavoriteType.SND -> Utility.getSoundingSiteName(favorites[k])
                FavoriteType.NWS_TEXT -> UtilityWpcText.getLabel(favorites[k])
                FavoriteType.SPCMESO -> UtilitySpcMeso.getLabelFromParam(favorites[k])
                FavoriteType.SREF -> ""
            }
            if (k == 1 || k == 2) {
                returnList[k] = favorites[k]
            } else {
                returnList[k] = favorites[k] + DELIM_TOKEN + name
            }
        }
        return returnList.toList()
    }

    fun toggle(context: Context, value: String, star: MenuItem, type: FavoriteType) {
        var favoriteString = Utility.readPref(context, getPrefToken(type), initialValue)
        if (favoriteString.contains(value)) {
            favoriteString = favoriteString.replace("$value:", "")
            star.setIcon(GlobalVariables.STAR_OUTLINE_ICON)
        } else {
            favoriteString = "$favoriteString$value:"
            star.setIcon(GlobalVariables.STAR_ICON)
        }
        // TODO FIXME savePref ?
        Utility.writePref(context, getPrefToken(type), favoriteString)
        UIPreferences.favorites[type] = favoriteString
//        when (type) {
//            FavoriteType.RID -> UIPreferences.ridFav = favoriteString
//            FavoriteType.WFO -> UIPreferences.wfoFav = favoriteString
//            FavoriteType.SND -> UIPreferences.sndFav = favoriteString
//            FavoriteType.SREF -> UIPreferences.srefFav = favoriteString
//            FavoriteType.NWS_TEXT -> UIPreferences.nwsTextFav = favoriteString
//            FavoriteType.SPCMESO -> UIPreferences.spcMesoFav = favoriteString
//        }
    }

    fun getPrefToken(type: FavoriteType) = type.name + "_FAV"
}
