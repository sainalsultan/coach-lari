package id.coachlari.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import dagger.hilt.android.AndroidEntryPoint
import id.coachlari.core.Rating
import id.coachlari.core.WorkoutStatus
import id.coachlari.core.WorkoutService
import id.coachlari.core.WorkoutMode
import id.coachlari.core.WorkoutViewModel
import id.coachlari.core.clockText
import kotlinx.coroutines.flow.MutableStateFlow

private val Accent = Color(0xFFDDF989)
private val WearColors = ColorScheme(primary = Accent, onPrimary = Color(0xFF172515))

@AndroidEntryPoint
class WearActivity : ComponentActivity() {
    private val workout: WorkoutViewModel by viewModels()
    private val endRequested = MutableStateFlow(false)
    private var chosenMode: WorkoutMode? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        requestLocationOrStart()
    }
    private val location = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startChosenMode()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleLink(intent)
        chosenMode = savedInstanceState?.getString("chosenMode")?.let(WorkoutMode::valueOf)
        setContent {
            MaterialTheme(colorScheme = WearColors) {
                AppScaffold {
                    WearWorkout(workout, endRequested, ::start)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLink(intent)
    }

    private fun handleLink(intent: Intent) {
        if (intent.getBooleanExtra(WorkoutService.CONFIRM_STOP, false)) endRequested.value = true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("chosenMode", chosenMode?.name)
        super.onSaveInstanceState(outState)
    }

    private fun start(mode: WorkoutMode) {
        if (chosenMode != null) return
        chosenMode = mode
        val preferences = getPreferences(MODE_PRIVATE)
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !preferences.getBoolean("notifications_requested", false)
        ) {
            preferences.edit { putBoolean("notifications_requested", true) }
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestLocationOrStart()
        }
    }

    private fun requestLocationOrStart() {
        val needed = if (BuildConfig.DEMO) listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            else listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACTIVITY_RECOGNITION)
        if (chosenMode == WorkoutMode.OUTDOOR && needed.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            location.launch((needed + Manifest.permission.ACCESS_COARSE_LOCATION).toTypedArray())
        } else startChosenMode()
    }

    private fun startChosenMode() {
        chosenMode?.let { workout.start(mode = it) }
        chosenMode = null
    }
}

@Composable
private fun WearWorkout(workout: WorkoutViewModel, endRequested: MutableStateFlow<Boolean>, start: (WorkoutMode) -> Unit) {
    val state by workout.state.collectAsStateWithLifecycle()
    val error by workout.error.collectAsStateWithLifecycle()
    val endFromNotification by endRequested.collectAsStateWithLifecycle()
    val data = state?.data
    val active = data?.active
    val summary = data?.summary
    var confirm by rememberSaveable(active?.id) { mutableStateOf(false) }
    var privacy by rememberSaveable { mutableStateOf(false) }
    var outdoor by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(endFromNotification, active?.id) {
        if (endFromNotification && data != null) {
            confirm = active != null
            endRequested.value = false
        }
    }
    BackHandler(confirm || privacy || outdoor) {
        confirm = false
        privacy = false
        outdoor = false
    }

    when {
        error != null -> WatchPage("error") {
            item { WatchLabel(error.orEmpty()) }
            item { WatchButton("Tutup", onClick = workout::clearError) }
        }
        confirm && active != null -> WatchPage("confirm") {
            item { WatchLabel("Akhiri latihan?", prominent = true) }
            item { WatchButton("Akhiri") { confirm = false; workout.stop() } }
            item { WatchButton("Kembali", secondary = true) { confirm = false } }
        }
        active != null -> WatchPage("active") {
            val paused = active.runningSince == null
            val countdown = state?.countdown
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    if (paused) WatchLabel("Dijeda")
                    WatchLabel(countdown?.phase?.kind?.title ?: "Menyelesaikan", prominent = true)
                    Text(
                        (countdown?.remainingMs ?: 0).clockText(roundUp = true),
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.displayLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            item { WatchButton(if (paused) "Lanjut" else "Jeda", onClick = if (paused) workout::resume else workout::pause) }
            item { WatchButton("Akhiri latihan", secondary = true) { confirm = true } }
        }
        summary != null -> WatchPage("summary") {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    WatchLabel(summary.status.title, prominent = true)
                    WatchLabel("${summary.activeMs.clockText()} aktif")
                    WatchLabel(summary.routeStatus.title)
                }
            }
            item { WatchLabel("Bagaimana rasanya?") }
            if (summary.status == WorkoutStatus.INTERRUPTED) {
                item {
                    WatchButton("Mulai ulang", secondary = true) { workout.restart(summary.id) }
                }
            }
            Rating.entries.forEach { rating ->
                item(key = rating.name) {
                    WatchButton(rating.title, secondary = rating == Rating.SKIPPED) { workout.rate(summary.id, rating) }
                }
            }
        }
        privacy -> WatchPage("privacy") {
            item { WatchLabel("Privasi", prominent = true) }
            item { WatchLabel("Hasil latihan disimpan di jam. Ketika dipasangkan, Coach Lari menyinkronkan hasil dan template ke HP melalui Wear OS Data Layer.") }
            item { WatchLabel("Lokasi presisi dipakai saat sesi Luar Ruangan aktif. Hapus akun dan data yang tersinkron melalui HP.") }
            item { WatchButton("Kembali", secondary = true) { privacy = false } }
        }
        outdoor -> WatchPage("outdoor") {
            item { WatchLabel("Luar Ruangan", prominent = true) }
            item { WatchLabel("Lokasi jam dipakai saat sesi aktif. Tanpa izin lokasi, timer tetap berjalan.") }
            item { WatchButton("Mulai") { outdoor = false; start(WorkoutMode.OUTDOOR) } }
            item { WatchButton("Kembali", secondary = true) { outdoor = false } }
        }
        data != null -> WatchPage("home") {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    WatchLabel("Coach Lari", prominent = true)
                    WatchLabel("${data.selection.template.title} · 20 menit")
                }
            }
            item { WatchButton("Dalam Ruangan") { start(WorkoutMode.INDOOR) } }
            item { WatchButton("Luar Ruangan") { outdoor = true } }
            item { WatchLabel(if (data.ownerUid == null) "Sesi tamu" else "Akun HP terhubung") }
            item { WatchLabel("1 getaran jalan · 2 joging") }
            item { WatchButton("Privasi", secondary = true) { privacy = true } }
        }
        else -> WatchPage("loading") { item { WatchLabel("Memuat latihan…") } }
    }
}

@Composable
private fun WatchPage(page: String, content: TransformingLazyColumnScope.() -> Unit) {
    key(page) {
        val scroll = rememberTransformingLazyColumnState()
        ScreenScaffold(
            scrollState = scroll,
            contentPadding = PaddingValues(top = 35.dp, bottom = 27.dp, start = 26.dp, end = 26.dp),
        ) { padding ->
            TransformingLazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = scroll,
                contentPadding = padding,
                verticalArrangement = Arrangement.spacedBy(5.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun WatchLabel(label: String, prominent: Boolean = false) {
    Text(
        label,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        color = if (prominent) Accent else Color.White,
        style = if (prominent) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun WatchButton(label: String, secondary: Boolean = false, onClick: () -> Unit) {
    val text: @Composable () -> Unit = {
        Text(label, Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
    if (secondary) {
        FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), label = { text() })
    } else {
        Button(onClick = onClick, modifier = Modifier.fillMaxWidth(), label = { text() })
    }
}
