package id.coachlari.phone

import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.serialization.Serializable

@Serializable
data class Occurrence(
    val id: String,
    val local: String,
    val snoozeAt: Long? = null,
    val snoozed: Boolean = false,
    val notified: Boolean = false,
) {
    fun instant(zone: ZoneId): Long =
        snoozeAt ?: LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()

    fun dateTime(zone: ZoneId): LocalDateTime = Instant.ofEpochMilli(instant(zone)).atZone(zone).toLocalDateTime()
}

@Serializable
data class Schedule(
    val generation: String = "",
    val weekly: Map<Int, Int> = emptyMap(),
    val regular: Occurrence? = null,
    val exceptions: List<Occurrence> = emptyList(),
) {
    val occurrences: List<Occurrence> get() = listOfNotNull(regular) + exceptions

    fun nextRegular(after: Long, zone: ZoneId): Occurrence? {
        val date = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        return (0..7).asSequence()
            .map { date.plusDays(it.toLong()) }
            .mapNotNull { day ->
                val minutes = weekly[day.dayOfWeek.value] ?: return@mapNotNull null
                val local = day.atTime(LocalTime.of(minutes / 60, minutes % 60))
                Occurrence("$generation:$day:$minutes", local.toString())
            }
            .firstOrNull { it.instant(zone) > after }
    }

    fun next(now: Long, zone: ZoneId): Occurrence? =
        occurrences.filter { it.instant(zone) > now }.minByOrNull { it.instant(zone) }

    fun missed(now: Long, zone: ZoneId): Occurrence? =
        occurrences.filter { it.instant(zone) <= now }.maxByOrNull { it.instant(zone) }

    fun replace(current: Occurrence, replacement: Occurrence?, now: Long, zone: ZoneId): Schedule {
        val next = if (regular?.id == current.id) nextRegular(maxOf(now, current.instant(zone)), zone) else regular
        return copy(
            regular = next,
            exceptions = exceptions.filterNot { it.id == current.id } + listOfNotNull(replacement),
        )
    }
}

val suggestedSchedule = mapOf(1 to 360, 3 to 360, 6 to 360)

fun suggestedMove(now: Long, zone: ZoneId): LocalDateTime =
    Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atTime(6, 0)
