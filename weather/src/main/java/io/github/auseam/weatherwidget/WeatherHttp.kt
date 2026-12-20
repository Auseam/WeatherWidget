package io.github.auseam.weatherwidget

import java.net.URI
import javax.net.ssl.HttpsURLConnection

internal object WeatherHttp {
    fun get(url: String): String {
        val connection = URI.create(url).toURL().openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 12_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "WeatherWidget/1.3.0")
            if (connection.responseCode != 200) throw IllegalStateException("Weather HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
