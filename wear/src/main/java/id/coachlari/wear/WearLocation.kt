package id.coachlari.wear

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.clearUpdateCallback
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.LocationAccuracy
import androidx.health.services.client.data.LocationAvailability
import androidx.health.services.client.endExercise
import androidx.health.services.client.getCapabilities
import androidx.health.services.client.getCurrentExerciseInfo
import androidx.health.services.client.startExercise
import id.coachlari.core.RouteFix
import id.coachlari.core.simulatedRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@SuppressLint("MissingPermission") // Precise location is checked by WorkoutService before reaching this flow.
fun wearLocation(context: Context): Flow<RouteFix> = if (BuildConfig.DEMO) simulatedRoute() else callbackFlow {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) {
        close()
        return@callbackFlow
    }
    val client = HealthServices.getClient(context).exerciseClient
    val type = ExerciseType.RUNNING
    val callback = object : ExerciseUpdateCallback {
        private var localGnss = false
        override fun onRegistered() = Unit
        override fun onRegistrationFailed(throwable: Throwable) { close() }
        override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit
        override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) {
            if (dataType != DataType.LOCATION || availability !is LocationAvailability) return
            val standalone = availability == LocationAvailability.ACQUIRED_UNTETHERED
            if (localGnss && !standalone) {
                trySend(RouteFix(0.0, 0.0, Double.NaN, SystemClock.elapsedRealtime()))
            }
            localGnss = standalone
        }
        override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
            if (!localGnss) return
            for (point in update.latestMetrics.getData(DataType.LOCATION).sortedBy { it.timeDurationFromBoot }) {
                val accuracy = (point.accuracy as? LocationAccuracy)?.horizontalPositionErrorMeters ?: Double.NaN
                trySend(RouteFix(point.value.latitude, point.value.longitude, accuracy, point.timeDurationFromBoot.toMillis()))
            }
        }
    }
    var registered = false
    var starting = false
    try {
        val capability = client.getCapabilities().typeToCapabilities[type]
        if (capability?.supportedDataTypes?.contains(DataType.LOCATION) != true) {
            close()
            return@callbackFlow
        }
        // Health Services only lets the app that owns an exercise end it.
        // If another app owns it this call fails and Coach Lari keeps its timer-only session.
        if (client.getCurrentExerciseInfo().exerciseType != ExerciseType.UNKNOWN) client.endExercise()
        if (client.getCurrentExerciseInfo().exerciseType != ExerciseType.UNKNOWN) {
            close()
            return@callbackFlow
        }
        client.setUpdateCallback(callback)
        registered = true
        starting = true
        client.startExercise(ExerciseConfig(type, setOf(DataType.LOCATION), false, true))
        awaitClose()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        close()
    } finally {
        withContext(NonCancellable) {
            withTimeoutOrNull(2_000) {
                if (starting) runCatching { client.endExercise() }
            }
            withTimeoutOrNull(1_000) {
                if (registered) runCatching { client.clearUpdateCallback(callback) }
            }
        }
    }
}
