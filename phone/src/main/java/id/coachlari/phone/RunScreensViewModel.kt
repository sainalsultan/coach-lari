package id.coachlari.phone

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import id.coachlari.core.Polyline
import id.coachlari.core.RunLedger
import id.coachlari.core.RouteStatus
import id.coachlari.core.WearTransport
import id.coachlari.core.WorkoutStore
import id.coachlari.core.WorkoutSync
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

@HiltViewModel
class RunScreensViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ledger: RunLedger,
    private val cloud: PhoneCloud,
    private val store: WorkoutStore,
    private val transport: WearTransport,
) : ViewModel() {
    val identity = cloud.identity
    val available get() = cloud.available
    private val mutableBusy = MutableStateFlow(false)
    val busy = mutableBusy.asStateFlow()
    private val mutableStatus = MutableStateFlow<String?>(null)
    val status = mutableStatus.asStateFlow()
    private val mutableNodes = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val nodes = mutableNodes.asStateFlow()

    fun days(uid: String?, month: YearMonth) = ledger.dao.days(
        uid.orEmpty(), month.atDay(1).toString(), month.plusMonths(1).atDay(1).toString(),
    )

    fun sessions(uid: String?, day: LocalDate, limit: Int) = ledger.dao.day(uid.orEmpty(), day.toString(), limit)

    fun run(uid: String?, id: String) = ledger.dao.observeRun(uid.orEmpty(), id)

    fun segments(uid: String?, id: String) = ledger.dao.observeRoute(uid.orEmpty(), id).map { route ->
        if (route == null) emptyList() else
            Json.decodeFromString<List<String>>(route.json).map { Polyline.decode(it) }
    }

    fun refreshMonth(uid: String?, month: YearMonth) {
        if (uid != null) viewModelScope.launch {
            try {
                cloud.loadMonth(uid, month)
                cloud.enqueue()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Room remains the source for history when the emulator or network is unavailable.
            }
        }
    }

    fun refreshRoute(uid: String?, id: String) {
        if (uid != null) viewModelScope.launch {
            try {
                val row = ledger.dao.find(id)
                if (row?.owner == uid && row.result().routeStatus != RouteStatus.NONE) cloud.loadRoute(uid, id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // The detail still displays the cached summary.
            }
        }
    }

    fun googleLogin(activity: Context) = action("Google Login belum berhasil. Periksa konfigurasi staging dan koneksi.") {
        cloud.googleLogin(activity)
    }

    fun demoLogin(account: Char) = action("Emulator Auth belum dapat dijangkau. Periksa alamat host dan port 9099.") {
        cloud.demoLogin(account)
    }

    fun signOut(activity: Context) = action("Tidak bisa menutup sesi akun sepenuhnya.") { cloud.signOut(activity) }

    fun deleteAccount(activity: Context) = action("Penghapusan belum terkonfirmasi. Periksa koneksi, masuk ulang, dan coba lagi.") {
        cloud.deleteAccount(activity)
        mutableStatus.value = "Akun dan data latihan telah dihapus."
    }

    fun findWatches() = action("Tidak bisa membaca jam yang terhubung.") {
        mutableNodes.value = transport.connectedWatches()
        if (mutableNodes.value.isEmpty()) mutableStatus.value = "Belum ada jam Wear OS yang terhubung."
    }

    fun pair(node: String) = action("Jam belum dapat dihubungkan.") {
        val uid = requireNotNull(cloud.signedInUid())
        store.pair(node, uid)
        WorkoutSync.enqueue(context)
        mutableStatus.value = "Profil akan dikirim ke jam saat koneksi tersedia."
    }

    fun retrySync() = action("Antrean sinkronisasi belum dapat dijadwalkan.") {
        cloud.enqueue()
        WorkoutSync.enqueue(context)
        mutableStatus.value = "Antrean sinkronisasi dijadwalkan."
    }

    private fun action(failure: String, block: suspend () -> Unit) {
        if (mutableBusy.value) return
        mutableBusy.value = true
        viewModelScope.launch {
            mutableStatus.value = null
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableStatus.value = failure
            } finally {
                mutableBusy.value = false
            }
        }
    }
}
