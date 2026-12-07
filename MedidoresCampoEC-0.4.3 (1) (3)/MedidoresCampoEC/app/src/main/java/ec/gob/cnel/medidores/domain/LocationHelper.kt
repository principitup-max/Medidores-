package ec.gob.cnel.medidores.domain

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager

data class GpsPoint(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
)

object LocationHelper {
    @SuppressLint("MissingPermission")
    fun getBestLastKnownLocation(context: Context): GpsPoint? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (best == null || loc.accuracy < best.accuracy) {
                best = loc
            }
        }
        return best?.let { GpsPoint(it.latitude, it.longitude, it.accuracy) }
    }
}
