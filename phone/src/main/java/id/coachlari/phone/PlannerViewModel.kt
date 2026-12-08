package id.coachlari.phone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ScheduleScreenState(val schedule: Schedule, val now: Long, val zone: ZoneId)

@HiltViewModel
class PlannerViewModel @Inject constructor(private val planner: Planner) : ViewModel() {
    private val clock = flow {
        while (true) {
            emit(System.currentTimeMillis() to ZoneId.systemDefault())
            delay(5_000)
        }
    }
    val state = combine(planner.schedule, clock) { schedule, (now, zone) -> ScheduleScreenState(schedule, now, zone) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3_000), null)

    private val mutableError = MutableStateFlow<String?>(null)
    val error = mutableError.asStateFlow()
    private val enabled = MutableStateFlow(false)
    val notificationsEnabled = enabled.asStateFlow()

    fun refresh() = edit {
        enabled.value = planner.notificationsEnabled()
        planner.refresh()
    }

    fun save(days: Map<Int, Int>, done: () -> Unit) = edit {
        planner.save(days)
        done()
    }

    fun move(id: String, dateTime: LocalDateTime, done: () -> Unit) = edit {
        if (planner.move(id, dateTime)) done()
        else mutableError.value = "Pilih waktu yang akan datang untuk sesi yang masih terjadwal."
    }

    fun dismissError() { mutableError.value = null }

    private fun edit(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (_: IOException) {
                mutableError.value = "Jadwal tidak bisa disimpan. Coba lagi."
            }
        }
    }
}
