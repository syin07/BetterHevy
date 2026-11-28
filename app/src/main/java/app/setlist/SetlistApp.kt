package app.setlist

import android.app.Application

class SetlistApp : Application() {
    /** The app's object graph. Tests may replace it before an activity starts. */
    lateinit var container: AppContainer

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.onAppStart()
    }
}
