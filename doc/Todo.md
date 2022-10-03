
# TODOs

## Refactor
* [REF] create list of map containing radarSite id mapped to RadarSite object (name, lat, lon)
* [REF] improve NexradDownload.getNidsTab
* [REF] see if it makes sense to store prod/radarSite only in render in not in activity
* [REF] Level 3 text prod decode is to complicated
* [REF] remove Object from all class names
* [REF] in PolygonWaring/Watch rename to byType
* [REF] move util get x,y for sites into UtilityLocation - make private if possible
* [REF] breakup UtilityRadar
* [REF] use Interface and .getView similar to wxl23 to remove the need for .get()
* [ADD] NHC needs onrestart 
* [ADD] NHC/NHC Storm Download Timer
* [REF] sync DistanceUnit with swift
* [REF] for UtilityLocation add OfficeTypeEnum with WFO, RADAR, SOUNDING (standardize case)
* [REF] sync up tdwr array with swift port (GlobalArrays)
* [REF] CardText - remove box from constructors
* [REF] ObjectToolbar is using .get() for more then it should
* [REF] Interface for HBox VBox to avoid .get() in addLayout

## Bugs
* [FIX] nexrad crash with ConcurrentModificationException in NexradRender: data.wpcFrontBuffersList.forEach {
* [FIX] nexrad with cities, zoom in on location and then long press to current radar - text objects don't refresh
* [FIX] location dot on main screen sometimes shows as black (only on emulator API27?)
* [FIX] USAlerts state count is not accurate
* [FIX] chromeOS: text size for observations in nexrad
* [FIX] storm reports - having location follow gps breaks the location marker
* [FIX] SPC HREF radar stuff

## Features
* [ADD] moved rarely used settings to advanced area
* [ADD] more granular downloads for widgets "WIDGETS_ENABLED"
* [FIX] separate the cc/7day notif timer from the widget download timer
* [ADD] UtilityWidget.uriShareAndGenerate try some new suggested code for grant perms on fileprovider
* [ADD] debug option with circular log for downloads
* [REF] migrate all to Future* (BackgroundFetch)

## Deprecations
* [FIX] onStop? (onBackPressedDispatcher see SettingsUI)onBackPressed deprecated
  https://stackoverflow.com/questions/72634225/onbackpressed-deprecated-what-is-the-alternative
  wX
* [FIX] UtilityWidget.kt: (56, 46): 'resolveActivity(Intent, Int): ResolveInfo?' is deprecated.
* [FIX] Utility.kt: (85, 46): 'getPackageInfo(String, Int): PackageInfo!' is deprecated.
  https://stackoverflow.com/questions/52977079/android-sdk-28-versioncode-in-packageinfo-has-been-deprecated
* [FIX] SettingsNotificationsActivity.kt: (146, 30): 'getParcelableExtra(String!): T?' is deprecated. (and ColorPicker, OpacityBary, SVBar, ValueBar, SaturationBar TelecineService)
  https://stackoverflow.com/questions/73019160/android-getparcelableextra-deprecated
* [FIX] NHCStorm 'getSerializableExtra(String!): Serializable?' is deprecated.
  https://stackoverflow.com/questions/72571804/getserializableextra-deprecated-what-is-the-alternative
* [FIX] WXGLRadarActivity.kt: (441, 22): onStatusChanged deprecated? (also WXGLRadarActivityMultiPane.kt: (497, 22): )
  https://stackoverflow.com/questions/71918743/android-locationlistener-onstatuschanged-deprecated-what-can-replace-it
* [ADD] 'getter for defaultDisplay: Display!' is deprecated. Deprecated in Java
* [ADD] 'getMetrics(DisplayMetrics!): Unit' is deprecated. Deprecated in Java
* [REF] (WorkManager) IntentService is deprecated (AudioService* and others) https://stackoverflow.com/questions/62138507/intentservice-is-deprecated-how-do-i-replace-it-with-jobintentservice
* [ADD] handle deprecations in UtilityUI https://stackoverflow.com/questions/62577645/android-view-view-systemuivisibility-deprecated-what-is-the-replacement
* [FIX] deprecated startActivityForResult onActivityResult (see example in SettingsNotificationsActivity.kt)

## User Requests
* [ADD] user request for metar homescreen widget
* [ADD] user request for dawn/dusk, look to migrate to: https://github.com/phototime/solarized-android
* [ADD] user request for multiple nexrad widgets of different sites (products?)
* [ADD] user request for no county lines in GOES
* [ADD] multiple users request import/export of settings