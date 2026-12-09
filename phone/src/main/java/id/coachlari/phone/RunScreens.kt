package id.coachlari.phone

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.PolylineOptions
import id.coachlari.core.Rating
import id.coachlari.core.RouteStatus
import id.coachlari.core.WorkoutData
import id.coachlari.core.WorkoutResult
import id.coachlari.core.clockText
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos

private val indonesia = Locale.forLanguageTag("id-ID")

@Composable
internal fun AccountScreen(vm: RunScreensViewModel, data: WorkoutData, back: () -> Unit) = PhonePage {
    val activity = LocalContext.current
    val identity by vm.identity.collectAsStateWithLifecycle()
    val pending by vm.busy.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val nodes by vm.nodes.collectAsStateWithLifecycle()
    var delete by rememberSaveable { mutableStateOf(false) }
    var watch by rememberSaveable { mutableStateOf<String?>(null) }
    Heading("Akun", back = back)

    if (identity == null) {
        Panel {
            Text("Masuk untuk menyimpan riwayat ke akun. Sesi tamu tetap tersimpan secara terpisah di perangkat ini.")
        }
        when {
            BuildConfig.DEMO -> {
                Text("Demo lokal memakai Firebase Emulator dan lokasi simulasi.")
                FullButton("Masuk sebagai Pelari A", !pending) { vm.demoLogin('a') }
                FullButton("Masuk sebagai Pelari B", !pending) { vm.demoLogin('b') }
            }
            vm.available -> FullButton("Masuk dengan Google", !pending) { vm.googleLogin(activity) }
            else -> Text("Konfigurasi Firebase staging belum tersedia. Anda tetap dapat berlatih.")
        }
    } else {
        Panel {
            Text(identity?.label.orEmpty(), fontWeight = FontWeight.Bold)
            Text(if (data.pairedUid == identity?.uid) "Profil jam telah dikonfirmasi." else "Jam belum dihubungkan untuk akun ini.")
        }
        FullButton("Cari jam yang terhubung", !pending, vm::findWatches)
        nodes.forEach { (id, label) ->
            OutlinedButton(onClick = { watch = id }, enabled = !pending, modifier = Modifier.fillMaxWidth()) {
                Text("Hubungkan $label")
            }
        }
        TextButton(onClick = vm::retrySync, enabled = !pending) { Text("Sinkronkan kembali") }
        TextButton(onClick = { vm.signOut(activity) }, enabled = !pending) { Text("Keluar") }
        TextButton(onClick = { delete = true }, enabled = !pending) { Text("Hapus akun dan data") }
    }
    status?.let { Text(it, color = GrayGreen) }
    if (watch != null) {
        AlertDialog(onDismissRequest = { watch = null }, title = { Text("Hubungkan jam?") },
            text = { Text("Hasil sesi baru di jam akan ditautkan ke akun yang sedang aktif di HP.") },
            confirmButton = {
                TextButton(onClick = { watch?.let(vm::pair); watch = null }) { Text("Hubungkan") }
            }, dismissButton = { TextButton(onClick = { watch = null }) { Text("Batal") } })
    }
    if (delete) {
        AlertDialog(onDismissRequest = { delete = false }, title = { Text("Hapus akun secara permanen?") },
            text = { Text("Akun, ringkasan, dan rute akan dihapus. Masuk ulang diperlukan untuk memastikan kepemilikan akun.") },
            confirmButton = { TextButton(onClick = { delete = false; vm.deleteAccount(activity) }) { Text("Hapus akun") } },
            dismissButton = { TextButton(onClick = { delete = false }) { Text("Batal") } })
    }
}

@Composable
internal fun CalendarHistory(vm: RunScreensViewModel, uid: String?, open: (String) -> Unit) = PhonePage {
    var selected by rememberSaveable(uid) { mutableStateOf(LocalDate.now().toString()) }
    var monthText by rememberSaveable(uid) { mutableStateOf(YearMonth.now().toString()) }
    var limit by rememberSaveable(selected, uid) { mutableStateOf(15) }
    val day = LocalDate.parse(selected)
    val month = YearMonth.parse(monthText)
    val days by remember(uid, month) { vm.days(uid, month) }.collectAsStateWithLifecycle(emptyList())
    val sessions by remember(uid, day, limit) { vm.sessions(uid, day, limit) }.collectAsStateWithLifecycle(emptyList())
    LaunchedEffect(uid, month) { vm.refreshMonth(uid, month) }

    Heading("Riwayat latihan", if (uid == null) "Sesi tamu di perangkat ini" else "Sesi akun dari HP dan jam")
    Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                val previous = month.minusMonths(1)
                monthText = previous.toString()
                selected = previous.atDay(1).toString()
            }) { Text("‹", Modifier.semantics { contentDescription = "Bulan sebelumnya" }) }
            Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", indonesia)),
                Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            TextButton(onClick = {
                val next = month.plusMonths(1)
                monthText = next.toString()
                selected = next.atDay(1).toString()
            }) { Text("›", Modifier.semantics { contentDescription = "Bulan berikutnya" }) }
        }
        Row(Modifier.fillMaxWidth()) {
            for (week in listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(week, style = MaterialTheme.typography.labelSmall) }
            }
        }
        val offset = month.atDay(1).dayOfWeek.value - 1
        val cells = (offset + month.lengthOfMonth() + 6) / 7
        repeat(cells) { row ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { column ->
                    val number = row * 7 + column - offset + 1
                    Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        if (number in 1..month.lengthOfMonth()) {
                            val date = month.atDay(number)
                            val marked = date.toString() in days
                            TextButton(onClick = { selected = date.toString() },
                                modifier = Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (day == date) Lime else Color.Transparent)
                                    .semantics { contentDescription = "$number${if (marked) ", ada latihan" else ""}" },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(number.toString(), style = MaterialTheme.typography.labelMedium)
                                    if (marked) Text("•", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    Text(day.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", indonesia)), fontWeight = FontWeight.Bold)
    if (sessions.isEmpty()) Text("Belum ada sesi untuk tanggal ini.", color = GrayGreen)
    sessions.forEach { row ->
        val result = row.result()
        OutlinedButton(onClick = { open(result.id) }, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                Text("${result.status.title} · ${result.activeMs.clockText()}", fontWeight = FontWeight.SemiBold)
                Text("${result.device.title} · ${result.mode.title} · ${result.routeStatus.title}")
                if (uid != null) Text(if (row.confirmed) "Tersinkron" else "Tersimpan lokal")
            }
        }
    }
    if (sessions.size >= limit) TextButton(onClick = { limit += 15 }) { Text("Lihat sesi berikutnya") }
}

@Composable
internal fun RunDetail(vm: RunScreensViewModel, uid: String?, id: String, back: () -> Unit) = PhonePage {
    val row by remember(uid, id) { vm.run(uid, id) }.collectAsStateWithLifecycle(null)
    val segments by remember(uid, id) { vm.segments(uid, id) }.collectAsStateWithLifecycle(emptyList())
    val result = row?.result()
    LaunchedEffect(uid, id, result?.id) { if (result != null) vm.refreshRoute(uid, id) }
    Heading("Detail sesi", back = back)
    if (result == null) {
        Text("Ringkasan tidak tersedia pada akun ini.")
        return@PhonePage
    }
    val whenStarted = Instant.ofEpochMilli(result.startedAt).atZone(ZoneId.of(result.zoneId))
    Panel {
        Text(whenStarted.toLocalDateTime().displayDate(), fontWeight = FontWeight.Bold)
        Text("${result.status.title} · ${result.device.title} · ${result.mode.title}")
        Text("Durasi aktif ${result.activeMs.clockText()}")
        Text(result.routeStatus.title)
        result.distanceM?.let { Text("Jarak rekaman ${"%.2f".format(indonesia, it / 1000)} km") }
        result.averagePaceMs?.let { Text("Pace rata-rata ${it.clockText()} / km") }
        result.rating?.takeUnless { it == Rating.SKIPPED }?.let { Text("Penilaian ${it.title}") }
        if (uid != null) Text(if (row?.confirmed == true) "Tersinkron" else "Tersimpan lokal")
    }
    when {
        result.routeStatus == RouteStatus.NONE -> Text("Sesi ini tidak memiliki lintasan.")
        segments.isEmpty() -> Text("Lintasan belum tersedia di perangkat ini. Buka kembali saat terhubung.")
        else -> {
            if (BuildConfig.DEMO) Text("Rute simulasi")
            RouteMap(segments)
            if (result.routeStatus == RouteStatus.PARTIAL) Text("Lintasan parsial. Jarak dihitung dari segmen yang terekam.")
        }
    }
}

@Composable
private fun RouteMap(segments: List<List<Pair<Double, Double>>>) {
    val context = LocalContext.current
    val connected = context.getSystemService(ConnectivityManager::class.java).activeNetwork != null
    val maps = !BuildConfig.DEMO && BuildConfig.MAPS_API_KEY.isNotBlank() && connected
    var showBase by remember(maps) { mutableStateOf(maps) }
    if (maps) TextButton(onClick = { showBase = !showBase }) {
        Text(if (showBase) "Lihat pratinjau offline" else "Buka peta dasar")
    }
    if (showBase) OnlineMap(segments) else PreviewRoute(segments)
}

@Composable
private fun PreviewRoute(segments: List<List<Pair<Double, Double>>>) {
    val points = segments.flatten()
    val minY = points.minOf { it.first }
    val maxY = points.maxOf { it.first }
    val originX = points.first().second
    fun relative(lon: Double) = ((lon - originX + 540.0) % 360.0) - 180.0
    val xScale = cos(Math.toRadians((minY + maxY) / 2)).coerceAtLeast(0.01)
    val minX = points.minOf { relative(it.second) }
    val maxX = points.maxOf { relative(it.second) }
    Text("Pratinjau lintasan")
    Canvas(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(22.dp)).background(Panel)
        .semantics { contentDescription = "Lintasan dengan ${segments.size} segmen" }) {
        val padding = 23.dp.toPx()
        val w = (maxX - minX).coerceAtLeast(0.00001) * xScale
        val h = (maxY - minY).coerceAtLeast(0.00001)
        val scale = minOf((size.width - padding * 2) / w, (size.height - padding * 2) / h)
        fun point(value: Pair<Double, Double>): Offset = Offset(
            size.width / 2 + ((relative(value.second) - (minX + maxX) / 2) * xScale * scale).toFloat(),
            size.height / 2 - ((value.first - (minY + maxY) / 2) * scale).toFloat(),
        )
        for (segment in segments) for ((a, b) in segment.zipWithNext()) {
            drawLine(Forest, point(a), point(b), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
        }
        drawCircle(Forest, 5.dp.toPx(), point(points.first()))
        drawCircle(Forest, 5.dp.toPx(), point(points.last()))
    }
}

@Composable
private fun OnlineMap(segments: List<List<Pair<Double, Double>>>) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember(context) { MapView(context) }
    DisposableEffect(view, lifecycle) {
        view.onCreate(null)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onResume()
        var started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        var resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!started) { view.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> if (!resumed) { view.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> if (resumed) { view.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> if (started) { view.onStop(); started = false }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (resumed) view.onPause()
            if (started) view.onStop()
            view.onDestroy()
        }
    }
    AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(22.dp)))
    LaunchedEffect(view, segments) {
        view.getMapAsync { map ->
            map.clear()
            val bounds = LatLngBounds.builder()
            for (segment in segments) {
                val coordinates = segment.map { LatLng(it.first, it.second).also(bounds::include) }
                map.addPolyline(PolylineOptions().addAll(coordinates).color(0xff24543b.toInt()).width(12f))
            }
            view.post {
                if (view.width > 0 && view.height > 0) map.moveCamera(
                    CameraUpdateFactory.newLatLngBounds(bounds.build(), view.width, view.height, 36),
                )
            }
        }
    }
}
