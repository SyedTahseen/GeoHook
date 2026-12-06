package io.github.syedtahseen.geohook.utils

import java.net.HttpURLConnection
import java.net.URL

object Http {
    const val USER_AGENT = "GeoHook"
    const val DEFAULT_CONNECT_TIMEOUT_MS = 6000
    const val DEFAULT_READ_TIMEOUT_MS = 8000

    inline fun <T> open(
        url: String,
        connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
        block: (HttpURLConnection) -> T,
    ): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.setRequestProperty("User-Agent", USER_AGENT)
            return block(connection)
        } finally {
            connection.disconnect()
        }
    }

    fun HttpURLConnection.readBody(): String = inputStream.bufferedReader().use { it.readText() }
}
