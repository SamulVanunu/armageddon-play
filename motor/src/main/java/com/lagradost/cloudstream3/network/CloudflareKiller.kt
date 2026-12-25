package com.lagradost.cloudstream3.network

import okhttp3.Headers
import okhttp3.Headers.Companion.toHeaders
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Eklentiler bu sınıfı adıyla arar. Armageddon Play sitelerin insan doğrulamasını aşmaz;
 * istek olduğu gibi gönderilir, korumalı siteler yanıt vermeyebilir.
 */
class CloudflareKiller : Interceptor {
    val savedCookies: MutableMap<String, Map<String, String>> = mutableMapOf()
    fun getCookieHeaders(url: String): Headers = emptyMap<String, String>().toHeaders()
    override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(chain.request())
    companion object {
        const val TAG = "CloudflareKiller"
        fun parseCookieMap(cookie: String): Map<String, String> = cookie.split(";").associate { val s = it.split("="); (s.getOrNull(0)?.trim() ?: "") to (s.getOrNull(1)?.trim() ?: "") }.filter { it.key.isNotBlank() && it.value.isNotBlank() }
    }
}
