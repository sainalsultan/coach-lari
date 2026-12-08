package id.coachlari.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutTest {
    @Test fun standardAndLightHaveExactBoundaries() {
        for (template in Template.entries) {
            val jogMs = if (template == Template.STANDARD) 60_000L else 30_000L
            assertEquals(12, template.phases.size)
            assertEquals(1_200, template.phases.sumOf(Phase::seconds))
            assertEquals(PhaseKind.WARM_UP, template.countdown(299_999)?.phase?.kind)
            assertEquals(Countdown(Phase(PhaseKind.JOG, (jogMs / 1000).toInt()), 1, jogMs), template.countdown(300_000))
            assertEquals(PhaseKind.WALK, template.countdown(300_000 + jogMs)?.phase?.kind)
            assertEquals(PhaseKind.COOL_DOWN, template.countdown(900_000)?.phase?.kind)
            assertEquals(1L, template.countdown(WORKOUT_LENGTH_MS - 1)?.remainingMs)
            assertNull(template.countdown(WORKOUT_LENGTH_MS))
        }
    }

    @Test fun pauseExcludesWallTimeAndPreservesPhaseOnResume() {
        val session = ActiveWorkout("id", Template.STANDARD, WorkoutDevice.PHONE, 1, 1, "process", 1_000)
        val paused = session.pause(331_000)
        assertEquals(330_000L, paused.elapsedAt(800_000))
        val resumed = paused.copy(runningSince = 800_000)
        assertEquals(30_000L, resumed.template.countdown(resumed.elapsedAt(800_000))?.remainingMs)
        assertEquals(PhaseKind.WALK, resumed.template.countdown(resumed.elapsedAt(830_000))?.phase?.kind)
    }

    @Test fun latestRatedStandardThatFeltHardSuggestsAnEasierWorkout() {
        val hard = WorkoutResult(
            "hard", Template.STANDARD, WorkoutDevice.WATCH, 1, 10,
            WORKOUT_LENGTH_MS, WorkoutStatus.COMPLETE, Rating.HARD,
        )
        val state = WorkoutData(results = mapOf(hard.id to hard))
        assertEquals(hard, state.recommendation)
        assertNull(state.copy(dismissedRecommendation = hard.id).recommendation)
        assertNull(state.copy(selection = TemplateSelection(Template.LIGHT)).recommendation)
        val later = hard.copy(id = "later", endedAt = 20, rating = Rating.OK)
        assertNull(state.copy(results = state.results + (later.id to later)).recommendation)
        val stopped = hard.copy(status = WorkoutStatus.STOPPED)
        assertEquals(stopped, state.copy(results = mapOf(stopped.id to stopped)).recommendation)
    }
}
