package ec.gob.cnel.medidores.domain

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper

data class GpsPoint(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
)

object LocationHelper {
    @SuppressLint("MissingPermission")
    fun getBestLastKnownLocation(context: Context): GpsPoint? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (best == null || (loc.accuracy > 0 && (best.accuracy <= 0 || loc.accuracy < best.accuracy))) best = loc
        }
        return best?.let { GpsPoint(it.latitude, it.longitude, it.accuracy.takeIf { a -> a > 0 }) }
    }

    @SuppressLint("MissingPermission")
    fun startLocationUpdates(context: Context, onLocation: (GpsPoint) -> Unit): () -> Unit {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return {}
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                onLocation(GpsPoint(location.latitude, location.longitude, location.accuracy.takeIf { it > 0 }))
            }
        }
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { provider ->
            runCatching {
                if (lm.isProviderEnabled(provider)) {
                    lm.requestLocationUpdates(provider, 1500L, 0f, listener, Looper.getMainLooper())
                }
            }
        }
        return { runCatching { lm.removeUpdates(listener) } }
    }
}
