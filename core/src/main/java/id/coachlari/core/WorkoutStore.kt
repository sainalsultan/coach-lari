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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

interface WorkoutEnvironment {
    val activity: Class<out Activity>
    val device: WorkoutDevice
    suspend fun started(workout: ActiveWorkout) = Unit
    fun signedInUid(): String? = null
    fun fixes(): Flow<RouteFix> = emptyFlow()
    fun locationServiceType(): Int = 0
    fun resultReady() = Unit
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
internal val workoutJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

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
class WorkoutStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ledger: RunLedger,
) {
    private val store = DataStoreFactory.create(
        serializer = jsonSerializer(WorkoutData()),
        produceFile = { context.filesDir.resolve("workouts.json") },
    )
    private val processId = UUID.randomUUID().toString()
    private val bootCount get() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    val data = store.data.map(WorkoutData::forOwner)
    suspend fun current(): WorkoutData = store.data.first()
    suspend fun visible(): WorkoutData = current().forOwner()

    suspend fun recover() {
        val active = current().active
        if (active != null && (active.bootCount != bootCount ||
                (active.runningSince ?: 0) > SystemClock.elapsedRealtime() ||
                (active.runningSince != null && active.processId != processId))) {
            val end = active.runningSince?.plus((active.checkpointMs - active.accumulatedMs).coerceAtLeast(0)) ?: 0
            complete(active.id, active.checkpointMs, end, WorkoutStatus.INTERRUPTED)
        }
        val state = current()
        state.active?.let { ledger.saveActive(it) }
        for (result in state.results.values) {
            val saved = ledger.dao.find(result.id)
            if (saved == null || saved.result().revision < result.revision) {
                val segments = if (saved == null && result.routeStatus != RouteStatus.NONE) {
                    // The timer journal was committed before the Room result. Rebuild from closed spans.
                    val seed = ActiveWorkout(result.id, result.template, result.device, result.startedAt,
                        bootCount, processId, null, ownerUid = result.ownerUid, mode = result.mode)
                    ledger.geometry(seed, 0).segments
                } else null
                ledger.stage(result, segments)
            }
        }
    }

    suspend fun start(device: WorkoutDevice, scheduledId: String?, restartId: String?, mode: WorkoutMode): ActiveWorkout? {
        val id = UUID.randomUUID().toString()
        val updated = store.updateData { state ->
            val current = state.forOwner()
            val prior = current.summary?.takeIf { it.id == restartId && it.status == WorkoutStatus.INTERRUPTED }
            if (state.active != null || (current.summary != null && prior == null) ||
                (restartId != null && prior == null)) return@updateData state

            val uid = state.ownerUid
            if (uid != null && ledger.dao.blocked(uid)) return@updateData state
            state.copy(
                active = ActiveWorkout(id, prior?.template ?: current.selection.template, device,
                    System.currentTimeMillis(), bootCount, processId, SystemClock.elapsedRealtime(),
                    scheduledId = scheduledId, ownerUid = uid, mode = prior?.mode ?: mode),
                pendingSummary = if (uid == null) null else state.pendingSummary,
                pendingByOwner = state.pendingByOwner - uid.orEmpty(),
                results = if (prior == null) state.results else
                    state.results + (prior.id to prior.copy(rating = Rating.SKIPPED)),
            )
        }
        val active = updated.active?.takeIf { it.id == id }
        if (active != null) {
            ledger.saveActive(active)
            restartId?.let { updated.results[it]?.let { result -> ledger.stage(result) } }
        }
        return active
    }

    suspend fun pause(): ActiveWorkout? = store.updateData { state ->
        state.copy(active = state.active?.pause(SystemClock.elapsedRealtime()))
    }.active?.also { ledger.saveActive(it) }

    suspend fun resume(): ActiveWorkout? = store.updateData { state ->
        val active = state.active
        if (active == null || active.runningSince != null || active.ownerUid != state.ownerUid) state
        else state.copy(active = active.copy(runningSince = SystemClock.elapsedRealtime(), processId = processId))
    }.active?.also { ledger.saveActive(it) }

    suspend fun checkpoint(id: String, elapsed: Long) {
        store.updateData { state ->
            val active = state.active
            if (active?.id != id || active.runningSince == null) state
            else state.copy(active = active.copy(checkpointMs = elapsed))
        }.active?.takeIf { it.id == id }?.let { ledger.saveActive(it) }
    }

    suspend fun finish(requested: WorkoutStatus, end: Long = SystemClock.elapsedRealtime()) {
        val active = current().active ?: return
        val elapsed = active.elapsedAt(end)
        val status = if (elapsed == WORKOUT_LENGTH_MS) WorkoutStatus.COMPLETE
            else if (requested == WorkoutStatus.COMPLETE) WorkoutStatus.STOPPED else requested
        val cappedEnd = active.runningSince?.plus((elapsed - active.accumulatedMs).coerceAtLeast(0)) ?: end
        complete(active.id, elapsed, cappedEnd, status)
    }

    private suspend fun complete(id: String, elapsed: Long, end: Long, requested: WorkoutStatus) {
        var completed: WorkoutResult? = null
        var segments: List<String> = emptyList()
        store.updateData { state ->
            val active = state.active?.takeIf { it.id == id } ?: return@updateData state
            if (active.ownerUid != null && ledger.dao.blocked(active.ownerUid)) return@updateData state.copy(active = null)
            ledger.dao.closeWindows(id, end)
            val geometry = ledger.geometry(active, end)
            val status = if (elapsed == WORKOUT_LENGTH_MS) WorkoutStatus.COMPLETE else requested
            val result = WorkoutResult(
                id, active.template, active.device, active.startedAt,
                System.currentTimeMillis().coerceAtLeast(active.startedAt), elapsed, status,
                ownerUid = active.ownerUid, mode = active.mode, zoneId = active.zoneId,
                routeStatus = geometry.status, distanceM = geometry.distanceM,
            )
            completed = result
            segments = geometry.segments
            state.copy(active = null, pendingByOwner = state.pendingByOwner + (active.ownerUid.orEmpty() to id),
                results = state.results + (id to result))
        }
        completed?.let { ledger.stage(current().results[it.id] ?: it, segments) }
    }

    suspend fun rate(id: String, rating: Rating) {
        val updated = store.updateData { state ->
            val result = state.forOwner().summary?.takeIf { it.id == id } ?: return@updateData state
            state.copy(
                pendingSummary = if (state.ownerUid == null) null else state.pendingSummary,
                pendingByOwner = state.pendingByOwner - state.ownerUid.orEmpty(),
                results = state.results + (id to result.copy(rating = rating)),
            )
        }
        updated.results[id]?.takeIf { it.ownerUid == updated.ownerUid }?.let { ledger.stage(it) }
    }

    suspend fun toggleVoice() = store.updateData { it.copy(voiceEnabled = !it.voiceEnabled) }

    suspend fun resolveRecommendation(id: String, accept: Boolean) = store.updateData { state ->
        val own = state.forOwner()
        if (own.recommendation?.id != id) return@updateData state
        val revision = maxOf(System.currentTimeMillis(), state.linkRevision + 1, own.selection.revision + 1)
        val selection = if (accept) TemplateSelection(Template.LIGHT, revision) else own.selection
        val uid = state.ownerUid
        if (uid == null) state.copy(selection = selection, dismissedRecommendation = id)
        else state.copy(
            ownerProfiles = state.ownerProfiles + (uid to OwnerProfile(selection, id)),
            linkRevision = revision,
        )
    }

    suspend fun setPhoneOwner(uid: String?) = store.updateData { state ->
        val next = uid?.takeUnless { ledger.dao.blocked(it) }
        if (state.ownerUid == next) return@updateData state
        state.copy(ownerUid = next, pairedUid = null,
            linkRevision = maxOf(System.currentTimeMillis(), state.linkRevision + 1))
    }

    suspend fun pair(node: String, uid: String) = store.updateData { state ->
        if (state.ownerUid != uid || ledger.dao.blocked(uid)) return@updateData state
        state.copy(pairedNodeId = node, pairedUid = uid, targetsByOwner = state.targetsByOwner + (uid to node),
            linkRevision = maxOf(System.currentTimeMillis(), state.linkRevision + 1))
    }

    suspend fun applyWatchLink(link: WatchLink, sender: String) {
        val updated = store.updateData { state ->
            val existing = state.watchLink
            if (existing != null && link.revision <= existing.revision) return@updateData state
            val uid = link.uid?.takeUnless { ledger.dao.blocked(it) }
            state.copy(
                ownerUid = uid,
                watchLink = link.copy(sender = sender),
                ownerProfiles = if (uid == null) state.ownerProfiles else
                    state.ownerProfiles + (uid to OwnerProfile(link.selection)),
            )
        }
        val active = updated.active
        if (active != null && active.runningSince == null && active.ownerUid != updated.ownerUid) {
            complete(active.id, active.accumulatedMs, 0, WorkoutStatus.INTERRUPTED)
        }
    }

    suspend fun rememberResult(result: WorkoutResult) = store.updateData { state ->
        if ((result.ownerUid != null && ledger.dao.blocked(result.ownerUid)) ||
            !canStoreRun(state.results[result.id], result)) state
        else state.copy(results = state.results + (result.id to result))
    }

    suspend fun purge(uid: String, notifyWatch: Boolean) {
        ledger.purge(uid)
        store.updateData { state ->
            val current = state.ownerUid == uid
            state.copy(
                ownerUid = if (current) null else state.ownerUid,
                active = state.active?.takeUnless { it.ownerUid == uid },
                pairedUid = state.pairedUid?.takeUnless { it == uid },
                pendingByOwner = state.pendingByOwner - uid,
                ownerProfiles = state.ownerProfiles - uid,
                watchLink = state.watchLink?.let { if (it.uid == uid) it.copy(uid = null, selection = TemplateSelection()) else it },
                results = state.results.filterValues { it.ownerUid != uid },
                purgeRequests = if (notifyWatch && uid in state.targetsByOwner) state.purgeRequests + uid else state.purgeRequests,
                linkRevision = maxOf(System.currentTimeMillis(), state.linkRevision + 1),
            )
        }
    }
}
