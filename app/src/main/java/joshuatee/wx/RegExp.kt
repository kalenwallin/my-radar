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

import java.util.regex.Pattern

object RegExp {

    val utilnxanimPattern1: Pattern = Pattern.compile(">(sn.[0-9]{4})</a>")
    val utilnxanimPattern2: Pattern = Pattern.compile(".*?([0-9]{2}-[A-Za-z]{3}-[0-9]{4} [0-9]{2}:[0-9]{2}).*?")
    val stiPattern1: Pattern = Pattern.compile("AZ/RAN(.*?)V")
    val stiPattern2: Pattern = Pattern.compile("MVT(.*?)V")
    val stiPattern3: Pattern = Pattern.compile("\\d+")
    val hiPattern1: Pattern = Pattern.compile("AZ/RAN(.*?)V")
    val hiPattern2: Pattern = Pattern.compile("POSH/POH(.*?)V")
    val hiPattern3: Pattern = Pattern.compile("MAX HAIL SIZE(.*?)V")
    val hiPattern4: Pattern = Pattern.compile("[0-9]*\\.?[0-9]+")
    val tvsPattern1: Pattern = Pattern.compile("P {2}TVS(.{20})")
    val tvsPattern2: Pattern = Pattern.compile(".{9}(.{7})")
    val ncepPattern1: Pattern = Pattern.compile("([0-9]{2}Z)")
    val ncepPattern2: Pattern = Pattern.compile("var current_cycle_white . .([0-9 ]{11} UTC)")
    val eslHrrrPattern1: Pattern = Pattern.compile("<option selected>([0-9]{2} \\w{3} [0-9]{4} - [0-9]{2}Z)<.option>")
    val eslHrrrPattern2: Pattern = Pattern.compile("<option>([0-9]{2} \\w{3} [0-9]{4} - [0-9]{2}Z)<.option>")
    val eslHrrrPattern3: Pattern = Pattern.compile("[0-9]{2} \\w{3} ([0-9]{4}) - [0-9]{2}Z")
    val eslHrrrPattern4: Pattern = Pattern.compile("([0-9]{2}) \\w{3} [0-9]{4} - [0-9]{2}Z")
    val eslHrrrPattern5: Pattern = Pattern.compile("[0-9]{2} \\w{3} [0-9]{4} - ([0-9]{2})Z")
    val eslHrrrPattern6: Pattern = Pattern.compile("[0-9]{2} (\\w{3}) [0-9]{4} - [0-9]{2}Z")
    val ca7DayTemp1: Pattern = Pattern.compile("Temperature falling to (minus [0-9]{1,2}) this")
    val ca7DayTemp2: Pattern = Pattern.compile("Low (minus [0-9]{1,2})\\.")
    val ca7DayTemp3: Pattern = Pattern.compile("High (minus [0-9]{1,2})\\.")
    val ca7DayTemp4: Pattern = Pattern.compile("Low plus ([0-9]{1,2})\\.")
    val ca7DayTemp5: Pattern = Pattern.compile("High plus ([0-9]{1,2})\\.")
    val ca7DayTemp6: Pattern = Pattern.compile("steady near (minus [0-9]{1,2})\\.")
    val ca7DayTemp7: Pattern = Pattern.compile("steady near plus ([0-9]{1,2})\\.")
    val ca7DayTemp8: Pattern = Pattern.compile("rising to (minus [0-9]{1,2}) ")
    val ca7DayTemp9: Pattern = Pattern.compile("falling to (minus [0-9]{1,2}) ")
    val ca7DayTemp10: Pattern = Pattern.compile("Low (minus [0-9]{1,2}) ")
    val ca7DayTemp11: Pattern = Pattern.compile("Low (zero)\\.")
    val ca7DayTemp12: Pattern = Pattern.compile("rising to ([0-9]{1,2}) ")
    val ca7DayTemp13: Pattern = Pattern.compile("High ([0-9]{1,2})[\\. ]")
    val ca7DayTemp14: Pattern = Pattern.compile("rising to plus ([0-9]{1,2}) ")
    val ca7DayTemp15: Pattern = Pattern.compile("falling to plus ([0-9]{1,2}) ")
    val ca7DayTemp16: Pattern = Pattern.compile("High (zero)\\.")
    val ca7DayTemp17: Pattern = Pattern.compile("rising to (zero) by")
    val ca7DayTemp18: Pattern = Pattern.compile("Low ([0-9]{1,2})\\.")
    val ca7DayTemp19: Pattern = Pattern.compile("High ([0-9]{1,2}) with temperature")
    val ca7DayTemp20: Pattern = Pattern.compile("Temperature falling to (zero) in")
    val ca7DayTemp21: Pattern = Pattern.compile("steady near ([0-9]{1,2})\\.")
    val ca7DayTemp22: Pattern = Pattern.compile("steady near (zero)\\.")
    val ca7DayWinddir1: Pattern = Pattern.compile("Wind ([a-z]*?) [0-9]{2,3} ")
    val ca7DayWinddir2: Pattern = Pattern.compile("Wind becoming ([a-z]*?) [0-9]{2,3} ")
    val ca7DayWindspd1: Pattern = Pattern.compile("([0-9]{2,3}) to ([0-9]{2,3}) km/h")
    val ca7DayWindspd2: Pattern = Pattern.compile("( [0-9]{2,3}) km/h")
    val ca7DayWindspd3: Pattern = Pattern.compile("gusting to ([0-9]{2,3})")
    val warningVtecPattern: Pattern = Pattern.compile("([A-Z0]\\.[A-Z]{3}\\.[A-Z]{4}\\.[A-Z]{2}\\.[A-Z]\\.[0-9]{4}\\.[0-9]{6}T[0-9]{4}Z\\-[0-9]{6}T[0-9]{4}Z)")
    val warningLatLonPattern: Pattern = Pattern.compile("\"coordinates\":\\[\\[(.*?)\\]\\]\\}")
    val watchPattern: Pattern = Pattern.compile("[om] Watch #([0-9]*?)</a>")
    val mcdPatternAlerts: Pattern = Pattern.compile("<strong><a href=./products/md/md.....html.>Mesoscale Discussion #(.*?)</a></strong>")
    val mcdPatternUtilSpc: Pattern = Pattern.compile(">Mesoscale Discussion #(.*?)</a>")
    val mpdPattern: Pattern = Pattern.compile(">MPD #(.*?)</a></strong>")
    val prePattern: Pattern = Pattern.compile("<pre.*?>(.*?)</pre>")
    val pre2Pattern: Pattern = Pattern.compile("<pre>(.*?)</pre>")
}
