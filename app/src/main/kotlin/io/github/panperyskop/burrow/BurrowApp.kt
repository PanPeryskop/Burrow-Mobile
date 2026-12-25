package io.github.panperyskop.burrow

import android.app.Application
import io.github.panperyskop.burrow.data.Core
import io.github.panperyskop.burrow.work.Notices
import io.github.panperyskop.burrow.work.Watchman

class BurrowApp : Application() {
    lateinit var core: Core
        private set

    override fun onCreate() {
        super.onCreate()
        Notices.prepare(this)
        core = Core(this)
        Watchman.follow(this, core)
    }
}
