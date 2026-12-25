package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources
import com.lagradost.cloudstream3.actions.VideoClickAction

/** CloudStream uygulamasındaki sınıfın karşılığı; eklentiler bundan türer. */
abstract class Plugin : BasePlugin() {
    @Throws(Throwable::class)
    open fun load(context: Context) { load() }

    /** Videoyu başka uygulamada açma gibi eylemler burada kullanılmaz. */
    fun registerVideoClickAction(element: VideoClickAction) { element.sourcePlugin = filename }

    var resources: Resources? = null
    var openSettings: ((context: Context) -> Unit)? = null
}
