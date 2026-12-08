package id.coachlari.phone

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTest {
    private val jakarta = ZoneId.of("Asia/Jakarta")
    private val makassar = ZoneId.of("Asia/Makassar")

    @Test fun scheduleFollowsLocalTimeWhileSnoozeFollowsElapsedWallClock() {
        val local = LocalDateTime.of(2026, 12, 7, 6, 0)
        val occurrence = Occurrence("id", local.toString())
        assertEquals(local, occurrence.dateTime(jakarta))
        assertEquals(local, occurrence.dateTime(makassar))
        assertEquals(3_600_000L, occurrence.instant(jakarta) - occurrence.instant(makassar))
        val snoozed = occurrence.copy(snoozeAt = occurrence.instant(jakarta) + 30 * 60_000L, snoozed = true)
        assertEquals(snoozed.instant(jakarta), snoozed.instant(makassar))
    }

    @Test fun movingOrSnoozingAnOccurrenceDoesNotChangeOtherWeeklyDays() {
        val monday = LocalDateTime.of(2026, 12, 7, 5, 0).atZone(jakarta).toInstant().toEpochMilli()
        val weekly = Schedule(generation = "generation", weekly = suggestedSchedule)
        val first = requireNotNull(weekly.nextRegular(monday, jakarta))
        val moved = first.copy(local = "2026-12-08T07:15", snoozed = true)
        val rescheduled = weekly.copy(regular = first).replace(first, moved, monday, jakarta)
        assertEquals(suggestedSchedule, rescheduled.weekly)
        assertEquals("2026-12-09T06:00", rescheduled.regular?.local)
        assertEquals("2026-12-08T07:15", rescheduled.next(monday, jakarta)?.local)
        val consumed = rescheduled.replace(moved, null, moved.instant(jakarta), jakarta)
        assertTrue(consumed.exceptions.isEmpty())
        assertEquals(rescheduled.regular, consumed.regular)
    }

    @Test fun newGenerationInvalidatesOldReminderIds() {
        val now = LocalDateTime.of(2026, 12, 7, 5, 0).atZone(jakarta).toInstant().toEpochMilli()
        val old = Schedule(generation = "old", weekly = suggestedSchedule).nextRegular(now, jakarta)
        val fresh = Schedule(generation = "new", weekly = suggestedSchedule).nextRegular(now, jakarta)
        assertEquals(old?.local, fresh?.local)
        assertFalse(old?.id == fresh?.id)
    }
}
