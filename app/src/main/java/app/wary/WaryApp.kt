package app.wary

import android.app.Application
import android.content.Context
import app.wary.work.AlertScheduler
import app.wary.work.Notifications
import kotlinx.coroutines.launch

class WaryApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifications.createChannels(this)
        container.appScope.launch { AlertScheduler.ensureScheduled(this@WaryApp) }
    }
}

val Context.container: AppContainer get() = (applicationContext as WaryApp).container
