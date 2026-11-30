package com.nur.calendar

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.concurrent.thread

class AppState(private val context: Context) {
    private val store = Store(context)

    var data by mutableStateOf(store.load())
        private set

    // In-app update state
    var update by mutableStateOf<Updater.Release?>(null)
    var updateStatus by mutableStateOf("")
    var downloading by mutableStateOf(false)
    var progress by mutableStateOf(0f)

    // Sharing state
    var syncStatus by mutableStateOf("")

    // Backup state (kept in memory only, so saving it never triggers another backup)
    var backupStatus by mutableStateOf("")
    var lastBackupAt by mutableStateOf("")

    private var pushScheduled = false

    fun change(f: (AppData) -> AppData) {
        data = f(data)
        store.save(data)
        schedulePush()
    }

    fun setPeriodDay(d: LocalDate, on: Boolean) = change {
        it.copy(periodDays = if (on) it.periodDays + d else it.periodDays - d)
    }

    /** Logs [len] period days starting on [start] (used when confirming a prediction). */
    fun logPeriod(start: LocalDate, len: Int) = change {
        val days = (0 until len).map { n -> start.plusDays(n.toLong()) }
        it.copy(periodDays = it.periodDays + days, snoozeUntil = null)
    }

    fun snoozeUntil(d: LocalDate) = change { it.copy(snoozeUntil = d) }

    fun saveLog(d: LocalDate, log: DayLog) = change {
        it.copy(logs = if (log.isEmpty) it.logs - d else it.logs + (d to log))
    }

    fun addRamadan(start: LocalDate, end: LocalDate) = change {
        it.copy(ramadans = (it.ramadans + Ramadan(start, end)).sortedBy { r -> r.start })
    }

    fun removeRamadan(r: Ramadan) = change { it.copy(ramadans = it.ramadans - r) }

    fun setMadeUp(r: Ramadan, n: Int) = change {
        it.copy(ramadans = it.ramadans.map { x -> if (x == r) x.copy(madeUp = n) else x })
    }

    // ───────── Sharing ─────────

    private fun schedulePush() {
        if (!SyncConfig.enabled) return
        val d = data
        val share = d.syncRole == "owner"
        val backup = d.backupCode.isNotEmpty() && d.syncRole != "viewer"
        if (!share && !backup) return
        synchronized(this) {
            if (pushScheduled) return
            pushScheduled = true
        }
        thread {
            Thread.sleep(2000)
            synchronized(this) { pushScheduled = false }
            pushNow()
            pushBackupNow()
        }
    }

    private fun pushBackupNow() {
        val d = data
        if (d.backupCode.isEmpty() || d.syncRole == "viewer" || !SyncConfig.enabled) return
        try {
            Sync.pushBackup(d.backupCode, d)
            lastBackupAt = java.time.OffsetDateTime.now().toString()
            backupStatus = "Backup is up to date"
        } catch (e: Exception) {
            backupStatus = "Couldn't reach the server. It will retry on the next change."
        }
    }

    fun backupNow() {
        if (data.backupCode.isEmpty()) return
        backupStatus = "Backing up…"
        thread { pushBackupNow() }
    }

    fun startBackup() {
        if (!SyncConfig.enabled) {
            backupStatus = "Backup isn't set up yet."
            return
        }
        change { it.copy(backupCode = Sync.newCode()) }
        backupNow()
    }

    fun stopBackup() {
        val d = data
        if (d.backupCode.isNotEmpty() && SyncConfig.enabled) {
            thread {
                try {
                    Sync.deleteBackup(d.backupCode)
                } catch (e: Exception) {
                    // best effort
                }
            }
        }
        change { it.copy(backupCode = "") }
        lastBackupAt = ""
        backupStatus = ""
    }

    /** Replaces everything on this phone with the backup stored under [input]. */
    fun restoreBackup(input: String) {
        val code = Sync.normalize(input)
        if (!SyncConfig.enabled) {
            backupStatus = "Backup isn't set up yet."
            return
        }
        if (code.length != 12) {
            backupStatus = "The recovery code has 12 characters."
            return
        }
        backupStatus = "Restoring…"
        thread {
            try {
                val r = Sync.pullBackup(code)
                if (r == null) {
                    backupStatus = "Recovery code not found. Please check it and try again."
                } else {
                    change { r.data.copy(backupCode = code) }
                    backupStatus = "Restored. Your data is back on this phone."
                }
            } catch (e: Exception) {
                backupStatus = "Couldn't connect. Check the internet and try again."
            }
        }
    }

    private fun pushNow() {
        val d = data
        if (d.syncRole != "owner" || d.syncCode.isEmpty()) return
        try {
            Sync.push(d.syncCode, d)
            syncStatus = "Shared · up to date"
        } catch (e: Exception) {
            syncStatus = "Couldn't reach the server. It will retry on the next change."
        }
    }

    /** Owner: upload now. Viewer: download now. */
    fun refreshSync() {
        val d = data
        if (!SyncConfig.enabled || d.syncCode.isEmpty()) return
        thread {
            try {
                if (d.syncRole == "viewer") {
                    val r = Sync.pull(d.syncCode)
                    if (r == null) {
                        syncStatus = "Share code not found."
                    } else {
                        change {
                            it.copy(
                                periodDays = r.periodDays,
                                cycleLength = r.cycle,
                                periodLength = r.plen,
                                ramadans = r.ramadans,
                                syncedAt = r.updatedAt
                            )
                        }
                        syncStatus = "Up to date"
                    }
                } else if (d.syncRole == "owner") {
                    pushNow()
                }
            } catch (e: Exception) {
                syncStatus = "Couldn't connect. Check the internet and try again."
            }
        }
    }

    fun startSharing() {
        if (!SyncConfig.enabled) {
            syncStatus = "Sharing isn't set up yet."
            return
        }
        change { it.copy(syncCode = Sync.newCode(), syncRole = "owner") }
        syncStatus = "Uploading…"
        refreshSync()
    }

    fun joinAsViewer(input: String) {
        val code = Sync.normalize(input)
        if (!SyncConfig.enabled) {
            syncStatus = "Sharing isn't set up yet."
            return
        }
        if (code.length != 12) {
            syncStatus = "The share code has 12 characters."
            return
        }
        syncStatus = "Connecting…"
        thread {
            try {
                val r = Sync.pull(code)
                if (r == null) {
                    syncStatus = "Code not found. Please check it and try again."
                } else {
                    change {
                        AppData(
                            periodDays = r.periodDays,
                            cycleLength = r.cycle,
                            periodLength = r.plen,
                            ramadans = r.ramadans,
                            mondayFirst = it.mondayFirst,
                            syncCode = code,
                            syncRole = "viewer",
                            syncedAt = r.updatedAt
                        )
                    }
                    syncStatus = "Connected"
                }
            } catch (e: Exception) {
                syncStatus = "Couldn't connect. Check the internet and try again."
            }
        }
    }

    fun stopSharing() {
        val d = data
        if (d.syncRole == "owner" && d.syncCode.isNotEmpty() && SyncConfig.enabled) {
            thread {
                try {
                    Sync.delete(d.syncCode)
                } catch (e: Exception) {
                    // best effort
                }
            }
        }
        change {
            if (it.syncRole == "viewer") AppData(mondayFirst = it.mondayFirst)
            else it.copy(syncCode = "", syncRole = "", syncedAt = "")
        }
        syncStatus = ""
    }

    // ───────── In-app update ─────────

    fun checkUpdate(silent: Boolean) {
        if (!silent) updateStatus = "Checking…"
        thread {
            try {
                val r = Updater.fetchLatest()
                if (r != null && r.build > BuildConfig.VERSION_CODE) {
                    update = r
                    if (!silent) updateStatus = "A new version is available."
                } else {
                    update = null
                    if (!silent) updateStatus = "You're up to date."
                }
            } catch (e: Exception) {
                if (!silent) updateStatus = "Couldn't check for updates. Please check your internet connection."
            }
        }
    }

    fun downloadAndInstall(activityContext: Context) {
        val r = update ?: return
        if (!context.packageManager.canRequestPackageInstalls()) {
            updateStatus = "Please allow \"Install unknown apps\" for Nur Calendar, then come back and tap Update now."
            activityContext.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            )
            return
        }
        downloading = true
        progress = 0f
        updateStatus = "Downloading…"
        thread {
            try {
                val f = Updater.download(context, r.apkUrl) { progress = it }
                downloading = false
                updateStatus = "Opening installer…"
                Updater.install(context, f)
            } catch (e: Exception) {
                downloading = false
                updateStatus = "Download failed. Please try again."
            }
        }
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state = AppState(applicationContext)
        setContent {
            NurTheme {
                NurApp(state)
            }
        }
    }
}

@Composable
fun NurApp(state: AppState) {
    var tab by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        state.checkUpdate(silent = true)
        state.refreshSync()
        state.backupNow()
    }
    // A viewer phone refreshes itself every minute while the app is open.
    LaunchedEffect(state.data.syncRole) {
        while (state.data.syncRole == "viewer") {
            delay(60_000)
            state.refreshSync()
        }
    }

    val tabs = listOf("Calendar" to "📅", "Ramadan" to "🌙", "History" to "📈", "Settings" to "⚙️")

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Text(icon) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> CalendarScreen(state, openSettings = { tab = 3 })
                1 -> RamadanScreen(state)
                2 -> HistoryScreen(state)
                else -> SettingsScreen(state)
            }
        }
    }
}
