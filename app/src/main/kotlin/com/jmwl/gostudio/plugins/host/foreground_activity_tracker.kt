package com.jmwl.gostudio.plugins.host

import android.app.Activity
import android.app.Application
import android.os.Bundle

object foreground_activity_tracker {

    @Volatile
    private var resumed: Activity? = null
    private val registered = java.util.concurrent.atomic.AtomicBoolean(false)
    private val resume_listeners = java.util.concurrent.CopyOnWriteArrayList<(Activity) -> Unit>()

    fun register(application: Application) {
        if (!registered.compareAndSet(false, true)) return
        resume_listeners += { next_resume_actions.fire() }
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumed = activity
                for (listener in resume_listeners) listener(activity)
            }

            override fun onActivityPaused(activity: Activity) {
                if (resumed === activity) resumed = null
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {
                if (resumed === activity) resumed = null
            }
        })
    }

    fun current_activity(): Activity? = resumed
}
