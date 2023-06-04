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

package joshuatee.wx.canada

import joshuatee.wx.common.GlobalVariables

object UtilityCanada {

    fun getIcons7Day1(html: String): String {
        var iconList = ""
        val days = html.split((GlobalVariables.newline + GlobalVariables.newline)).dropLastWhile { it.isEmpty() }
        days.forEach { iconList += "!" }
        return iconList
    }

    fun getIcons7DayAsList1(html: String): List<String> {
        return html.split((GlobalVariables.newline + GlobalVariables.newline)).dropLastWhile { it.isEmpty() }
    }

    fun getLocationHtml(): String {
        return ""
    }

    fun getStatus() = ""

    fun getConditions(): String {
        return ""
    }

    fun get7Day(): String {
        return ""
    }

    fun getHazards(): List<String> {
        return listOf("", "")
    }
}
