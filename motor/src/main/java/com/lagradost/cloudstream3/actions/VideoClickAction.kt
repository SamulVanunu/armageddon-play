package com.lagradost.cloudstream3.actions

/** Eklentilerin yüklenebilmesi için boş karşılık. */
abstract class VideoClickAction {
    open val name: String get() = ""
    var sourcePlugin: String? = null
}
