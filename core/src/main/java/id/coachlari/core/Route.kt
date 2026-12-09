package id.coachlari.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.Serializable

@Serializable
enum class WorkoutMode(val title: String) { INDOOR("Dalam Ruangan"), OUTDOOR("Luar Ruangan") }

@Serializable
enum class RouteStatus(val title: String) { COMPLETE("Lengkap"), PARTIAL("Parsial"), NONE("Tanpa Rute") }

@Serializable
data class RouteFix(val latitude: Double, val longitude: Double, val accuracyM: Double, val elapsedMs: Long)

@Serializable
data class RouteGeometry(
    val status: RouteStatus = RouteStatus.NONE,
    val distanceM: Double? = null,
    val segments: List<String> = emptyList(),
)

data class FilteredFix(val fix: RouteFix, val segment: Int)

const val ROUTE_GAP_MS = 15_000L
const val MAX_ROUTE_SEGMENTS = 16
const val MAX_SEGMENT_CHARS = 8_000

class RouteFilter(private val openedAt: Long) {
    private var lastTime = openedAt - 1
    private var previous: RouteFix? = null
    private var newSegment = false
    private var segment = 0

    fun accept(fix: RouteFix, now: Long): FilteredFix? {
        if (fix.elapsedMs <= lastTime || fix.elapsedMs > now || now - fix.elapsedMs > 30_000) return null
        lastTime = fix.elapsedMs
        if (!fix.latitude.isFinite() || fix.latitude !in -90.0..90.0 ||
            !fix.longitude.isFinite() || fix.longitude !in -180.0..180.0 ||
            !fix.accuracyM.isFinite() || fix.accuracyM !in 0.0..25.0) {
            newSegment = previous != null
            return null
        }
        previous?.let { last ->
            val dt = fix.elapsedMs - last.elapsedMs
            if (dt <= ROUTE_GAP_MS && distanceBetween(last, fix) > maxOf(12.0, dt * 0.012)) {
                newSegment = true
                return null
            }
            if (newSegment || dt > ROUTE_GAP_MS) segment++
        }
        previous = fix
        newSegment = false
        return FilteredFix(fix, segment)
    }
}

fun distanceBetween(a: RouteFix, b: RouteFix): Double {
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val latA = Math.toRadians(a.latitude)
    val latB = Math.toRadians(b.latitude)
    val h = sin(dLat / 2).let { it * it } + cos(latA) * cos(latB) * sin(dLon / 2).let { it * it }
    return 12_742_000 * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

data class RouteWindow(val openedAt: Long, val closedAt: Long, val points: List<FilteredFix>)

fun summarizeRoute(windows: List<RouteWindow>): RouteGeometry {
    var partial = false
    var distance = 0.0
    val encoded = mutableListOf<Pair<Double, String>>()
    for (window in windows) {
        val points = window.points.filter { it.fix.elapsedMs in window.openedAt..window.closedAt }
        if (points.isEmpty()) {
            if (window.closedAt > window.openedAt) partial = true
            continue
        }
        if (points.first().fix.elapsedMs - window.openedAt > ROUTE_GAP_MS ||
            window.closedAt - points.last().fix.elapsedMs > ROUTE_GAP_MS) partial = true
        val segments = points.groupBy { it.segment }
        if (segments.size > 1) partial = true
        for (group in segments.values) {
            val fixes = group.map(FilteredFix::fix)
            val length = fixes.zipWithNext(::distanceBetween).sum()
            if (fixes.size < 2 || length <= 0 || Polyline.encode(fixes).length < 4) continue
            distance += length
            var retained = fixes
            var geometry = Polyline.encode(retained)
            while (geometry.length > MAX_SEGMENT_CHARS) {
                retained = retained.filterIndexed { index, _ -> index % 2 == 0 || index == retained.lastIndex }
                geometry = Polyline.encode(retained)
            }
            encoded += length to geometry
        }
    }
    if (encoded.isEmpty()) return RouteGeometry()
    val keep = encoded.indices.sortedByDescending { encoded[it].first }.take(MAX_ROUTE_SEGMENTS).sorted()
    return RouteGeometry(
        if (partial || keep.size < encoded.size) RouteStatus.PARTIAL else RouteStatus.COMPLETE,
        distance, keep.map { encoded[it].second },
    )
}

object Polyline {
    fun encode(points: List<RouteFix>): String = buildString {
        var latitude = 0
        var longitude = 0
        for (point in points) {
            val lat = (point.latitude * 1e5).roundToInt()
            val lon = (point.longitude * 1e5).roundToInt()
            appendDelta(lat - latitude)
            appendDelta(lon - longitude)
            latitude = lat
            longitude = lon
        }
    }

    fun decode(encoded: String): List<Pair<Double, Double>> {
        require(encoded.length in 4..MAX_SEGMENT_CHARS)
        val points = mutableListOf<Pair<Double, Double>>()
        var index = 0
        var latitude = 0L
        var longitude = 0L
        fun delta(): Long {
            var bits = 0L
            var shift = 0
            do {
                require(index < encoded.length && shift <= 30)
                val value = encoded[index++].code - 63
                require(value in 0..63)
                bits = bits or ((value and 31).toLong() shl shift)
                shift += 5
            } while (value >= 32)
            return if (bits and 1 == 0L) bits shr 1 else (bits shr 1).inv()
        }
        while (index < encoded.length) {
            latitude += delta()
            longitude += delta()
            require(latitude in -9_000_000..9_000_000 && longitude in -18_000_000..18_000_000)
            points += latitude / 1e5 to longitude / 1e5
        }
        require(points.size >= 2)
        return points
    }

    private fun StringBuilder.appendDelta(delta: Int) {
        var value = if (delta < 0) (delta shl 1).inv() else delta shl 1
        while (value >= 32) {
            append(((value and 31) or 32).plus(63).toChar())
            value = value ushr 5
        }
        append((value + 63).toChar())
    }
}
