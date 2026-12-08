package id.coachlari.phone

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import id.coachlari.core.ActiveWorkout
import id.coachlari.core.PhaseKind
import id.coachlari.core.WorkoutDevice
import id.coachlari.core.WorkoutEnvironment
import javax.inject.Inject
import javax.inject.Singleton

@HiltAndroidApp
class PhoneApp : Application()

@Module
@InstallIn(SingletonComponent::class)
abstract class PhoneModule {
    @Binds abstract fun environment(environment: PhoneEnvironment): WorkoutEnvironment
}

@Singleton
class PhoneEnvironment @Inject constructor(
    @ApplicationContext private val context: Context,
    private val schedule: Planner,
) : WorkoutEnvironment {
    override val activity = PhoneActivity::class.java
    override val device = WorkoutDevice.PHONE
    private var player: MediaPlayer? = null

    override suspend fun started(workout: ActiveWorkout) {
        workout.scheduledId?.let { schedule.consume(it) }
    }

    override fun cue(kind: PhaseKind) {
        silence()
        val clip = when (kind) {
            PhaseKind.WARM_UP -> R.raw.warm_up
            PhaseKind.JOG -> R.raw.jog
            PhaseKind.WALK -> R.raw.walk
            PhaseKind.COOL_DOWN -> R.raw.cool_down
        }
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        try {
            val audio = MediaPlayer.create(context, clip, attributes, 0) ?: return
            player = audio
            audio.setOnCompletionListener { if (player === it) silence() }
            audio.start()
        } catch (error: IllegalStateException) {
            Log.w("CoachLari", "Klip panduan tidak dapat diputar", error)
            silence()
        }
    }

    override fun silence() {
        player?.release()
        player = null
    }
}
