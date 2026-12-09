package id.coachlari.phone

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import id.coachlari.core.RouteFix
import id.coachlari.core.simulatedRoute
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

@SuppressLint("MissingPermission") // WorkoutService checks precise location before collecting this flow.
fun phoneLocation(context: Context): Flow<RouteFix> = if (BuildConfig.DEMO) simulatedRoute() else callbackFlow {
    val provider = LocationServices.getFusedLocationProviderClient(context)
    val listener = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            for (location in result.locations) if (location.hasAccuracy()) {
                trySend(RouteFix(location.latitude, location.longitude, location.accuracy.toDouble(),
                    location.elapsedRealtimeNanos / 1_000_000))
            }
        }
    }
    val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000)
        .setMinUpdateIntervalMillis(5_000)
        .setMaxUpdateAgeMillis(0)
        .build()
    provider.requestLocationUpdates(request, listener, Looper.getMainLooper())
        .addOnFailureListener { close() }
    awaitClose { provider.removeLocationUpdates(listener) }
}
