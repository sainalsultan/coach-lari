package id.coachlari.core

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class WorkoutScreenState(
    val data: WorkoutData,
    val elapsed: Long,
) {
    val countdown: Countdown? get() = data.active?.template?.countdown(elapsed)
}

@HiltViewModel
class WorkoutViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: WorkoutStore,
    private val environment: WorkoutEnvironment,
) : ViewModel() {
    private val mutableError = MutableStateFlow<String?>(null)
    val error = mutableError.asStateFlow()
    private val ticks = flow {
        while (true) {
            emit(SystemClock.elapsedRealtime())
            delay(250)
        }
    }

    val state: StateFlow<WorkoutScreenState?> = combine(store.data, ticks) { data, now ->
        WorkoutScreenState(data, data.active?.elapsedAt(now) ?: 0L)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(3_000), null)

    init {
        save {
            if (environment.device == WorkoutDevice.PHONE) store.setPhoneOwner(environment.signedInUid())
            store.recover()
            environment.resultReady()
            WorkoutSync.enqueue(context)
        }
    }

    fun start(scheduleId: String? = null, mode: WorkoutMode = WorkoutMode.INDOOR) =
        command(WorkoutService.START, scheduleId, mode = mode)
    fun restart(id: String) = command(WorkoutService.START, restartId = id)
    fun pause() = command(WorkoutService.PAUSE)
    fun resume() = command(WorkoutService.RESUME)
    fun stop() = command(WorkoutService.STOP)

    fun rate(id: String, rating: Rating) = save {
        store.rate(id, rating)
        environment.resultReady()
        if (environment.device == WorkoutDevice.WATCH) WorkoutSync.enqueue(context)
    }

    fun recommend(id: String, accept: Boolean) = save {
        store.resolveRecommendation(id, accept)
        if (accept) WorkoutSync.enqueue(context)
    }

    fun toggleVoice() = save { store.toggleVoice() }
    fun clearError() { mutableError.value = null }

    private fun command(
        action: String, scheduleId: String? = null, restartId: String? = null, mode: WorkoutMode = WorkoutMode.INDOOR,
    ) {
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, WorkoutService::class.java).setAction(action)
                    .putExtra(WorkoutService.SCHEDULE_ID, scheduleId)
                    .putExtra(WorkoutService.RESTART_ID, restartId)
                    .putExtra(WorkoutService.MODE, mode.name),
            )
        } catch (_: IllegalStateException) {
            mutableError.value = "Buka Coach Lari untuk mengontrol latihan."
        } catch (_: SecurityException) {
            mutableError.value = "Android tidak dapat memulai layanan latihan."
        }
    }

    private fun save(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (_: IOException) {
                mutableError.value = "Data tidak bisa disimpan. Coba lagi."
            }
        }
    }
}
