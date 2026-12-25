package com.armageddon.play.play

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.armageddon.play.App

/** Uyku zamanlayıcısı: süre dolunca hem müziği hem videoyu durdurur. */
class Sleep(private val app: App) {
    private val h = Handler(Looper.getMainLooper())
    var until by mutableLongStateOf(0L); private set
    var endOfVideo by mutableStateOf(false); private set
    val on get() = until > 0 || endOfVideo
    private val fire = Runnable { app.engine.pause(); app.music.pause(); until = 0 }
    fun set(min: Int) { cancel(); until = SystemClock.elapsedRealtime() + min * 60_000L; h.postDelayed(fire, min * 60_000L) }
    fun atEnd() { cancel(); endOfVideo = true }
    fun cancel() { h.removeCallbacks(fire); until = 0; endOfVideo = false }
    fun left() = (until - SystemClock.elapsedRealtime()).coerceAtLeast(0)
}
