package id.coachlari.core

import androidx.room.Room
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class RunLedgerTest {
    @Test fun roomPersistsOwnerQueueAcrossRetryAndBlocksDeletedOwner() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val name = "run-ledger-test.db"
        fun open() = Room.databaseBuilder(context, RunDatabase::class.java, name).build()
        var database = open()
        var ledger = RunLedger(database)
        try {
            val uid = "pelari-a"
            val other = "pelari-b"
            val first = WorkoutResult(UUID.randomUUID().toString(), Template.STANDARD, WorkoutDevice.WATCH,
                10_000, 40_000, 30_000, WorkoutStatus.STOPPED, ownerUid = uid, zoneId = "Asia/Makassar",
                mode = WorkoutMode.OUTDOOR, routeStatus = RouteStatus.PARTIAL, distanceM = 20.0)
            val polyline = listOf("??AA")
            val finished = first.copy(rating = Rating.HARD)
            assertTrue(ledger.stage(first, polyline))
            assertTrue(ledger.dao.queued(uid, 25).isEmpty())
            assertNull(ledger.dao.observeRun(other, first.id).first())
            assertTrue(ledger.stage(finished))
            assertTrue(ledger.stage(finished, polyline))
            assertFalse(ledger.stage(finished.copy(ownerUid = other), polyline))
            assertTrue(ledger.dao.queued(other, 25).isEmpty())
            database.close()
            database = open()
            ledger = RunLedger(database)
            val queued = ledger.dao.queued(uid, 25).single()
            assertFalse(queued.confirmed)
            assertEquals(finished, ledger.packet(queued).run)
            assertEquals(polyline, ledger.packet(queued).encodedSegments)
            ledger.ack(uid, first.id)
            assertTrue(ledger.stage(finished, polyline))
            assertTrue(ledger.dao.queued(uid, 25).isEmpty())
            assertTrue(requireNotNull(ledger.dao.observeRun(uid, first.id).first()).confirmed)
            val unrelated = finished.copy(id = UUID.randomUUID().toString(), ownerUid = other)
            assertTrue(ledger.stage(unrelated, polyline))
            ledger.purge(uid)
            assertNull(ledger.dao.observeRun(uid, first.id).first())
            assertNull(ledger.dao.observeRoute(uid, first.id).first())
            assertFalse(ledger.stage(finished, polyline))
            assertEquals(unrelated, ledger.dao.queued(other, 25).single().result())
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }
}
