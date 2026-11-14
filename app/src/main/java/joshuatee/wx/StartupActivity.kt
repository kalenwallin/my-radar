package joshuatee.wx

import android.os.Bundle
import android.app.Activity
import joshuatee.wx.notifications.UtilityWXJobService
import joshuatee.wx.objects.Route
import joshuatee.wx.radar.SimpleRadarActivity

class StartupActivity : Activity() {

    //
    // This activity is the first activity started when the app starts.
    // It's job is to start the background service that handles notifications
    // and start the initial activity: the simple radar (the full app is in its menu)
    //
    // This occurs after MyApplication.onCreate is run (Application class)
    //

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UtilityWXJobService.startService(this)
        Route(this, SimpleRadarActivity::class.java)
        finish()
    }
}
