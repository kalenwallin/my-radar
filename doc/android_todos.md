obssiteactvity
siteDisplay = false in onCreate is redundant

spotters activity - modernize how it's sorted

SettingsPlaylistActivity
updateList* look the same

tabletInLandscape - move into base class

move somewhere else? UtilityImg.getBlankBitmap() - Image?

https://stackoverflow.com/questions/44170028/android-how-to-detect-if-night-mode-is-on-when-using-appcompatdelegate-mode-ni

if using new radar mosaic, misc tab should show last saved

look to replace all title = with call to setSubTitle, rename method
setTitleWithWarningCounts

in Radar , move pref to top of method

usAlerts - if landscape do 2 cols

wxglrender - why does drawPolygons exist, could drawElement be used?

WXGLRender, why does swo buffer not have polygon type as arg?

UtilityLocation (one line if above this)
        val sites = GlobalArrays.soundingSites.map { RID(it, getSiteLocation(it, "SND")) } as MutableList<RID>

UtiliytLocation
    fun getSiteLocation(site: String, officeType: String = "RID"): LatLon {
        // SND, NWS, or RID
        var addChar = "-"
        if (officeType == "NWS") {
            addChar = ""
        }

UtilityToolbar, rename
    // overload to simply set elevation
    fun fullScreenMode(toolbar: Toolbar, blank: Boolean) {
        toolbar.elevation = UIPreferences.elevationPref
    }

nexrad multipane 
- use map
    private fun showRadarScanInfo() {
        var scanInfo = ""
        val infoArr = Array(numberOfPanes) { "" }
        panesList.forEach {
            infoArr[it] = WXGLNexrad.getRadarInfo(this,(it + 1).toString())
            scanInfo += infoArr[it] + GlobalVariables.newline + GlobalVariables.newline
        }
        ObjectDialogue(this, scanInfo)

LocationFragments - cardViews is list of type CardView not Card

location fragment, remove LOC_LAST_UPDATE
app/src/main/java/joshuatee/wx/fragments/LocationFragment.kt:        Utility.writePrefLong(MyApplication.appContext, "LOC_LAST_UPDATE", lastRefresh)

line 335 location fragment, can this be refreshTextSize
            it.setTextSize(TypedValue.COMPLEX_UNIT_PX, UIPreferences.textSizeNormal)

location fragment, around line 620 improve this
if (wxglRenders.size > 0) {
                UtilityLocationFragment.handleIconTap(
                        strName,
                        wxglRenders[0],
                        activityReference,
                        ::getContent,
                        ::resetAllGlview,
                        ::getAllRadars)
            } else {
                UtilityLocationFragment.handleIconTap(
                        strName,
                        null,
                        activityReference,
                        ::getContent,
                        ::resetAllGlview,
                        ::getAllRadars)
            }

