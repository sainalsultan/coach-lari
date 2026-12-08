package id.coachlari.core

import kotlinx.serialization.Serializable

@Serializable
enum class Template(val title: String, val description: String) {
    STANDARD("Standar", "5 × 1 menit joging · 1 menit jalan"),
    LIGHT("Lebih ringan", "5 × 30 detik joging · 90 detik jalan");

    val phases: List<Phase>
        get() {
            val jog = if (this == STANDARD) 60 else 30
            return listOf(Phase(PhaseKind.WARM_UP, 300)) +
                List(5) { listOf(Phase(PhaseKind.JOG, jog), Phase(PhaseKind.WALK, 120 - jog)) }.flatten() +
                Phase(PhaseKind.COOL_DOWN, 300)
        }
}

const val WORKOUT_LENGTH_MS = 20 * 60_000L

enum class PhaseKind(val title: String) {
    WARM_UP("Pemanasan"), JOG("Joging"), WALK("Jalan"), COOL_DOWN("Pendinginan")
}

data class Phase(val kind: PhaseKind, val seconds: Int)
data class Countdown(val phase: Phase, val index: Int, val remainingMs: Long)

fun Template.countdown(elapsedMs: Long): Countdown? {
    var boundary = 0L
    phases.forEachIndexed { index, phase ->
        boundary += phase.seconds * 1_000L
        if (elapsedMs < boundary) return Countdown(phase, index, boundary - elapsedMs)
    }
    return null
}

@Serializable
enum class WorkoutDevice(val title: String) { PHONE("HP"), WATCH("Jam") }

@Serializable
enum class Rating(val title: String) {
    EASY("Ringan"), OK("Pas"), HARD("Berat"), SKIPPED("Lewati")
}

@Serializable
enum class WorkoutStatus(val title: String) {
    COMPLETE("Selesai"), STOPPED("Dihentikan"), INTERRUPTED("Terhenti")
}

@Serializable
data class ActiveWorkout(
    val id: String,
    val template: Template,
    val device: WorkoutDevice,
    val startedAt: Long,
    val bootCount: Int,
    val processId: String,
    val runningSince: Long?,
    val accumulatedMs: Long = 0,
    val checkpointMs: Long = 0,
    val scheduledId: String? = null,
) {
    fun elapsedAt(now: Long): Long =
        (accumulatedMs + (runningSince?.let { (now - it).coerceAtLeast(0) } ?: 0))
            .coerceIn(0, WORKOUT_LENGTH_MS)

    fun pause(now: Long): ActiveWorkout {
        val elapsed = elapsedAt(now)
        return copy(runningSince = null, accumulatedMs = elapsed, checkpointMs = elapsed)
    }
}

@Serializable
data class WorkoutResult(
    val id: String,
    val template: Template,
    val device: WorkoutDevice,
    val startedAt: Long,
    val endedAt: Long,
    val activeMs: Long,
    val status: WorkoutStatus,
    val rating: Rating? = null,
) {
    val revision: Int get() = if (rating == null) 0 else 1
}

@Serializable
data class TemplateSelection(val template: Template = Template.STANDARD, val revision: Long = 0)

@Serializable
data class WorkoutData(
    val selection: TemplateSelection = TemplateSelection(),
    val voiceEnabled: Boolean = true,
    val active: ActiveWorkout? = null,
    val pendingSummary: String? = null,
    val results: Map<String, WorkoutResult> = emptyMap(),
    val dismissedRecommendation: String? = null,
    val publishedResults: Map<String, Int> = emptyMap(),
) {
    val summary: WorkoutResult? get() = results[pendingSummary]

    val recommendation: WorkoutResult?
        get() {
            if (selection.template != Template.STANDARD) return null
            return results.values.filter { it.rating != null }
                .maxWithOrNull(compareBy(WorkoutResult::endedAt, WorkoutResult::id))
                ?.takeIf { it.rating == Rating.HARD && it.template == Template.STANDARD &&
                    it.id != dismissedRecommendation }
        }
}

fun Long.clockText(roundUp: Boolean = false): String {
    val seconds = (this + if (roundUp) 999 else 0) / 1000
    return "%02d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)
}
