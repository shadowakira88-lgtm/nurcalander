package com.nur.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

// ───────────────────────── Calendar tab ─────────────────────────

@Composable
fun CalendarScreen(state: AppState, openSettings: () -> Unit) {
    val today = remember { LocalDate.now() }
    val data = state.data
    val fc = remember(data) { Forecast(data, today) }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var selected by remember { mutableStateOf<LocalDate?>(null) }
    val (headline, detail) = statusText(fc)
    val todayLogged = today in data.periodDays
    val viewer = data.syncRole == "viewer"
    var showActual by remember { mutableStateOf(false) }
    val pending = fc.pendingStart

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(
            "Nur Calendar",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(12.dp))

        state.update?.let { r ->
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = TealLight)
            ) {
                Row(
                    Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("New version available (${r.name})", Modifier.weight(1f), color = Ink)
                    TextButton(onClick = openSettings) { Text("Update") }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (viewer) {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "👀 Viewing the shared calendar (view only)\nLast updated: ${prettyTime(data.syncedAt)}",
                        Modifier.weight(1f),
                        fontSize = 13.sp
                    )
                    TextButton(onClick = { state.refreshSync() }) { Text("Refresh") }
                }
            }
            Spacer(Modifier.height(12.dp))
        } else if (pending != null) {
            ConfirmCard(
                start = pending,
                len = fc.periodLength,
                onYes = { state.logPeriod(pending, fc.periodLength) },
                onDifferent = { showActual = true },
                onLater = { state.snoozeUntil(today.plusDays(1)) }
            )
            Spacer(Modifier.height(12.dp))
        }

        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(headline, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Ink)
                Spacer(Modifier.height(4.dp))
                Text(detail, color = Ink)
            }
        }
        Spacer(Modifier.height(16.dp))

        // Month header
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { month = month.minusMonths(1) }) { Text("‹", fontSize = 22.sp) }
            Text(
                month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)),
                Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            TextButton(onClick = { month = month.plusMonths(1) }) { Text("›", fontSize = 22.sp) }
        }
        if (month != YearMonth.from(today)) {
            TextButton(
                onClick = { month = YearMonth.from(today) },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) { Text("Back to today") }
        }

        // Weekday labels
        val labels = if (data.mondayFirst) listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        else listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        Row(Modifier.fillMaxWidth()) {
            labels.forEach {
                Text(
                    it,
                    Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
        }
        Spacer(Modifier.height(4.dp))

        MonthGrid(month, fc, data, today) { if (!viewer) selected = it }

        Spacer(Modifier.height(12.dp))
        Legend()
        Spacer(Modifier.height(16.dp))

        if (!viewer) {
            Button(
                onClick = { state.setPeriodDay(today, !todayLogged) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (todayLogged) "Unmark today as period day" else "🩸  Period today") }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            "Predictions are estimates based on your logged cycles. They are not medical advice and cannot be used as contraception.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
        )
    }

    selected?.let { d ->
        DayDialog(d, state) { selected = null }
    }

    if (showActual) {
        ActualPeriodDialog(fc.periodLength, onSave = { s, n -> state.logPeriod(s, n) }) { showActual = false }
    }
}

@Composable
fun MonthGrid(
    month: YearMonth,
    fc: Forecast,
    data: AppData,
    today: LocalDate,
    onPick: (LocalDate) -> Unit
) {
    val first = month.atDay(1)
    val offset = if (data.mondayFirst) first.dayOfWeek.value - 1 else first.dayOfWeek.value % 7
    val days = month.lengthOfMonth()
    val rows = (offset + days + 6) / 7
    Column {
        for (r in 0 until rows) {
            Row(Modifier.fillMaxWidth()) {
                for (c in 0 until 7) {
                    val dayNum = r * 7 + c - offset + 1
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .padding(3.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (dayNum in 1..days) {
                            DayCell(month.atDay(dayNum), fc, data, today, onPick)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DayCell(
    date: LocalDate,
    fc: Forecast,
    data: AppData,
    today: LocalDate,
    onPick: (LocalDate) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val logged = date in data.periodDays
    val predicted = date in fc.predictedDays
    val ovulation = date in fc.ovulationDays
    val fertile = date in fc.fertileDays
    val ramadan = data.ramadans.any { !date.isBefore(it.start) && !date.isAfter(it.end) }
    val hasLog = data.logs[date]?.let { !it.isEmpty && (it.symptoms.isNotEmpty() || it.mood.isNotEmpty() || it.note.isNotBlank()) } ?: false

    val bg = when {
        logged -> cs.primary
        predicted -> cs.primaryContainer
        ovulation -> Teal
        fertile -> TealLight
        ramadan -> RamadanGold
        else -> Color.Transparent
    }
    val fg = when {
        logged -> cs.onPrimary
        ovulation && !predicted -> Color.White
        else -> cs.onSurface
    }
    val stroke: BorderStroke? = when {
        date == today -> BorderStroke(2.dp, Ink)
        predicted && !logged -> BorderStroke(1.dp, cs.primary)
        else -> null
    }

    Box(
        Modifier
            .fillMaxSize()
            .clip(CircleShape)
            .background(bg)
            .then(if (stroke != null) Modifier.border(stroke, CircleShape) else Modifier)
            .clickable { onPick(date) },
        contentAlignment = Alignment.Center
    ) {
        Text(
            date.dayOfMonth.toString(),
            color = fg,
            fontWeight = if (date == today) FontWeight.Bold else FontWeight.Normal
        )
        if (hasLog) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp)
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
        }
    }
}

@Composable
fun Legend() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        LegendItem(Rose, "Period")
        LegendItem(RoseLight, "Predicted")
        LegendItem(TealLight, "Fertile")
        LegendItem(Teal, "Ovulation")
        LegendItem(RamadanGold, "Ramadan")
    }
}

@Composable
fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 11.sp)
    }
}

// ───────────────────────── Day dialog ─────────────────────────

private val SYMPTOMS = listOf(
    "Cramps", "Headache", "Bloating", "Fatigue", "Backache",
    "Nausea", "Acne", "Cravings", "Mood swings", "Tender breasts"
)
private val MOODS = listOf("Happy", "Calm", "Sad", "Anxious", "Irritable", "Tired")
private val FLOWS = listOf("Light", "Medium", "Heavy")

@Composable
fun DayDialog(date: LocalDate, state: AppState, onDismiss: () -> Unit) {
    val existing = state.data.logs[date] ?: DayLog()
    var period by remember { mutableStateOf(date in state.data.periodDays) }
    var flow by remember { mutableIntStateOf(existing.flow) }
    var symptoms by remember { mutableStateOf(existing.symptoms) }
    var mood by remember { mutableStateOf(existing.mood) }
    var note by remember { mutableStateOf(existing.note) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(date.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Period day", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Switch(checked = period, onCheckedChange = { period = it })
                }
                if (period && state.data.ramadans.any { !date.isBefore(it.start) && !date.isAfter(it.end) }) {
                    Text("🌙 This day is in Ramadan, so it counts as a fast to make up.", fontSize = 12.sp)
                }
                if (period) {
                    Spacer(Modifier.height(8.dp))
                    Text("Flow", fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FLOWS.forEachIndexed { i, label ->
                            FilterChip(
                                selected = flow == i + 1,
                                onClick = { flow = if (flow == i + 1) 0 else i + 1 },
                                label = { Text(label, fontSize = 12.sp, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Symptoms", fontWeight = FontWeight.SemiBold)
                ChipGrid(
                    options = SYMPTOMS,
                    isSelected = { it in symptoms },
                    onClick = { symptoms = if (it in symptoms) symptoms - it else symptoms + it }
                )
                Spacer(Modifier.height(12.dp))
                Text("Mood", fontWeight = FontWeight.SemiBold)
                ChipGrid(
                    options = MOODS,
                    isSelected = { it == mood },
                    onClick = { mood = if (mood == it) "" else it }
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                state.setPeriodDay(date, period)
                state.saveLog(date, DayLog(if (period) flow else 0, symptoms, mood, note.trim()))
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ChipGrid(options: List<String>, isSelected: (String) -> Boolean, onClick: (String) -> Unit) {
    options.chunked(2).forEach { rowItems ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            rowItems.forEach { o ->
                FilterChip(
                    selected = isSelected(o),
                    onClick = { onClick(o) },
                    label = { Text(o, fontSize = 12.sp, maxLines = 1) },
                    modifier = Modifier.weight(1f)
                )
            }
            if (rowItems.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

// ───────────────────────── History tab ─────────────────────────

@Composable
fun HistoryScreen(state: AppState) {
    val today = remember { LocalDate.now() }
    val data = state.data
    val fc = remember(data) { Forecast(data, today) }
    val list = fc.periods.reversed()
    val fmt = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(
            "History",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(12.dp))

        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Row(Modifier.padding(16.dp)) {
                Stat("${fc.cycleLength}", "Avg cycle (days)", Modifier.weight(1f))
                Stat("${fc.periodLength}", "Avg period (days)", Modifier.weight(1f))
                Stat("${list.size}", "Periods logged", Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))

        if (list.isEmpty()) {
            Text("No periods logged yet. Go to the calendar and tap a day to start.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(list) { i, p ->
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                "${p.start.format(fmt)}",
                                fontWeight = FontWeight.SemiBold
                            )
                            val cycle = if (i > 0) {
                                "Cycle: ${ChronoUnit.DAYS.between(p.start, list[i - 1].start)} days"
                            } else {
                                "Current cycle"
                            }
                            Text("Period: ${p.length} days · $cycle", fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Ink)
        Text(label, fontSize = 11.sp, textAlign = TextAlign.Center, color = Ink)
    }
}

// ───────────────────────── Settings tab ─────────────────────────

@Composable
fun SettingsScreen(state: AppState) {
    val ctx = LocalContext.current
    val data = state.data
    val upd = state.update

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Settings",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )

        if (data.syncRole != "viewer") SectionCard("Cycle") {
            Stepper("Cycle length (days)", data.cycleLength, 20..45) { v -> state.change { it.copy(cycleLength = v) } }
            Stepper("Period length (days)", data.periodLength, 2..10) { v -> state.change { it.copy(periodLength = v) } }
            Text(
                "These are used until you have logged a few periods. After that, predictions use your own averages.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
        }

        SectionCard("Calendar") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Week starts on Monday", Modifier.weight(1f))
                Switch(
                    checked = data.mondayFirst,
                    onCheckedChange = { v -> state.change { it.copy(mondayFirst = v) } }
                )
            }
        }

        if (data.syncRole != "viewer") AccountCard(state)

        ShareCard(state)

        SectionCard("App update") {
            Text("Version ${BuildConfig.VERSION_NAME}")
            if (upd != null) {
                Text("New version available: ${upd.name}", fontWeight = FontWeight.SemiBold, color = Teal)
            }
            if (state.updateStatus.isNotEmpty()) {
                Text(state.updateStatus, fontSize = 13.sp)
            }
            if (state.downloading) {
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { state.checkUpdate(silent = false) },
                    enabled = !state.downloading
                ) { Text("Check for updates") }
                if (upd != null) {
                    Button(
                        onClick = { state.downloadAndInstall(ctx) },
                        enabled = !state.downloading
                    ) { Text("Update now") }
                }
            }
        }

        SectionCard("About") {
            Text("Nur Calendar 💗", fontWeight = FontWeight.SemiBold)
            Text(
                "Your data stays on this phone. Predictions are estimates and not a substitute for medical advice.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
        }
    }
}

@Composable
fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        OutlinedButton(onClick = { if (value > range.first) onChange(value - 1) }) { Text("−") }
        Text("$value", Modifier.padding(horizontal = 12.dp), fontWeight = FontWeight.Bold)
        OutlinedButton(onClick = { if (value < range.last) onChange(value + 1) }) { Text("+") }
    }
}

// ───────────────────────── Sharing card ─────────────────────────

@Composable
fun ShareCard(state: AppState) {
    val data = state.data
    val clipboard = LocalClipboardManager.current
    var joining by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf("") }

    SectionCard("Share with partner") {
        when (data.syncRole) {
            "owner" -> {
                Text("Share code", fontSize = 12.sp)
                Text(
                    Sync.pretty(data.syncCode),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "On your partner's phone, open Settings > Share with partner > View partner's calendar and enter this code. " +
                        "They will only see period dates, predictions and Ramadan make-up days. Symptoms, moods and notes stay private.",
                    fontSize = 12.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(Sync.pretty(data.syncCode))) }) {
                        Text("Copy code")
                    }
                    OutlinedButton(onClick = { state.refreshSync() }) { Text("Sync now") }
                }
                TextButton(onClick = { state.stopSharing() }) { Text("Stop sharing") }
            }
            "viewer" -> {
                Text("Viewing a shared calendar", fontWeight = FontWeight.SemiBold)
                Text("Last updated: ${prettyTime(data.syncedAt)}", fontSize = 13.sp)
                Text("This phone refreshes automatically while the app is open.", fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { state.refreshSync() }) { Text("Refresh now") }
                    TextButton(onClick = { state.stopSharing() }) { Text("Stop viewing") }
                }
            }
            else -> {
                if (!SyncConfig.enabled) {
                    Text("Sharing isn't set up yet.", fontSize = 13.sp)
                } else {
                    Text(
                        "Let your partner see when your next period is expected, and when it should end.",
                        fontSize = 13.sp
                    )
                    Button(onClick = { state.startSharing() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Share my calendar")
                    }
                    OutlinedButton(onClick = { joining = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("View partner's calendar")
                    }
                }
            }
        }
        if (state.syncStatus.isNotEmpty()) {
            Text(state.syncStatus, fontSize = 13.sp)
        }
    }

    if (joining) {
        AlertDialog(
            onDismissRequest = { joining = false },
            title = { Text("Enter share code") },
            text = {
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { codeInput = it },
                    label = { Text("12-character code") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    state.joinAsViewer(codeInput)
                    joining = false
                }) { Text("Connect") }
            },
            dismissButton = { TextButton(onClick = { joining = false }) { Text("Cancel") } }
        )
    }
}

// ───────────────────────── Account & backup card ─────────────────────────

@Composable
fun AccountCard(state: AppState) {
    val session = state.session
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    SectionCard("Account & backup") {
        if (session != null) {
            Text("Signed in as", fontSize = 12.sp)
            Text(session.email, fontWeight = FontWeight.SemiBold)
            Text(
                "Your data is backed up online automatically after every change, including symptoms, moods and notes. " +
                    "On a new phone, just sign in and everything comes back.",
                fontSize = 12.sp
            )
            if (state.lastBackupAt.isNotEmpty()) {
                Text("Last backup: ${prettyTime(state.lastBackupAt)}", fontSize = 13.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { state.backupNow() }) { Text("Back up now") }
                OutlinedButton(onClick = { state.signOut() }) { Text("Sign out") }
            }
            TextButton(onClick = { state.deleteOnlineBackup() }) { Text("Delete my online backup") }
        } else if (!SyncConfig.enabled) {
            Text("Online accounts aren't set up yet.", fontSize = 13.sp)
        } else {
            Text(
                "Sign in to back up your data online. If you change phones, sign in again and everything comes back.",
                fontSize = 13.sp
            )
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password (at least 6 characters)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { state.signIn(email, password) },
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f)
                ) { Text("Sign in") }
                OutlinedButton(
                    onClick = { state.createAccount(email, password) },
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f)
                ) { Text("Create account") }
            }
        }
        if (state.accountStatus.isNotEmpty()) {
            Text(state.accountStatus, fontSize = 13.sp)
        }
    }

    val found = state.conflict
    if (found != null) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("Backup found") },
            text = {
                Text(
                    "This account already has a backup from ${prettyTime(found.updatedAt)}, " +
                        "and this phone also has its own data. Which one do you want to keep?"
                )
            },
            confirmButton = {
                TextButton(onClick = { state.resolveConflict(true) }) { Text("Use the online backup") }
            },
            dismissButton = {
                TextButton(onClick = { state.resolveConflict(false) }) { Text("Keep this phone's data") }
            }
        )
    }
}
