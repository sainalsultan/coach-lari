package id.coachlari.core

import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow

fun simulatedRoute() = flow {
    val began = SystemClock.elapsedRealtime()
    while (true) {
        val now = SystemClock.elapsedRealtime()
        val seconds = (now - began) / 1000.0
        val leg = (seconds / 50).toInt()
        val progress = seconds % 50 * 0.000015
        val side = 0.00075
        val offset = when (leg % 4) {
            0 -> 0.0 to progress
            1 -> progress to side
            2 -> side to side - progress
            else -> side - progress to 0.0
        }
        emit(RouteFix(-5.1421 + offset.first, 119.4114 + offset.second, 5.0, now))
        delay(5_000)
    }
}
