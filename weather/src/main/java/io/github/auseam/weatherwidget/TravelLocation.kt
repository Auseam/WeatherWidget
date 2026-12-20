package io.github.auseam.weatherwidget

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.cos
import kotlin.math.hypot

internal object TravelLocation {
    fun hasForeground(context: Context) = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

    fun allowed(context: Context) = hasForeground(context) &&
        context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    internal fun usable(fix: Location, elapsed: Long): Boolean =
        fix.hasAccuracy() && fix.accuracy in 0f..10000f &&
            elapsed - fix.elapsedRealtimeNanos in 0..TimeUnit.MINUTES.toNanos(15)

    // Called by the serialized refresh worker. The listener is removed on every exit.
    @SuppressLint("MissingPermission")
    private fun current(context: Context): Location? {
        if (!allowed(context)) return null
        val manager = context.getSystemService(LocationManager::class.java)
        if (!manager.isLocationEnabled) return null
        val providers = manager.getProviders(true).filter { it == LocationManager.NETWORK_PROVIDER || it == "fused" }
        val now = SystemClock.elapsedRealtimeNanos()
        val cached = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .filter { usable(it, now) }.maxByOrNull { it.elapsedRealtimeNanos }
        if (cached != null) return cached
        val ready = CountDownLatch(1)
        val result = AtomicReference<Location?>()
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (usable(location, SystemClock.elapsedRealtimeNanos())) {
                    result.compareAndSet(null, location)
                    ready.countDown()
                }
            }
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
            @Deprecated("Deprecated in Android")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        try {
            val listening = providers.map { provider -> runCatching {
                manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
            }.isSuccess }.any { it }
            if (listening) ready.await(18, TimeUnit.SECONDS)
            return result.get()
        } finally {
            manager.removeUpdates(listener)
        }
    }

    private fun distanceKm(city: City, lat: Double, lon: Double) =
        111.2 * hypot(city.latitude - lat, (city.longitude - lon) * cos(Math.toRadians(lat)))

    internal fun match(stations: List<City>, lat: Double, lon: Double, name: String?): City? {
        val candidates = if (name == null) stations else stations.filter {
            it.label.substringBefore(" · ").removeSuffix("市") == name ||
                (name in setOf("北京", "天津", "上海", "重庆", "香港", "澳门") &&
                    it.label.substringAfter(" · ").substringBefore(" · ").removeSuffix("市") == name)
        }
        return candidates.minByOrNull { distanceKm(it, lat, lon) }
            ?.takeIf { distanceKm(it, lat, lon) <= if (name == null) 30.0 else 85.0 }
    }

    @Suppress("DEPRECATION")
    private fun address(context: Context, lat: Double, lon: Double): Address? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.SIMPLIFIED_CHINESE)
        if (Build.VERSION.SDK_INT < 33) return geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
        return modernAddress(geocoder, lat, lon)
    }

    @androidx.annotation.RequiresApi(33)
    private fun modernAddress(geocoder: Geocoder, lat: Double, lon: Double): Address? {
        val ready = CountDownLatch(1)
        val result = AtomicReference<Address?>()
        geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
            override fun onGeocode(addresses: MutableList<Address>) {
                result.set(addresses.firstOrNull())
                ready.countDown()
            }
            override fun onError(errorMessage: String?) { ready.countDown() }
        })
        ready.await(5, TimeUnit.SECONDS)
        return result.get()
    }

    fun city(context: Context): City? {
        val fix = current(context) ?: return null
        val lat = fix.latitude
        val lon = fix.longitude
        val address = try { address(context, lat, lon) } catch (_: java.io.IOException) { null }
            catch (_: IllegalStateException) { null }
        if (!address?.countryCode.isNullOrBlank() && address?.countryCode !in setOf("CN","HK","MO","TW")) return null
        val name = address?.locality?.trim()?.removeSuffix("市")?.takeIf { it.isNotBlank() }
        val stations = context.resources.openRawResource(R.raw.cma_station_centres).bufferedReader().useLines { rows ->
            rows.map {
                val (id, city, province, latitude, longitude) = it.split('	')
                City(-id.toLong(), "$city · $province", latitude.toDouble(), longitude.toDouble())
            }.toList()
        }
        match(stations, lat, lon, name)?.let { return it }
        if (name == null) return null
        return match(OpenMeteo.search(name), lat, lon, name)
    }
}
