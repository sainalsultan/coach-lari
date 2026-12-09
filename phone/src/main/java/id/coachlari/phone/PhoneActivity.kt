package id.coachlari.phone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import id.coachlari.core.WorkoutViewModel
import id.coachlari.core.WorkoutMode
import id.coachlari.core.WorkoutService
import kotlinx.coroutines.flow.MutableStateFlow

internal val Forest = Color(0xFF182D23)
internal val Lime = Color(0xFFDDF989)
internal val Paper = Color(0xFFF5F6EF)
internal val Panel = Color(0xFFEBF0E6)
internal val GrayGreen = Color(0xFF546358)
internal val SoftWhite = Color(0xFFE5EEE0)

private val phoneColors = lightColorScheme(
    primary = Forest, onPrimary = Color.White,
    primaryContainer = Lime, onPrimaryContainer = Forest,
    secondaryContainer = Panel, onSecondaryContainer = Forest,
    background = Paper, onBackground = Forest,
    surface = Paper, onSurface = Forest,
    surfaceVariant = Panel, onSurfaceVariant = GrayGreen,
    outline = Color(0xFF77877A),
)

internal enum class Page(val title: String) {
    HOME("Beranda"), SCHEDULE("Jadwal"), HISTORY("Riwayat"),
    PREP("Persiapan"), ACTIVE("Latihan"), SUMMARY("Ringkasan"),
    EDIT("Atur jadwal"), MOVE("Pindah jadwal"), PRIVACY("Privasi"), ACCOUNT("Akun"), DETAIL("Detail sesi"),
}

@AndroidEntryPoint
class PhoneActivity : ComponentActivity() {
    private val workout: WorkoutViewModel by viewModels()
    private val planner: PlannerViewModel by viewModels()
    private val runs: RunScreensViewModel by viewModels()
    private var pendingLocation = false
    private var pendingScheduleId: String? = null
    private val location = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (pendingLocation) workout.start(pendingScheduleId, WorkoutMode.OUTDOOR)
        pendingLocation = false
        pendingScheduleId = null
    }
    private val reminderLink = MutableStateFlow<Pair<String, String>?>(null)
    private val endRequested = MutableStateFlow(false)
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        planner.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingLocation = savedInstanceState?.getBoolean("locationPending") ?: false
        pendingScheduleId = savedInstanceState?.getString("locationSchedule")
        if (savedInstanceState == null) handleLink(intent)
        setContent {
            MaterialTheme(colorScheme = phoneColors) {
                PhoneUi(workout, planner, runs, reminderLink, endRequested, ::requestNotifications, ::startWorkout)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("locationPending", pendingLocation)
        outState.putString("locationSchedule", pendingScheduleId)
        super.onSaveInstanceState(outState)
    }

    private fun startWorkout(scheduleId: String?, mode: WorkoutMode) {
        if (mode == WorkoutMode.OUTDOOR &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            if (pendingLocation) return
            pendingLocation = true
            pendingScheduleId = scheduleId
            location.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        } else {
            workout.start(scheduleId, mode)
        }
    }

    override fun onResume() {
        super.onResume()
        planner.refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLink(intent)
    }

    private fun handleLink(intent: Intent) {
        if (intent.getBooleanExtra(WorkoutService.CONFIRM_STOP, false)) endRequested.value = true
        val action = intent.action
        val id = intent.data?.getQueryParameter("id")
        if (id != null && (action == Planner.START || action == Planner.MOVE)) {
            reminderLink.value = action to id
        }
    }

    private fun requestNotifications() {
        val asked = getPreferences(MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 &&
            (!asked.getBoolean("notifications_requested", false) ||
                shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
        ) {
            asked.edit { putBoolean("notifications_requested", true) }
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }
}

@Composable
private fun PhoneUi(
    workout: WorkoutViewModel,
    planner: PlannerViewModel,
    runs: RunScreensViewModel,
    reminderLink: MutableStateFlow<Pair<String, String>?>,
    endRequested: MutableStateFlow<Boolean>,
    requestNotifications: () -> Unit,
    startWorkout: (String?, WorkoutMode) -> Unit,
) {
    val workoutState by workout.state.collectAsStateWithLifecycle()
    val identity by runs.identity.collectAsStateWithLifecycle()
    val scheduleState by planner.state.collectAsStateWithLifecycle()
    val notifications by planner.notificationsEnabled.collectAsStateWithLifecycle()
    val link by reminderLink.collectAsStateWithLifecycle()
    val endFromNotification by endRequested.collectAsStateWithLifecycle()
    val workoutError by workout.error.collectAsStateWithLifecycle()
    val plannerError by planner.error.collectAsStateWithLifecycle()

    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmStop by rememberSaveable { mutableStateOf(false) }
    val state = workoutState?.let { snapshot ->
        val data = snapshot.data
        if (data.ownerUid == identity?.uid) snapshot else snapshot.copy(
            data = data.copy(ownerUid = null, active = null, pendingSummary = null, results = emptyMap(),
                pairedUid = null, pendingByOwner = emptyMap(), selection = id.coachlari.core.TemplateSelection()),
            elapsed = 0,
        )
    }
    val planned = scheduleState

    LaunchedEffect(endFromNotification, state?.data?.active?.id) {
        if (endFromNotification && state != null) {
            confirmStop = state.data.active != null
            endRequested.value = false
        }
    }

    LaunchedEffect(link, planned) {
        val request = link ?: return@LaunchedEffect
        val schedule = planned?.schedule ?: return@LaunchedEffect
        if (schedule.occurrences.any { it.id == request.second }) {
            selectedId = request.second
            page = if (request.first == Planner.MOVE) Page.MOVE else Page.PREP
        }
        reminderLink.value = null
    }
    LaunchedEffect(state?.data?.active?.id, state?.data?.pendingSummary) {
        if (state?.data?.active != null || state?.data?.summary != null) {
            page = Page.HOME
            selectedId = null
        }
    }

    val actualPage = when {
        state?.data?.active != null -> Page.ACTIVE
        state?.data?.summary != null -> Page.SUMMARY
        else -> page
    }
    val tab = actualPage in listOf(Page.HOME, Page.SCHEDULE, Page.HISTORY)
    val backTo = when (actualPage) {
        Page.EDIT, Page.MOVE -> Page.SCHEDULE
        Page.DETAIL -> Page.HISTORY
        else -> Page.HOME
    }
    BackHandler(state?.data?.active == null && state?.data?.summary == null && page != Page.HOME) {
        page = backTo
        selectedId = null
    }

    Scaffold(
        containerColor = Paper,
        bottomBar = {
            if (tab) {
                NavigationBar(containerColor = Color.White) {
                    listOf(Page.HOME to "⌂", Page.SCHEDULE to "▦", Page.HISTORY to "≡").forEach { (destination, icon) ->
                        NavigationBarItem(
                            selected = actualPage == destination,
                            onClick = { page = destination },
                            icon = { Text(icon, style = MaterialTheme.typography.titleLarge) },
                            label = { Text(destination.title) },
                            alwaysShowLabel = true,
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().background(Paper).padding(padding), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 610.dp).fillMaxSize()) {
                if (state == null || planned == null) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                } else {
                    val occurrence = planned.schedule.occurrences.firstOrNull { it.id == selectedId }
                    when (actualPage) {
                        Page.HOME -> HomeScreen(
                            state.data, planned, notifications, requestNotifications,
                            prepare = { id -> selectedId = id; page = Page.PREP },
                            edit = { page = Page.EDIT },
                            move = { id -> selectedId = id; page = Page.MOVE },
                            privacy = { page = Page.PRIVACY },
                            account = { page = Page.ACCOUNT },
                            recommendation = workout::recommend,
                        )
                        Page.SCHEDULE -> ScheduleScreen(
                            planned, notifications, requestNotifications,
                            edit = { page = Page.EDIT },
                            move = { id -> selectedId = id; page = Page.MOVE },
                        )
                        Page.HISTORY -> key(state.data.ownerUid) {
                            CalendarHistory(runs, state.data.ownerUid) { id ->
                                detailId = id
                                page = Page.DETAIL
                            }
                        }
                        Page.DETAIL -> detailId?.let { id ->
                            key(state.data.ownerUid, id) { RunDetail(runs, state.data.ownerUid, id) { page = Page.HISTORY } }
                        }
                        Page.ACCOUNT -> AccountScreen(runs, state.data) { page = Page.HOME }
                        Page.PREP -> PrepareScreen(
                            state.data, occurrence?.dateTime(planned.zone), workout::toggleVoice,
                            start = { mode -> startWorkout(occurrence?.id, mode) },
                            back = { page = Page.HOME },
                        )
                        Page.ACTIVE -> ActiveScreen(
                            state, workout::toggleVoice, workout::pause, workout::resume,
                            stop = { confirmStop = true },
                        )
                        Page.SUMMARY -> state.data.summary?.let { SummaryScreen(it, workout::rate, workout::restart) }
                        Page.EDIT -> WeeklyEditor(
                            planned.schedule.weekly.ifEmpty { suggestedSchedule },
                            save = { planner.save(it) { page = Page.SCHEDULE } },
                            back = { page = backTo },
                        )
                        Page.MOVE -> MoveEditor(
                            occurrence, planned,
                            save = { dateTime ->
                                occurrence?.let { planner.move(it.id, dateTime) { page = Page.SCHEDULE } }
                            },
                            back = { page = backTo },
                        )
                        Page.PRIVACY -> PrivacyScreen { page = Page.HOME }
                    }
                }
            }
        }
    }
    if (confirmStop && state?.data?.active != null) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("Akhiri latihan?") },
            text = { Text("Durasi yang sudah dijalani akan disimpan di riwayat.") },
            confirmButton = { TextButton(onClick = { confirmStop = false; workout.stop() }) { Text("Akhiri") } },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Kembali") } },
        )
    }
    val error = workoutError ?: plannerError
    if (error != null) {
        val dismiss = { workout.clearError(); planner.dismissError() }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("Coach Lari") },
            text = { Text(error) },
            confirmButton = { TextButton(onClick = dismiss) { Text("Tutup") } },
        )
    }
}
