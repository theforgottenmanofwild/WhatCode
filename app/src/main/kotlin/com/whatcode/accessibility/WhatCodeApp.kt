package com.whatcode.accessibility

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import com.whatcode.CrashReport

/** Watches every screen of the app, so that its touch targets are large enough. */
class WhatCodeApp : Application() {
    // Before anything else of the app, so that a crash while it is starting is reported too.
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        CrashReport.install(base)
    }

    override fun onCreate() {
        super.onCreate()
        // The process that shows a report has a colon in its name; only the app's own process looks for one.
        if (Build.VERSION.SDK_INT < 28 || getProcessName() == packageName) CrashReport.showLastExit(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = TouchTargets.watch(activity.window.decorView)
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
