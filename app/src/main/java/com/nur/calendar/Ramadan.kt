package com.nur.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

// ───────────────────────── Ramadan tab ─────────────────────────

@Composable
fun RamadanScreen(state: AppState) {
    val today = remember { LocalDate.now() }
    val data = state.data
    val fc = remember(data) { Forecast(data, today) }
    val viewer = data.syncRole == "viewer"
    var adding by remember { mutableStateOf(false) }
    val fmt = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    val totalOwed = data.ramadans.sumOf { ramadanOwed(data, it) }
    val totalDone = data.ramadans.sumOf { it.madeUp }
    val remaining = (totalOwed - totalDone).coerceAtLeast(0)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Ramadan",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )

        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = RamadanGold)
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Fasts to make up", color = Ink)
                Text(
                    "$remaining",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = Ink
                )
                Text("Period days in Ramadan: $totalOwed · made up: $totalDone", fontSize = 13.sp, color = Ink)
            }
        }

        if (data.ramadans.isEmpty()) {
            Text(
                if (viewer) "No Ramadan dates have been added yet."
                else "Add the dates of Ramadan. The app counts the period days that fall inside it, so you know how many fasts to make up."
            )
        }

        data.ramadans.sortedByDescending { it.start }.forEach { r ->
            val owed = ramadanOwed(data, r)
            val predicted = ramadanPredicted(fc, r)
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Ramadan ${r.start.year}", fontWeight = FontWeight.Bold)
                    Text("${r.start.format(fmt)} – ${r.end.format(fmt)}", fontSize = 13.sp)
                    Text(
                        "Period days in Ramadan: $owed" + if (predicted > 0) "  (+$predicted predicted)" else ""
                    )
                    if (viewer) {
                        Text("Fasts made up: ${r.madeUp}")
                    } else {
                        Stepper("Fasts made up", r.madeUp, 0..owed) { state.setMadeUp(r, it) }
                        TextButton(onClick = { state.removeRamadan(r) }) { Text("Remove") }
                    }
                }
            }
        }

        if (!viewer) {
            Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
                Text("🌙  Add Ramadan dates")
            }
        }
    }

    if (adding) {
        AddRamadanDialog(onAdd = { s, e -> state.addRamadan(s, e) }) { adding = false }
    }
}

@Composable
fun AddRamadanDialog(onAdd: (LocalDate, LocalDate) -> Unit, onDismiss: () -> Unit) {
    var start by remember { mutableStateOf(LocalDate.now()) }
    var end by remember { mutableStateOf(LocalDate.now().plusDays(29)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ramadan dates") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("First day", start) {
                    start = it
                    if (end.isBefore(it)) end = it.plusDays(29)
                }
                DateField("Last day", end) { end = it }
                if (end.isBefore(start)) {
                    Text("The last day must be after the first day.", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !end.isBefore(start),
                onClick = {
                    onAdd(start, end)
                    onDismiss()
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ───────────────────────── Confirm predicted period ─────────────────────────

@Composable
fun ConfirmCard(
    start: LocalDate,
    len: Int,
    onYes: () -> Unit,
    onDifferent: () -> Unit,
    onLater: () -> Unit
) {
    val fmt = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)
    val end = start.plusDays((len - 1).toLong())
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFE9B0))
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Was the prediction right?", fontWeight = FontWeight.Bold, color = Ink)
            Text(
                "Your period was predicted to start on ${start.format(fmt)} and last about $len days (until ${end.format(fmt)}).",
                color = Ink
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onYes, modifier = Modifier.weight(1f)) { Text("Yes, correct") }
                OutlinedButton(onClick = onDifferent, modifier = Modifier.weight(1f)) { Text("Different date") }
            }
            TextButton(onClick = onLater) { Text("Not yet – ask me tomorrow") }
        }
    }
}

@Composable
fun ActualPeriodDialog(defaultLen: Int, onSave: (LocalDate, Int) -> Unit, onDismiss: () -> Unit) {
    var start by remember { mutableStateOf(LocalDate.now()) }
    var len by remember { mutableIntStateOf(defaultLen) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("When did your period start?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("Start date", start) { start = it }
                Stepper("Number of days", len, 1..10) { len = it }
                Spacer(Modifier.height(2.dp))
                Text(
                    "You can still tap single days on the calendar to adjust them later.",
                    fontSize = 12.sp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(start, len)
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ───────────────────────── Date picking ─────────────────────────

@Composable
fun DateField(label: String, date: LocalDate, onChange: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Text("$label: ${date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))}")
    }
    if (open) {
        DatePickDialog(date, onChange) { open = false }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickDialog(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val st = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                st.selectedDateMillis?.let {
                    onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    ) {
        DatePicker(state = st)
    }
}
