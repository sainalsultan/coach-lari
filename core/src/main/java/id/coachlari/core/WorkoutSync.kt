package id.coachlari.core

import android.content.Context
import android.util.Log
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.SerializationException

private const val PREFIX = "/coach-lari/v1/"
private const val TEMPLATE_PATH = "${PREFIX}template"
private const val RESULT_PREFIX = "${PREFIX}result/"

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WorkoutSyncDependencies {
    fun store(): WorkoutStore
    fun environment(): WorkoutEnvironment
}

class WorkoutSync(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val dependencies = EntryPointAccessors.fromApplication(
            applicationContext, WorkoutSyncDependencies::class.java,
        )
        val store = dependencies.store()
        val device = dependencies.environment().device
        val client = Wearable.getDataClient(applicationContext)
        return try {
            val items = client.getDataItems("wear://*$PREFIX".toUri(), DataClient.FILTER_PREFIX).await()
            try {
                for (item in items) importItem(store, device, item)
            } finally {
                items.release()
            }
            val state = store.current()
            when (device) {
                WorkoutDevice.PHONE -> {
                    if (state.selection.revision > 0) {
                        client.publish(TEMPLATE_PATH, workoutJson.encodeToString(state.selection))
                    }
                }
                WorkoutDevice.WATCH -> {
                    state.results.values
                        .filter { it.revision > (state.publishedResults[it.id] ?: -1) }
                        .forEach { result ->
                            client.publish(RESULT_PREFIX + result.id, workoutJson.encodeToString(result))
                            store.markPublished(result)
                        }
                }
            }
            Result.success()
        } catch (_: ApiException) {
            if (runAttemptCount >= 5) Result.failure() else Result.retry()
        } catch (_: IOException) {
            Result.retry()
        }
    }

    private suspend fun DataClient.publish(path: String, payload: String) {
        putDataItem(PutDataRequest.create(path).setData(payload.encodeToByteArray()).setUrgent()).await()
    }

    companion object {
        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "coach-lari-data-layer",
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<WorkoutSync>().build(),
            )
        }
    }
}

@AndroidEntryPoint
class WorkoutDataListener : WearableListenerService() {
    @Inject lateinit var store: WorkoutStore
    @Inject lateinit var environment: WorkoutEnvironment

    override fun onDataChanged(events: DataEventBuffer) {
        runBlocking(Dispatchers.IO) {
            try {
                for (event in events) {
                    if (event.type == DataEvent.TYPE_CHANGED) importItem(store, environment.device, event.dataItem)
                }
            } catch (error: IOException) {
                Log.w("CoachLari", "Sinkronisasi tertunda", error)
                WorkoutSync.enqueue(applicationContext)
            }
        }
    }
}

private suspend fun importItem(store: WorkoutStore, device: WorkoutDevice, item: DataItem) {
    val path = item.uri.path ?: return
    val bytes = item.data?.takeIf { it.size <= 4_096 } ?: return
    val payload = bytes.decodeToString()
    try {
        when {
            device == WorkoutDevice.WATCH && path == TEMPLATE_PATH -> {
                val selection = workoutJson.decodeFromString<TemplateSelection>(payload)
                store.importSelection(selection)
            }
            device == WorkoutDevice.PHONE && path.startsWith(RESULT_PREFIX) -> {
                val result = workoutJson.decodeFromString<WorkoutResult>(payload)
                val canonicalId = UUID.fromString(result.id).toString()
                if (canonicalId == result.id && path == RESULT_PREFIX + result.id &&
                    result.device == WorkoutDevice.WATCH &&
                    result.startedAt > 0 && result.endedAt >= result.startedAt &&
                    result.activeMs in 0..WORKOUT_LENGTH_MS &&
                    (result.status != WorkoutStatus.COMPLETE || result.activeMs == WORKOUT_LENGTH_MS)
                ) {
                    store.importResult(result)
                }
            }
        }
    } catch (_: SerializationException) {
        Log.w("CoachLari", "Format sinkronisasi tidak didukung")
    } catch (_: IllegalArgumentException) {
        Log.w("CoachLari", "ID sinkronisasi tidak valid")
    }
}
