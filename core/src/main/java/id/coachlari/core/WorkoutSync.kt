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
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

private const val PREFIX = "/coach-lari/v2/"
private const val LINK = "${PREFIX}link"
private const val RESULT = "${PREFIX}result/"
private const val ACK = "${PREFIX}ack/"
private const val PURGE = "${PREFIX}purge/"
private const val MAX_BODY = 300_000
private val uidPattern = Regex("[a-zA-Z0-9_-]{1,128}")

@Serializable
data class WatchLink(
    val uid: String?,
    val watchNode: String,
    val revision: Long,
    val selection: TemplateSelection,
    val sender: String? = null,
)

@Serializable
private data class Receipt(val uid: String, val runId: String, val watchNode: String)
@Serializable
private data class PurgeNotice(val uid: String, val watchNode: String)
@Serializable
private data class WatchRun(val phoneNode: String, val packet: RunPacket)

@Singleton
class WearTransport @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: WorkoutStore,
    private val ledger: RunLedger,
    private val environment: WorkoutEnvironment,
) {
    private val client get() = Wearable.getDataClient(context)
    private val nodes get() = Wearable.getNodeClient(context)

    suspend fun connectedWatches(): List<Pair<String, String>> =
        nodes.connectedNodes.await().map { it.id to it.displayName }

    suspend fun reconcile() {
        val local = nodes.localNode.await().id
        val items = client.getDataItems("wear://*$PREFIX".toUri(), DataClient.FILTER_PREFIX).await()
        try {
            for (item in items) if (item.uri.path == LINK) receive(item, local)
            for (item in items) if (item.uri.path != LINK) receive(item, local)
        } finally {
            items.release()
        }
        val state = store.current()
        when (environment.device) {
            WorkoutDevice.PHONE -> {
                state.pairedNodeId?.let { target ->
                    val uid = state.ownerUid?.takeIf { it == state.pairedUid && it == environment.signedInUid() }
                    publish(LINK, body(WatchLink(uid, target, state.linkRevision, state.forOwner().selection)))
                }
                for (uid in state.purgeRequests) {
                    state.targetsByOwner[uid]?.let { publish(PURGE + uid, body(PurgeNotice(uid, it))) }
                }
            }
            WorkoutDevice.WATCH -> {
                val uid = state.ownerUid ?: return
                val phone = state.watchLink?.sender ?: return
                for (row in ledger.dao.queued(uid, 100)) {
                    if (store.current().ownerUid != uid) return
                    val packet = ledger.packet(row)
                    if (packet.validFinal()) publish("$RESULT$uid/${row.id}", body(WatchRun(phone, packet)))
                }
            }
        }
    }

    suspend fun receive(item: DataItem, knownLocalNode: String? = null) {
        val localNode = knownLocalNode ?: nodes.localNode.await().id
        val path = item.uri.path ?: return
        val sender = item.uri.host?.takeIf { it != localNode } ?: return
        try {
            val data = read(item) ?: return
            when (environment.device) {
                WorkoutDevice.PHONE -> {
                    if (!path.startsWith(RESULT)) return
                    val incoming = workoutJson.decodeFromString<WatchRun>(data)
                    val packet = incoming.packet
                    val uid = packet.run.ownerUid?.takeIf(uidPattern::matches) ?: return
                    val state = store.current()
                    if (incoming.phoneNode != localNode || uid != state.ownerUid ||
                        uid != state.pairedUid || sender != state.pairedNodeId ||
                        uid != environment.signedInUid() || path != "$RESULT$uid/${packet.run.id}" ||
                        packet.run.device != WorkoutDevice.WATCH || !packet.validFinal()) return
                    if (!ledger.stage(packet.run, packet.encodedSegments)) return
                    store.rememberResult(packet.run)
                    publish("$ACK$uid/${packet.run.id}", body(Receipt(uid, packet.run.id, sender)))
                    environment.resultReady()
                }
                WorkoutDevice.WATCH -> {
                    when {
                        path == LINK -> {
                            val link = workoutJson.decodeFromString<WatchLink>(data)
                            if (link.watchNode == localNode && (link.uid == null || uidPattern.matches(link.uid))) {
                                store.applyWatchLink(link, sender)
                            }
                        }
                        path.startsWith(ACK) -> {
                            val receipt = workoutJson.decodeFromString<Receipt>(data)
                            val state = store.current()
                            if (receipt.watchNode == localNode && sender == state.watchLink?.sender &&
                                receipt.uid == state.ownerUid && path == "$ACK${receipt.uid}/${receipt.runId}") {
                                ledger.ack(receipt.uid, receipt.runId)
                                client.deleteDataItems("wear://$localNode$RESULT${receipt.uid}/${receipt.runId}".toUri()).await()
                                if (ledger.dao.queued(receipt.uid, 1).isNotEmpty()) WorkoutSync.enqueue(context)
                            }
                        }
                        path.startsWith(PURGE) -> {
                            val notice = workoutJson.decodeFromString<PurgeNotice>(data)
                            if (notice.watchNode == localNode && path == PURGE + notice.uid &&
                                uidPattern.matches(notice.uid) && sender == store.current().watchLink?.sender) {
                                store.purge(notice.uid, notifyWatch = false)
                                client.deleteDataItems(
                                    "wear://$localNode$RESULT${notice.uid}/".toUri(), DataClient.FILTER_PREFIX,
                                ).await()
                            }
                        }
                    }
                }
            }
        } catch (_: SerializationException) {
            Log.w("CoachLari", "Format data jam tidak dikenal")
        } catch (_: IllegalArgumentException) {
            Log.w("CoachLari", "Paket data jam tidak valid")
        }
    }

    private inline fun <reified T> body(value: T) = workoutJson.encodeToString(value).encodeToByteArray()

    private suspend fun publish(path: String, bytes: ByteArray) {
        if (bytes.size > MAX_BODY) throw IOException("Ukuran paket jam melebihi batas")
        val request = PutDataMapRequest.create(path)
        if (bytes.size <= 48_000) request.dataMap.putByteArray("body", bytes)
        else request.dataMap.putAsset("asset", Asset.createFromBytes(bytes))
        client.putDataItem(request.asPutDataRequest().setUrgent()).await()
    }

    private suspend fun read(item: DataItem): String? {
        val map = DataMapItem.fromDataItem(item).dataMap
        map.getByteArray("body")?.let { return it.takeIf { bytes -> bytes.size <= MAX_BODY }?.decodeToString() }
        val asset = map.getAsset("asset") ?: return null
        return client.getFdForAsset(asset).await().inputStream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > MAX_BODY) return null
                output.write(buffer, 0, count)
            }
            output.toByteArray().decodeToString()
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WorkoutSyncDependencies { fun transport(): WearTransport }

class WorkoutSync(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        EntryPointAccessors.fromApplication(applicationContext, WorkoutSyncDependencies::class.java)
            .transport().reconcile()
        Result.success()
    } catch (_: ApiException) {
        if (runAttemptCount >= 6) Result.failure() else Result.retry()
    } catch (_: IOException) {
        Result.retry()
    }

    companion object {
        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "coach-lari-data-layer-v2", ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<WorkoutSync>().build(),
            )
        }
    }
}

@AndroidEntryPoint
class WorkoutDataListener : WearableListenerService() {
    @Inject lateinit var transport: WearTransport

    override fun onDataChanged(events: DataEventBuffer) {
        runBlocking(Dispatchers.IO) {
            try {
                for (event in events) if (event.type == DataEvent.TYPE_CHANGED) transport.receive(event.dataItem)
            } catch (_: ApiException) {
                WorkoutSync.enqueue(applicationContext)
            } catch (_: IOException) {
                WorkoutSync.enqueue(applicationContext)
            }
        }
    }

    override fun onPeerConnected(peer: com.google.android.gms.wearable.Node) {
        WorkoutSync.enqueue(applicationContext)
    }
}
