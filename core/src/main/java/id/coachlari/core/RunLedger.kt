package id.coachlari.core

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
data class RunPacket(val run: WorkoutResult, val encodedSegments: List<String> = emptyList())

fun RunPacket.validFinal(): Boolean = runCatching {
    val r = run
    UUID.fromString(r.id).toString() == r.id && r.rating != null &&
        r.startedAt > 0 && r.endedAt >= r.startedAt && r.activeMs in 0..WORKOUT_LENGTH_MS &&
        (r.status == WorkoutStatus.COMPLETE) == (r.activeMs == WORKOUT_LENGTH_MS) &&
        workoutDate(r.startedAt, r.zoneId) == r.localDate &&
        (r.mode != WorkoutMode.INDOOR || r.routeStatus == RouteStatus.NONE) &&
        if (r.routeStatus == RouteStatus.NONE) {
            encodedSegments.isEmpty() && r.distanceM == null
        } else {
            r.distanceM?.let { it.isFinite() && it > 0 && it <= 40_000 } == true &&
                encodedSegments.size in 1..MAX_ROUTE_SEGMENTS && encodedSegments.all { Polyline.decode(it).size >= 2 }
        }
}.getOrDefault(false)

/** Retries may finalize an unrated local result, then only the exact same payload is accepted. */
fun canStoreRun(current: WorkoutResult?, incoming: WorkoutResult): Boolean =
    current == null || current == incoming ||
        (current.rating == null && current.copy(rating = incoming.rating) == incoming)

@Entity(tableName = "runs", indices = [Index(value = ["owner", "localDate", "startedAt"])])
data class RunRow(
    @androidx.room.PrimaryKey val id: String,
    val owner: String,
    val localDate: String,
    val startedAt: Long,
    val json: String,
    val confirmed: Boolean,
) {
    fun result(): WorkoutResult = workoutJson.decodeFromString(json)
}

@Entity(tableName = "routes")
data class EncodedRoute(@androidx.room.PrimaryKey val runId: String, val json: String)

@Entity(tableName = "outbox", indices = [Index("owner")])
data class RunOutbox(@androidx.room.PrimaryKey val runId: String, val owner: String)

@Entity(tableName = "active_runs", indices = [Index("owner")])
data class ActiveRunRow(@androidx.room.PrimaryKey val runId: String, val owner: String, val json: String)

@Entity(tableName = "location_windows", primaryKeys = ["runId", "openedAt"])
data class LocationWindowRow(val runId: String, val openedAt: Long, val closedAt: Long? = null)

@Entity(tableName = "location_points", primaryKeys = ["runId", "openedAt", "at"])
data class LocationPointRow(
    val runId: String,
    val openedAt: Long,
    val at: Long,
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Double,
    val segment: Int,
)

@Entity(tableName = "blocked_accounts")
data class BlockedAccount(@androidx.room.PrimaryKey val uid: String)

@Dao
interface RunDao {
    @Query("SELECT * FROM runs WHERE id = :id") suspend fun find(id: String): RunRow?
    @Query("SELECT * FROM runs WHERE id = :id AND owner = :owner") fun observeRun(owner: String, id: String): Flow<RunRow?>
    @Query("SELECT DISTINCT localDate FROM runs WHERE owner = :owner AND localDate >= :first AND localDate < :end")
    fun days(owner: String, first: String, end: String): Flow<List<String>>
    @Query("SELECT * FROM runs WHERE owner = :owner AND localDate = :day ORDER BY startedAt DESC, id DESC LIMIT :limit")
    fun day(owner: String, day: String, limit: Int): Flow<List<RunRow>>
    @Query("SELECT * FROM runs WHERE owner = :owner ORDER BY startedAt DESC, id DESC LIMIT :limit")
    fun recent(owner: String, limit: Int): Flow<List<RunRow>>
    @Query("SELECT runs.* FROM runs INNER JOIN outbox ON runs.id = outbox.runId WHERE outbox.owner = :owner ORDER BY startedAt LIMIT :limit")
    suspend fun queued(owner: String, limit: Int): List<RunRow>
    @Query("SELECT * FROM routes WHERE runId = :id") suspend fun route(id: String): EncodedRoute?
    @Query("SELECT routes.* FROM routes INNER JOIN runs ON runs.id = routes.runId WHERE runs.owner = :owner AND routes.runId = :id")
    fun observeRoute(owner: String, id: String): Flow<EncodedRoute?>
    @Query("SELECT * FROM location_windows WHERE runId = :id ORDER BY openedAt")
    suspend fun windows(id: String): List<LocationWindowRow>
    @Query("SELECT * FROM location_points WHERE runId = :id ORDER BY openedAt, at")
    suspend fun points(id: String): List<LocationPointRow>
    @Query("SELECT EXISTS(SELECT 1 FROM blocked_accounts WHERE uid = :uid)") suspend fun blocked(uid: String): Boolean
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(row: RunRow)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRoute(row: EncodedRoute)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun enqueue(row: RunOutbox)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun active(row: ActiveRunRow)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun openWindow(row: LocationWindowRow)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun point(row: LocationPointRow)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun block(row: BlockedAccount)
    @Query("UPDATE location_windows SET closedAt = MAX(openedAt, :at) WHERE runId = :id AND closedAt IS NULL")
    suspend fun closeWindows(id: String, at: Long)
    @Query("UPDATE runs SET confirmed = 1 WHERE id = :id AND owner = :owner")
    suspend fun confirm(id: String, owner: String)
    @Query("DELETE FROM outbox WHERE runId = :id AND owner = :owner") suspend fun ack(id: String, owner: String)
    @Query("DELETE FROM active_runs WHERE runId = :id") suspend fun removeActive(id: String)
    @Query("DELETE FROM location_points WHERE runId = :id") suspend fun removePoints(id: String)
    @Query("DELETE FROM location_windows WHERE runId = :id") suspend fun removeWindows(id: String)
    @Query("DELETE FROM location_points WHERE runId IN (SELECT runId FROM active_runs WHERE owner = :uid)")
    suspend fun purgePoints(uid: String)
    @Query("DELETE FROM location_windows WHERE runId IN (SELECT runId FROM active_runs WHERE owner = :uid)")
    suspend fun purgeWindows(uid: String)
    @Query("DELETE FROM active_runs WHERE owner = :uid") suspend fun purgeActive(uid: String)
    @Query("DELETE FROM routes WHERE runId IN (SELECT id FROM runs WHERE owner = :uid)")
    suspend fun purgeRoutes(uid: String)
    @Query("DELETE FROM outbox WHERE owner = :uid") suspend fun purgeOutbox(uid: String)
    @Query("DELETE FROM runs WHERE owner = :uid") suspend fun purgeRuns(uid: String)
}

@Database(
    entities = [RunRow::class, EncodedRoute::class, RunOutbox::class, ActiveRunRow::class,
        LocationWindowRow::class, LocationPointRow::class, BlockedAccount::class],
    version = 1,
    exportSchema = false,
)
abstract class RunDatabase : RoomDatabase() { abstract fun runs(): RunDao }

@Singleton
class RunLedger internal constructor(private val db: RunDatabase) {
    @Inject constructor(@ApplicationContext context: Context) : this(
        Room.databaseBuilder(context, RunDatabase::class.java, "runs-v02.db").build(),
    )

    val dao = db.runs()

    suspend fun saveActive(run: ActiveWorkout) = db.withTransaction {
        if (run.ownerUid == null || !dao.blocked(run.ownerUid)) {
            dao.active(ActiveRunRow(run.id, run.ownerUid.orEmpty(), workoutJson.encodeToString(run)))
        }
    }

    suspend fun openWindow(run: ActiveWorkout, at: Long) = db.withTransaction {
        if (run.ownerUid == null || !dao.blocked(run.ownerUid)) {
            dao.openWindow(LocationWindowRow(run.id, at))
        }
    }

    suspend fun point(run: ActiveWorkout, window: Long, point: FilteredFix) = db.withTransaction {
        if (run.ownerUid == null || !dao.blocked(run.ownerUid)) {
            val fix = point.fix
            dao.point(LocationPointRow(run.id, window, fix.elapsedMs, fix.latitude, fix.longitude, fix.accuracyM, point.segment))
        }
    }

    suspend fun geometry(run: ActiveWorkout, end: Long): RouteGeometry = db.withTransaction {
        if (run.mode == WorkoutMode.INDOOR) return@withTransaction RouteGeometry()
        val points = dao.points(run.id).groupBy(LocationPointRow::openedAt)
        val windows = dao.windows(run.id).map { span ->
            RouteWindow(span.openedAt, span.closedAt ?: end.coerceAtLeast(span.openedAt),
                points[span.openedAt].orEmpty().map {
                    FilteredFix(RouteFix(it.latitude, it.longitude, it.accuracyM, it.at), it.segment)
                })
        }
        summarizeRoute(windows)
    }

    suspend fun stage(result: WorkoutResult, segments: List<String>? = null): Boolean = db.withTransaction {
        val owner = result.ownerUid.orEmpty()
        if (owner.isNotEmpty() && dao.blocked(owner)) return@withTransaction false
        val old = dao.find(result.id)
        if (!canStoreRun(old?.result(), result)) return@withTransaction false
        if (result.routeStatus != RouteStatus.NONE && segments.isNullOrEmpty() && dao.route(result.id) == null) return@withTransaction false
        if (!saveRoute(result.id, segments)) return@withTransaction false
        dao.put(RunRow(result.id, owner, result.localDate, result.startedAt, workoutJson.encodeToString(result),
            old?.confirmed == true))
        if (result.rating != null && owner.isNotEmpty() && old?.confirmed != true) {
            dao.enqueue(RunOutbox(result.id, owner))
        }
        dao.removePoints(result.id)
        dao.removeWindows(result.id)
        dao.removeActive(result.id)
        true
    }

    suspend fun cacheCloud(result: WorkoutResult) = db.withTransaction {
        val uid = result.ownerUid ?: return@withTransaction
        if (dao.blocked(uid)) return@withTransaction
        val old = dao.find(result.id)
        if (!canStoreRun(old?.result(), result)) return@withTransaction
        dao.put(RunRow(result.id, uid, result.localDate, result.startedAt, workoutJson.encodeToString(result), true))
        dao.ack(result.id, uid)
    }

    suspend fun cacheCloudRoute(uid: String, runId: String, segments: List<String>) = db.withTransaction {
        if (dao.find(runId)?.owner == uid && !dao.blocked(uid) &&
            segments.size in 1..MAX_ROUTE_SEGMENTS && segments.all { runCatching { Polyline.decode(it) }.isSuccess }) {
            saveRoute(runId, segments)
        }
    }

    private suspend fun saveRoute(id: String, segments: List<String>?): Boolean {
        if (segments.isNullOrEmpty()) return true
        val json = workoutJson.encodeToString(segments)
        val old = dao.route(id)
        if (old != null && old.json != json) return false
        if (old == null) dao.putRoute(EncodedRoute(id, json))
        return true
    }

    suspend fun ack(uid: String, id: String) = db.withTransaction {
        dao.confirm(id, uid)
        dao.ack(id, uid)
    }

    suspend fun packet(row: RunRow) = RunPacket(
        row.result(), dao.route(row.id)?.let { workoutJson.decodeFromString<List<String>>(it.json) }.orEmpty(),
    )

    suspend fun purge(uid: String) = db.withTransaction {
        dao.block(BlockedAccount(uid))
        dao.purgePoints(uid)
        dao.purgeWindows(uid)
        dao.purgeActive(uid)
        dao.purgeRoutes(uid)
        dao.purgeOutbox(uid)
        dao.purgeRuns(uid)
    }
}
