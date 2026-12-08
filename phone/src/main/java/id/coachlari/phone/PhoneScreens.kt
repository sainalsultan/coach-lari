package id.coachlari.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import id.coachlari.core.Rating
import id.coachlari.core.WorkoutData
import id.coachlari.core.WorkoutResult
import id.coachlari.core.WorkoutScreenState
import id.coachlari.core.WorkoutStatus
import id.coachlari.core.WORKOUT_LENGTH_MS
import id.coachlari.core.clockText
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Indonesian = Locale.forLanguageTag("id-ID")
private val dateFormat = DateTimeFormatter.ofPattern("EEEE, d MMM · HH.mm", Indonesian)

internal fun LocalDateTime.displayDate(): String = dateFormat.format(this)

@Composable
internal fun PhonePage(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

@Composable
internal fun Heading(title: String, subtitle: String? = null, back: (() -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        back?.let { TextButton(onClick = it) { Text("‹ Kembali") } }
        Text(title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, color = GrayGreen, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
    ) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(7.dp), content = content)
    }
}

@Composable
private fun PanelTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
internal fun FullButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
    ) { Text(label) }
}

@Composable
fun HomeScreen(
    data: WorkoutData,
    calendar: ScheduleScreenState,
    notifications: Boolean,
    requestNotifications: () -> Unit,
    prepare: (String?) -> Unit,
    edit: () -> Unit,
    move: (String) -> Unit,
    privacy: () -> Unit,
    recommendation: (String, Boolean) -> Unit,
) = PhonePage {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("Coach Lari", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        TextButton(onClick = privacy) { Text("Privasi") }
    }
    Heading("Ayo lari hari ini", "Latihan interval untuk membangun rutinitas.")
    val missed = calendar.schedule.missed(calendar.now, calendar.zone)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = Forest, contentColor = Color.White),
    ) {
        Box {
            Canvas(Modifier.matchParentSize()) {
                repeat(4) { track ->
                    val offset = track * 12.dp.toPx()
                    drawOval(
                        color = Lime.copy(alpha = 0.13f),
                        topLeft = Offset(size.width * .61f + offset, -size.height * .2f + offset),
                        size = Size(size.width * .66f - offset, size.height * .86f - offset),
                        style = Stroke(1.5.dp.toPx()),
                    )
                }
            }
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(data.selection.template.title, color = Lime, style = MaterialTheme.typography.labelLarge)
                Text("20 menit", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
                Text(data.selection.template.description, color = SoftWhite)
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = { prepare(missed?.id) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Forest),
                ) { Text("Mulai sesi", fontWeight = FontWeight.Bold) }
            }
        }
    }
    data.recommendation?.let { suggestion ->
        Panel {
            PanelTitle("Coba versi lebih ringan")
            Text("Anda menilai sesi Standar terasa berat. Versi ini memperpendek setiap joging menjadi 30 detik.")
            FullButton("Pakai versi lebih ringan") { recommendation(suggestion.id, true) }
            TextButton(onClick = { recommendation(suggestion.id, false) }) { Text("Tetap Standar") }
        }
    }
    Panel {
        PanelTitle("Jadwal berikutnya")
        val next = calendar.schedule.next(calendar.now, calendar.zone)
        if (next == null) {
            Text("Pilih hari dan jam latihan setiap minggu.")
            TextButton(onClick = edit) { Text("Atur jadwal") }
        } else {
            Text(next.dateTime(calendar.zone).displayDate(), style = MaterialTheme.typography.titleLarge)
        }
    }
    if (missed != null) {
        Panel {
            PanelTitle("Sesi terlewat")
            Text(missed.dateTime(calendar.zone).displayDate())
            TextButton(onClick = { move(missed.id) }) { Text("Pindah jadwal") }
        }
    }
    if (calendar.schedule.weekly.isNotEmpty() && !notifications) NotificationPanel(requestNotifications)
}

@Composable
fun ScheduleScreen(
    state: ScheduleScreenState,
    notifications: Boolean,
    requestNotifications: () -> Unit,
    edit: () -> Unit,
    move: (String) -> Unit,
) = PhonePage {
    Heading("Jadwal latihan", "Pilih satu waktu latihan untuk setiap hari yang aktif.")
    val days = state.schedule.weekly
    if (days.isEmpty()) {
        Panel {
            PanelTitle("Jadwal belum diatur")
            Text("Mulai dengan Senin, Rabu, dan Sabtu pukul 06.00. Semua hari dan jam bisa diubah.")
        }
    } else {
        Panel {
            for ((day, minute) in days.toSortedMap()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(dayName(day), fontWeight = FontWeight.Medium)
                    Text(minuteLabel(minute), color = GrayGreen)
                }
            }
        }
        val upcoming = state.schedule.next(state.now, state.zone)
        val missed = state.schedule.missed(state.now, state.zone)
        listOf("Berikutnya" to upcoming, "Terlewat" to missed).forEach { (label, occurrence) ->
            if (occurrence != null) {
                Panel {
                    PanelTitle(label)
                    Text(occurrence.dateTime(state.zone).displayDate())
                    TextButton(onClick = { move(occurrence.id) }) { Text("Pindah jadwal") }
                }
            }
        }
    }
    FullButton(if (days.isEmpty()) "Atur jadwal" else "Ubah jadwal mingguan", onClick = edit)
    if (days.isNotEmpty() && !notifications) NotificationPanel(requestNotifications)
}

@Composable
private fun NotificationPanel(request: () -> Unit) = Panel {
    PanelTitle("Pengingat belum aktif")
    Text("Aktifkan notifikasi latihan agar Coach Lari bisa mengingatkan Anda.")
    TextButton(onClick = request) { Text("Aktifkan pengingat") }
}

@Composable
fun PrepareScreen(
    data: WorkoutData,
    scheduled: LocalDateTime?,
    toggleVoice: () -> Unit,
    start: () -> Unit,
    back: () -> Unit,
) = PhonePage {
    Heading("Siap mulai?", scheduled?.displayDate(), back)
    Panel {
        PanelTitle("${data.selection.template.title} · 20 menit")
        Text("5 menit jalan pemanasan")
        Text(data.selection.template.description)
        Text("5 menit jalan pendinginan")
    }
    VoiceRow(data.voiceEnabled, toggleVoice)
    Text("Sesuaikan intensitas dengan kenyamanan Anda. Anda bisa menjeda atau mengakhiri sesi kapan saja.", color = GrayGreen)
    FullButton("Mulai latihan", onClick = start)
}

@Composable
fun ActiveScreen(
    state: WorkoutScreenState,
    toggleVoice: () -> Unit,
    pause: () -> Unit,
    resume: () -> Unit,
    stop: () -> Unit,
) = PhonePage {
    val active = state.data.active ?: return@PhonePage
    val countdown = state.countdown
    val paused = active.runningSince == null
    Heading(if (paused) "Latihan dijeda" else "Latihan berlangsung", active.template.title)
    Column(
        Modifier.fillMaxWidth().background(Forest, RoundedCornerShape(28.dp)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(countdown?.phase?.kind?.title ?: "Menyelesaikan", color = Lime, style = MaterialTheme.typography.headlineMedium)
        Text(
            (countdown?.remainingMs ?: 0).clockText(roundUp = true),
            color = Color.White, style = MaterialTheme.typography.displayLarge,
            fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
        )
        LinearProgressIndicator(
            progress = { (state.elapsed.toFloat() / WORKOUT_LENGTH_MS).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            color = Lime, trackColor = SoftWhite.copy(alpha = .2f),
        )
        Text("${state.elapsed.clockText()} / 20:00 aktif", color = SoftWhite)
    }
    FullButton(if (paused) "Lanjut" else "Jeda", onClick = if (paused) resume else pause)
    OutlinedButton(onClick = stop, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Akhiri latihan") }
    VoiceRow(state.data.voiceEnabled, toggleVoice)
}

@Composable
private fun VoiceRow(enabled: Boolean, toggle: () -> Unit) = Panel {
    Row(
        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            PanelTitle("Panduan suara")
            Text("Aba-aba di setiap pergantian fase", color = GrayGreen)
        }
        Switch(checked = enabled, onCheckedChange = { toggle() })
    }
}

@Composable
fun SummaryScreen(result: WorkoutResult, rate: (String, Rating) -> Unit, restart: (String) -> Unit) = PhonePage {
    Heading(result.status.title)
    Panel {
        PanelTitle("Durasi aktif")
        Text(result.activeMs.clockText(), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
        Text("${result.template.title} · ${result.device.title}")
    }
    if (result.status == WorkoutStatus.INTERRUPTED) {
        Text("Timer terputus. Durasi menampilkan catatan terakhir yang tersimpan.", color = GrayGreen)
        FullButton("Mulai ulang") { restart(result.id) }
    }
    PanelTitle("Bagaimana rasanya?")
    Rating.entries.filter { it != Rating.SKIPPED }.forEach { rating ->
        OutlinedButton(onClick = { rate(result.id, rating) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(rating.title)
        }
    }
    TextButton(onClick = { rate(result.id, Rating.SKIPPED) }) { Text("Lewati") }
}

@Composable
fun HistoryScreen(results: Collection<WorkoutResult>) {
    val ordered = results.sortedByDescending { it.endedAt }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(Modifier.padding(top = 16.dp)) { Heading("Riwayat latihan", "Sesi dari HP dan jam yang terhubung.") }
        }
        if (ordered.isEmpty()) {
            item {
                Panel {
                    PanelTitle("Belum ada sesi")
                    Text("Riwayat akan muncul setelah latihan pertama Anda.")
                }
            }
        }
        items(ordered, key = { it.id }) { result ->
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    PanelTitle(result.status.title)
                    Text(result.activeMs.clockText(), fontWeight = FontWeight.SemiBold)
                }
                Text(Instant.ofEpochMilli(result.startedAt).atZone(ZoneId.systemDefault()).toLocalDateTime().displayDate())
                val rating = result.rating?.takeUnless { it == Rating.SKIPPED }?.title
                Text(listOfNotNull(result.device.title, result.template.title, rating).joinToString(" · "), color = GrayGreen)
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
fun PrivacyScreen(back: () -> Unit) = PhonePage {
    val browser = LocalUriHandler.current
    Heading("Privasi", back = back)
    Panel {
        PanelTitle("Data latihan")
        Text("Jadwal, durasi, status, perangkat, template, dan penilaian disimpan di perangkat Anda. Wear OS Data Layer menyinkronkan hasil latihan dan template melalui koneksi langsung atau relai terenkripsi Google.")
        HorizontalDivider()
        Text("Coach Lari tidak menggunakan akun, lokasi, sensor kesehatan, iklan, atau analitik. Pengingat memakai izin notifikasi Android.")
        HorizontalDivider()
        Text("Untuk menghapus data lokal, hapus penyimpanan Coach Lari dari setelan aplikasi di HP dan di jam yang digunakan.")
    }
    TextButton(onClick = {
        browser.openUri("https://github.com/sainalsultan/coach-lari/blob/main/docs/kebijakan-privasi.md")
    }) { Text("Buka kebijakan privasi lengkap") }
    Text("Coach Lari memberi panduan kebugaran umum. Hentikan latihan jika merasa tidak nyaman.", color = GrayGreen)
}
