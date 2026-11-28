package app.setlist

import android.app.Application

class SetlistApp : Application() {
    /** The app's object graph. Tests may replace it before an activity starts. */
    lateinit var container: AppContainer

    /** True while an activity of this app is resumed, that is, the app is in the foreground. */
    @Volatile
    var activityResumed: Boolean = false

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.onAppStart()
    }
}
