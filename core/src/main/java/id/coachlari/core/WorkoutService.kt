package id.coachlari.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@AndroidEntryPoint
class WorkoutService : Service() {
    @Inject lateinit var store: WorkoutStore
    @Inject lateinit var environment: WorkoutEnvironment

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val commands = Channel<Command>(Channel.UNLIMITED)
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastCue: Int? = null
    private var lastCheckpoint = 0L

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Latihan aktif", NotificationManager.IMPORTANCE_LOW),
        )
        scope.launch { runTimer() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification("Menyiapkan latihan"),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        commands.trySend(Command(startId, intent?.action, intent?.getStringExtra(SCHEDULE_ID),
            intent?.getStringExtra(RESTART_ID)))
        return START_NOT_STICKY
    }

    private suspend fun runTimer() {
        var command = commands.receive()
        while (true) {
            try {
                store.recover()
                handle(command)
                while (true) {
                    val state = store.current()
                    val active = state.active
                    if (active?.runningSince == null) break
                    val elapsed = active.elapsedAt(SystemClock.elapsedRealtime())
                    val countdown = active.template.countdown(elapsed)
                    if (countdown == null) {
                        finish(WorkoutStatus.COMPLETE)
                        break
                    }
                    keepCpuAwake()
                    if (lastCue != countdown.index) {
                        lastCue = countdown.index
                        if (state.voiceEnabled) environment.cue(countdown.phase.kind)
                        getSystemService(NotificationManager::class.java).notify(
                            NOTIFICATION_ID, notification(countdown.phase.kind.title),
                        )
                    }
                    if (!state.voiceEnabled) environment.silence()
                    if (elapsed - lastCheckpoint >= 5_000) {
                        store.checkpoint(active.id, elapsed)
                        lastCheckpoint = elapsed
                    }
                    val next = withTimeoutOrNull(minOf(250, countdown.remainingMs)) { commands.receive() }
                    if (next != null) {
                        command = next
                        handle(command)
                    }
                }
            } catch (error: IOException) {
                Log.w("CoachLari", "Gagal menyimpan latihan", error)
            }
            environment.silence()
            releaseCpu()
            if (stopSelfResult(command.id)) return
            command = commands.receive()
        }
    }

    private suspend fun handle(command: Command) {
        when (command.action) {
            START -> store.start(environment.device, command.scheduledId, command.restartId)?.let {
                lastCue = null
                lastCheckpoint = 0
                if (command.restartId != null && environment.device == WorkoutDevice.WATCH) {
                    WorkoutSync.enqueue(applicationContext)
                }
                // Jadwal gagal diperbarui tidak boleh menghentikan timer yang sudah disimpan.
                try {
                    environment.started(it)
                } catch (error: IOException) {
                    Log.w("CoachLari", "Gagal memperbarui jadwal", error)
                }
            }
            PAUSE -> {
                val active = store.pause()
                if (active?.accumulatedMs == WORKOUT_LENGTH_MS) finish(WorkoutStatus.COMPLETE)
                environment.silence()
            }
            RESUME -> {
                val active = store.resume()
                lastCue = active?.template?.countdown(active.accumulatedMs)?.index
                lastCheckpoint = active?.checkpointMs ?: 0
                active?.template?.countdown(active.accumulatedMs)?.let {
                    getSystemService(NotificationManager::class.java).notify(
                        NOTIFICATION_ID, notification(it.phase.kind.title),
                    )
                }
            }
            STOP -> finish(WorkoutStatus.STOPPED)
        }
    }

    private suspend fun finish(status: WorkoutStatus) {
        store.finish(status)
        if (environment.device == WorkoutDevice.WATCH) WorkoutSync.enqueue(applicationContext)
    }

    private fun keepCpuAwake() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CoachLari:ActiveInterval")
            .apply {
                setReferenceCounted(false)
                acquire(WORKOUT_LENGTH_MS + 60_000L)
            }
    }

    private fun releaseCpu() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun notification(title: String): Notification {
        val open = PendingIntent.getActivity(
            this, 10, Intent(this, environment.activity)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pause = PendingIntent.getService(
            this, 11, Intent(this, WorkoutService::class.java).setAction(PAUSE),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val end = PendingIntent.getActivity(
            this, 12, Intent(this, environment.activity)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(CONFIRM_STOP, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText("Coach Lari · latihan berlangsung")
            .setContentIntent(open)
            .addAction(0, "Jeda", pause)
            .addAction(0, "Akhiri…", end)
            .setSilent(true)
            .setLocalOnly(true)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        environment.decorateNotification(builder, NOTIFICATION_ID, title, open)
        return builder.build()
    }

    override fun onDestroy() {
        scope.cancel()
        commands.cancel()
        releaseCpu()
        environment.silence()
        super.onDestroy()
    }

    private data class Command(val id: Int, val action: String?, val scheduledId: String?, val restartId: String?)

    companion object {
        const val START = "id.coachlari.action.START"
        const val PAUSE = "id.coachlari.action.PAUSE"
        const val RESUME = "id.coachlari.action.RESUME"
        const val STOP = "id.coachlari.action.STOP"
        const val SCHEDULE_ID = "id.coachlari.extra.SCHEDULE_ID"
        const val RESTART_ID = "id.coachlari.extra.RESTART_ID"
        const val CONFIRM_STOP = "id.coachlari.extra.CONFIRM_STOP"
        private const val CHANNEL = "active_workout"
        private const val NOTIFICATION_ID = 401
    }
}
