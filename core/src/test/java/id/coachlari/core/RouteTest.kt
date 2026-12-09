package id.coachlari.core

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTest {
    private fun at(time: Long, offset: Double = 0.0, accuracy: Double = 8.0) =
        RouteFix(-5.1420, 119.4114 + offset, accuracy, time)

    @Test fun rejectsStaleUnorderedInaccurateAndImplausibleFixes() {
        val filter = RouteFilter(1_000)
        assertNull(filter.accept(at(1_000), 32_000))
        assertEquals(0, filter.accept(at(1_000), 1_500)?.segment)
        assertNull(filter.accept(at(900), 2_000))
        assertNull(filter.accept(at(3_000, 1.0), 3_000))
        assertNull(filter.accept(at(4_000, 0.00001, 25.01), 4_000))
        assertEquals(1, filter.accept(at(6_000, 0.0001), 6_500)?.segment)
        assertEquals(2, filter.accept(at(22_000, 0.0002), 22_000)?.segment)
    }

    @Test fun doesNotConnectAcrossPauseOrBadSignal() {
        val first = RouteWindow(0, 10_000, listOf(FilteredFix(at(0), 0), FilteredFix(at(5_000, 0.0001), 0)))
        val second = RouteWindow(90_000, 100_000, listOf(
            FilteredFix(at(90_000, 0.005), 0), FilteredFix(at(96_000, 0.0051), 0),
        ))
        val route = summarizeRoute(listOf(first, second))
        assertEquals(RouteStatus.COMPLETE, route.status)
        assertEquals(2, route.segments.size)
        assertEquals(22.1, requireNotNull(route.distanceM), 0.8)
        val poor = second.copy(closedAt = 116_001)
        assertEquals(RouteStatus.PARTIAL, summarizeRoute(listOf(first, poor)).status)
        assertEquals(RouteStatus.NONE, summarizeRoute(listOf(first.copy(points = emptyList()))).status)
    }

    @Test fun storedPolylineAndDateSurviveOrdinarySerialization() {
        val input = listOf(at(5_000), at(10_000, 0.0001), at(15_000, 0.0002))
        val encoded = Polyline.encode(input)
        val decoded = Polyline.decode(encoded)
        for ((original, fixed) in input.zip(decoded)) {
            assertEquals(original.latitude, fixed.first, 0.00001)
            assertEquals(original.longitude, fixed.second, 0.00001)
        }
        val start = Instant.parse("2026-12-09T15:59:30Z").toEpochMilli()
        val result = WorkoutResult("5a31f926-a745-46dd-9512-d83e2f27bf62", Template.STANDARD,
            WorkoutDevice.PHONE, start, start + 120_000, 120_000, WorkoutStatus.STOPPED, Rating.HARD,
            "owner-a", WorkoutMode.OUTDOOR, "Asia/Makassar", routeStatus = RouteStatus.COMPLETE, distanceM = 120.0)
        val restored = workoutJson.decodeFromString<WorkoutResult>(workoutJson.encodeToString(result))
        assertEquals("2026-12-09", restored.localDate)
        assertEquals("Asia/Makassar", restored.zoneId)
        assertEquals(1_000_000L, restored.averagePaceMs)
        assertNull(restored.copy(routeStatus = RouteStatus.PARTIAL).averagePaceMs)
        assertNull(restored.copy(distanceM = 99.0).averagePaceMs)
        assertTrue(RunPacket(restored, listOf(encoded)).validFinal())
        assertFalse(RunPacket(restored, listOf("bad!")).validFinal())
    }

    @Test fun resultRetryIsIdempotentAndDoesNotChangeOwner() {
        val run = WorkoutResult("5a31f926-a745-46dd-9512-d83e2f27bf62", Template.STANDARD,
            WorkoutDevice.WATCH, 1_000, 2_000, 1_000, WorkoutStatus.STOPPED,
            ownerUid = "owner-a")
        val rated = run.copy(rating = Rating.HARD)
        assertTrue(canStoreRun(null, run))
        assertTrue(canStoreRun(run, rated))
        assertTrue(canStoreRun(rated, rated))
        assertFalse(canStoreRun(rated, run))
        assertFalse(canStoreRun(rated, rated.copy(ownerUid = "owner-b")))
        assertFalse(canStoreRun(rated, rated.copy(rating = Rating.OK)))
        val state = WorkoutData(ownerUid = "owner-a", results = mapOf(run.id to rated))
        assertNotNull(state.forOwner().recommendation)
        assertTrue(state.copy(ownerUid = "owner-b").forOwner().results.isEmpty())
        assertTrue(state.copy(ownerUid = null).forOwner().results.isEmpty())
    }
}
