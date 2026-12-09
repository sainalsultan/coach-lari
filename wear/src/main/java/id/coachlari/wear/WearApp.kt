package id.coachlari.wear

import android.Manifest
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import id.coachlari.core.PhaseKind
import id.coachlari.core.R as CoreR
import id.coachlari.core.WorkoutDevice
import id.coachlari.core.WorkoutEnvironment
import javax.inject.Inject
import javax.inject.Singleton

@HiltAndroidApp
class WearApp : Application()

@Module
@InstallIn(SingletonComponent::class)
abstract class WearModule {
    @Binds abstract fun environment(environment: WearEnvironment): WorkoutEnvironment
}

@Singleton
class WearEnvironment @Inject constructor(@ApplicationContext private val context: Context) : WorkoutEnvironment {
    override val activity = WearActivity::class.java
    override val device = WorkoutDevice.WATCH
    override fun fixes() = wearLocation(context)
    override fun locationServiceType(): Int =
        if (!BuildConfig.DEMO && Build.VERSION.SDK_INT >= 34 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) ==
            PackageManager.PERMISSION_GRANTED) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else 0
    private val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator

    override fun cue(kind: PhaseKind) {
        val effect = if (kind == PhaseKind.JOG) {
            VibrationEffect.createWaveform(longArrayOf(0, 165, 110, 165), -1)
        } else {
            VibrationEffect.createOneShot(230, VibrationEffect.DEFAULT_AMPLITUDE)
        }
        vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION))
    }

    override fun silence() = vibrator.cancel()

    override fun decorateNotification(
        builder: NotificationCompat.Builder,
        id: Int,
        title: String,
        open: PendingIntent,
    ) {
        val status = Status.Builder()
            .addTemplate("#phase#")
            .addPart("phase", Status.TextPart(title))
            .build()
        OngoingActivity.Builder(context, id, builder)
            .setStaticIcon(CoreR.drawable.ic_notification)
            .setTouchIntent(open)
            .setStatus(status)
            .build()
            .apply(context)
    }
}
