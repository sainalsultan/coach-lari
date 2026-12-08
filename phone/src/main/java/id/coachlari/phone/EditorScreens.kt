package id.coachlari.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun dayName(day: Int): String =
    listOf("Senin", "Selasa", "Rabu", "Kamis", "Jumat", "Sabtu", "Minggu")[day - 1]

internal fun minuteLabel(minute: Int): String =
    "%02d.%02d".format(Locale.ROOT, minute / 60, minute % 60)

@Composable
fun WeeklyEditor(initial: Map<Int, Int>, save: (Map<Int, Int>) -> Unit, back: () -> Unit) = PhonePage {
    var minutes by rememberSaveable { mutableStateOf(IntArray(7) { initial[it + 1] ?: -1 }) }
    var editDay by rememberSaveable { mutableIntStateOf(-1) }
    Heading("Atur jadwal", "Centang hari latihan, lalu pilih jamnya.", back)
    Panel {
        minutes.forEachIndexed { index, time ->
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Checkbox(checked = time >= 0, onCheckedChange = { selected ->
                    minutes = minutes.copyOf().apply { set(index, if (selected) 360 else -1) }
                })
                Text(dayName(index + 1), Modifier.weight(1f), fontWeight = FontWeight.Medium)
                TextButton(onClick = { editDay = index }, enabled = time >= 0) {
                    Text(if (time >= 0) minuteLabel(time) else "—")
                }
            }
        }
    }
    val selected = minutes.indices
        .filter { minutes[it] >= 0 }
        .associate { index -> index + 1 to minutes[index] }
    FullButton("Simpan jadwal", enabled = selected.isNotEmpty()) { save(selected) }
    if (editDay in minutes.indices) {
        TimeDialog(minutes[editDay].coerceAtLeast(0), cancel = { editDay = -1 }) { value ->
            minutes = minutes.copyOf().apply { set(editDay, value) }
            editDay = -1
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveEditor(
    occurrence: Occurrence?,
    state: ScheduleScreenState,
    save: (LocalDateTime) -> Unit,
    back: () -> Unit,
) = PhonePage {
    Heading("Pindah jadwal", "Perubahan berlaku untuk sesi ini saja.", back)
    if (occurrence == null) {
        Text("Sesi ini sudah tidak terjadwal.")
        return@PhonePage
    }
    val now = Instant.ofEpochMilli(state.now).atZone(state.zone).toLocalDateTime()
    val tomorrow = suggestedMove(state.now, state.zone)
    val previous = occurrence.dateTime(state.zone)
    val initial = if (previous.isAfter(now)) previous else tomorrow
    var day by rememberSaveable(occurrence.id) { mutableLongStateOf(initial.toLocalDate().toEpochDay()) }
    var minute by rememberSaveable(occurrence.id) { mutableIntStateOf(initial.hour * 60 + initial.minute) }
    var editingDate by rememberSaveable { mutableStateOf(false) }
    var editingTime by rememberSaveable { mutableStateOf(false) }
    val date = LocalDate.ofEpochDay(day)
    val selected = date.atTime(minute / 60, minute % 60)
    val format = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.forLanguageTag("id-ID"))

    Panel {
        Text("Waktu semula · ${previous.displayDate()}")
        OutlinedButton(onClick = { editingDate = true }, modifier = Modifier.fillMaxWidth()) {
            Text(date.format(format))
        }
        OutlinedButton(onClick = { editingTime = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Pukul ${minuteLabel(minute)}")
        }
    }
    FullButton("Simpan perubahan", enabled = selected.atZone(state.zone).toInstant().toEpochMilli() > state.now) {
        save(selected)
    }
    if (editingDate) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = day * DAY_MS,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    utcTimeMillis >= now.toLocalDate().toEpochDay() * DAY_MS
            },
        )
        DatePickerDialog(
            onDismissRequest = { editingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let {
                        day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
                    }
                    editingDate = false
                }) { Text("Pilih") }
            },
            dismissButton = { TextButton(onClick = { editingDate = false }) { Text("Batal") } },
        ) { DatePicker(state = picker) }
    }
    if (editingTime) TimeDialog(minute, cancel = { editingTime = false }) {
        minute = it
        editingTime = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(minute: Int, cancel: () -> Unit, select: (Int) -> Unit) {
    val picker = rememberTimePickerState(
        initialHour = minute / 60,
        initialMinute = minute % 60,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text("Jam latihan") },
        text = {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TimeInput(state = picker)
            }
        },
        confirmButton = {
            TextButton(onClick = { select(picker.hour * 60 + picker.minute) }) { Text("Pilih") }
        },
        dismissButton = { TextButton(onClick = cancel) { Text("Batal") } },
    )
}

private const val DAY_MS = 86_400_000L
