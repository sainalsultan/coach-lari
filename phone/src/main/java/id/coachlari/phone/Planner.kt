package id.coachlari.phone

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStoreFactory
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import id.coachlari.core.jsonSerializer
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class Planner @Inject constructor(@ApplicationContext private val context: Context) {
    private val store = DataStoreFactory.create(
        serializer = jsonSerializer(Schedule()),
        produceFile = { context.filesDir.resolve("schedule.json") },
    )
    private val lock = Mutex()
    private val alarms get() = context.getSystemService(AlarmManager::class.java)
    private val notifications get() = context.getSystemService(NotificationManager::class.java)
    val schedule = store.data

    fun notificationsEnabled(): Boolean {
        ensureChannel()
        return notifications.areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED) &&
            notifications.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
    }

    suspend fun refresh() = lock.withLock {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val old = store.data.first()
        val expired = old.exceptions.filter { it.instant(zone) < now - RETENTION_MS }
        val current = if (expired.isEmpty()) old else store.updateData {
            it.copy(exceptions = it.exceptions - expired.toSet())
        }
        expired.forEach { notifications.cancel(it.id, NOTIFICATION_ID) }
        arm(current, zone)
    }

    suspend fun save(days: Map<Int, Int>) {
        require(days.isNotEmpty() && days.all { (day, minute) -> day in 1..7 && minute in 0..1439 })
        lock.withLock {
            val now = System.currentTimeMillis()
            val zone = ZoneId.systemDefault()
            val old = store.data.first()
            val new = Schedule(generation = UUID.randomUUID().toString(), weekly = days)
            val saved = store.updateData { new.copy(regular = new.nextRegular(now, zone)) }
            old.occurrences.forEach { notifications.cancel(it.id, NOTIFICATION_ID) }
            arm(saved, zone)
        }
    }

    suspend fun move(id: String, local: LocalDateTime): Boolean = change(id) { item, now, zone ->
        if (local.atZone(zone).toInstant().toEpochMilli() <= now) null
        else item.copy(local = local.toString(), snoozeAt = null, notified = false)
    }

    suspend fun snooze(id: String, token: String) = change(id) { item, now, zone ->
        if (!item.notified || item.snoozed || token != item.token(zone)) null
        else item.copy(snoozeAt = now + 30 * 60_000L, snoozed = true, notified = false)
    }

    suspend fun consume(id: String) {
        change(id, remove = true) { _, _, _ -> null }
    }

    private suspend fun change(
        id: String,
        remove: Boolean = false,
        replace: (Occurrence, Long, ZoneId) -> Occurrence?,
    ): Boolean = lock.withLock {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val current = store.data.first()
        val occurrence = current.occurrences.firstOrNull { it.id == id } ?: return@withLock false
        val next = replace(occurrence, now, zone)
        if (!remove && next == null) return@withLock false
        val saved = store.updateData { it.replace(occurrence, next, now, zone) }
        notifications.cancel(id, NOTIFICATION_ID)
        arm(saved, zone)
        true
    }

    suspend fun fire(token: String) = lock.withLock {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val current = store.data.first()
        val due = current.occurrences.firstOrNull { it.token(zone) == token && !it.notified }
        if (due == null || due.instant(zone) > now) {
            arm(current, zone)
            return@withLock
        }
        val delivered = due.copy(notified = true)
        val saved = store.updateData { it.replace(due, delivered, now, zone) }
        arm(saved, zone)
        if (notificationsEnabled()) {
            try {
                notify(delivered, zone)
            } catch (_: SecurityException) {
                Log.i("CoachLari", "Izin pengingat berubah")
            }
        }
    }

    private fun alarmIntent(token: String? = null): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, ReminderReceiver::class.java).setAction(ALARM).putExtra(TOKEN, token),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun arm(state: Schedule, zone: ZoneId) {
        val next = state.occurrences.filterNot { it.notified }.minByOrNull { it.instant(zone) }
        if (next == null) {
            alarms.cancel(alarmIntent())
        } else {
            alarms.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                maxOf(System.currentTimeMillis() + 250, next.instant(zone)),
                alarmIntent(next.token(zone)),
            )
        }
    }

    private fun Occurrence.token(zone: ZoneId): String = "$id:${instant(zone)}:$snoozed"

    private fun ensureChannel() {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Pengingat latihan", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    private fun notify(occurrence: Occurrence, zone: ZoneId) {
        val start = open(START, occurrence.id)
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(id.coachlari.core.R.drawable.ic_notification)
            .setContentTitle("Waktunya latihan")
            .setContentText("Siapkan sesi jalan dan joging selama 20 menit.")
            .setContentIntent(start)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, "Mulai", start)
        if (!occurrence.snoozed) {
            val snooze = PendingIntent.getBroadcast(
                context, 0,
                Intent(context, ReminderReceiver::class.java).setAction(SNOOZE)
                    .setData(uri(SNOOZE, occurrence.id)).putExtra(TOKEN, occurrence.token(zone)),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, "Tunda 30 menit", snooze)
        }
        builder.addAction(0, "Pindah jadwal", open(MOVE, occurrence.id))
        notifications.notify(occurrence.id, NOTIFICATION_ID, builder.build())
    }

    private fun open(action: String, id: String): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, PhoneActivity::class.java).setAction(action).setData(uri(action, id))
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun uri(action: String, id: String): Uri = Uri.Builder().scheme("coachlari")
        .authority("schedule").appendPath(action).appendQueryParameter("id", id).build()

    companion object {
        const val START = "id.coachlari.reminder.START"
        const val MOVE = "id.coachlari.reminder.MOVE"
        const val ALARM = "id.coachlari.reminder.ALARM"
        const val SNOOZE = "id.coachlari.reminder.SNOOZE"
        const val TOKEN = "reminder-token"
        private const val CHANNEL = "weekly_reminders"
        private const val NOTIFICATION_ID = 503
        private const val RETENTION_MS = 14 * 24 * 60 * 60_000L
    }
}

@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {
    @Inject lateinit var planner: Planner

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val token = intent.getStringExtra(Planner.TOKEN)
                when (intent.action) {
                    Planner.ALARM -> token?.let { planner.fire(it) }
                    Planner.SNOOZE -> {
                        val id = intent.data?.getQueryParameter("id")
                        if (id != null && token != null) planner.snooze(id, token)
                    }
                    else -> planner.refresh()
                }
            } catch (error: IOException) {
                Log.w("CoachLari", "Pengingat tidak dapat diperbarui", error)
            } finally {
                pending.finish()
            }
        }
    }
}
