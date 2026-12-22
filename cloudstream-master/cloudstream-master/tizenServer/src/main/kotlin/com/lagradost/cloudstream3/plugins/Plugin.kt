package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources

/**
 * JVM shim for Android's `com.lagradost.cloudstream3.plugins.Plugin` so `.cs3`
 * extensions that override `load(context: Context)` can be loaded on JVM.
 */
abstract class Plugin : BasePlugin() {
    @Throws(Throwable::class)
    open fun load(context: Context) {
        load()
    }

    var resources: Resources? = null
    var openSettings: ((context: Context) -> Unit)? = null
}
