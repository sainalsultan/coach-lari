package id.coachlari.core

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

interface WorkoutEnvironment {
    val activity: Class<out Activity>
    val device: WorkoutDevice
    suspend fun started(workout: ActiveWorkout) = Unit
    fun cue(kind: PhaseKind)
    fun silence()
    fun decorateNotification(
        builder: NotificationCompat.Builder,
        id: Int,
        title: String,
        open: PendingIntent,
    ) = Unit
}

@PublishedApi
internal val workoutJson = Json { ignoreUnknownKeys = true }

inline fun <reified T> jsonSerializer(default: T): Serializer<T> =
    object : Serializer<T> {
        override val defaultValue: T = default

        override suspend fun readFrom(input: InputStream): T = try {
            workoutJson.decodeFromString(input.readBytes().decodeToString())
        } catch (error: SerializationException) {
            throw CorruptionException("Data Coach Lari tidak dapat dibaca", error)
        }

        override suspend fun writeTo(t: T, output: OutputStream) {
            output.write(workoutJson.encodeToString(t).encodeToByteArray())
        }
    }

@Singleton
class WorkoutStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val store = DataStoreFactory.create(
        serializer = jsonSerializer(WorkoutData()),
        produceFile = { context.filesDir.resolve("workouts.json") },
    )
    private val processId = UUID.randomUUID().toString()
    private val bootCount get() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    val data = store.data

    suspend fun current(): WorkoutData = data.first()

    suspend fun recover(): WorkoutData = store.updateData { state ->
        val active = state.active ?: return@updateData state
        val rebooted = active.bootCount != bootCount ||
            (active.runningSince ?: 0) > SystemClock.elapsedRealtime()
        val lostRunningProcess = active.runningSince != null && active.processId != processId
        if (rebooted || lostRunningProcess) {
            state.finish(active, active.checkpointMs, WorkoutStatus.INTERRUPTED)
        } else {
            state
        }
    }

    suspend fun start(device: WorkoutDevice, scheduledId: String?, restartId: String?): ActiveWorkout? {
        val id = UUID.randomUUID().toString()
        return store.updateData { state ->
            val interrupted = state.summary?.takeIf {
                it.id == restartId && it.status == WorkoutStatus.INTERRUPTED
            }
            if (state.active != null || (state.pendingSummary != null && interrupted == null) ||
                (restartId != null && interrupted == null)) return@updateData state
            state.copy(
                active = ActiveWorkout(
                    id, interrupted?.template ?: state.selection.template, device, System.currentTimeMillis(), bootCount,
                    processId, SystemClock.elapsedRealtime(), scheduledId = scheduledId,
                ),
                pendingSummary = null,
                results = if (interrupted == null) state.results else
                    state.results + (interrupted.id to interrupted.copy(rating = Rating.SKIPPED)),
            )
        }.active?.takeIf { it.id == id }
    }

    suspend fun pause(): ActiveWorkout? = store.updateData { state ->
        state.copy(active = state.active?.pause(SystemClock.elapsedRealtime()))
    }.active

    suspend fun resume(): ActiveWorkout? = store.updateData { state ->
        val active = state.active
        if (active == null || active.runningSince != null) state
        else state.copy(active = active.copy(runningSince = SystemClock.elapsedRealtime(), processId = processId))
    }.active

    suspend fun checkpoint(id: String, elapsed: Long) = store.updateData { state ->
        val active = state.active
        if (active?.id != id || active.runningSince == null) state
        else state.copy(active = active.copy(checkpointMs = elapsed))
    }

    suspend fun finish(requested: WorkoutStatus) = store.updateData { state ->
        val active = state.active ?: return@updateData state
        val elapsed = active.elapsedAt(SystemClock.elapsedRealtime())
        val status = if (elapsed == WORKOUT_LENGTH_MS) WorkoutStatus.COMPLETE else requested
        state.finish(active, elapsed, status)
    }

    private fun WorkoutData.finish(active: ActiveWorkout, elapsed: Long, status: WorkoutStatus): WorkoutData {
        val result = WorkoutResult(
            active.id, active.template, active.device, active.startedAt,
            System.currentTimeMillis().coerceAtLeast(active.startedAt), elapsed, status,
        )
        return copy(active = null, pendingSummary = result.id, results = results + (result.id to result))
    }

    suspend fun rate(id: String, rating: Rating) = store.updateData { state ->
        val result = state.results[id]
        if (result == null || state.pendingSummary != id) state
        else state.copy(pendingSummary = null, results = state.results + (id to result.copy(rating = rating)))
    }

    suspend fun toggleVoice() = store.updateData { it.copy(voiceEnabled = !it.voiceEnabled) }

    suspend fun resolveRecommendation(id: String, accept: Boolean) = store.updateData { state ->
        if (state.recommendation?.id != id) return@updateData state
        val selection = if (accept) {
            TemplateSelection(Template.LIGHT, maxOf(System.currentTimeMillis(), state.selection.revision + 1))
        } else {
            state.selection
        }
        state.copy(selection = selection, dismissedRecommendation = id)
    }

    suspend fun importSelection(selection: TemplateSelection) = store.updateData { state ->
        if (selection.revision > state.selection.revision) state.copy(selection = selection) else state
    }

    suspend fun importResult(result: WorkoutResult) = store.updateData { state ->
        val saved = state.results[result.id]
        if (saved == null || (saved.revision < result.revision && saved.copy(rating = result.rating) == result)) {
            state.copy(results = state.results + (result.id to result))
        } else {
            state
        }
    }

    suspend fun markPublished(result: WorkoutResult) = store.updateData { state ->
        val published = state.publishedResults[result.id] ?: -1
        if (published >= result.revision) state
        else state.copy(publishedResults = state.publishedResults + (result.id to result.revision))
    }
}
