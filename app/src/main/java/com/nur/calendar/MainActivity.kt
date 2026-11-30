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

    fun change(f: (AppData) -> AppData) {
        data = f(data)
        store.save(data)
    }

    fun setPeriodDay(d: LocalDate, on: Boolean) = change {
        it.copy(periodDays = if (on) it.periodDays + d else it.periodDays - d)
    }

    fun saveLog(d: LocalDate, log: DayLog) = change {
        it.copy(logs = if (log.isEmpty) it.logs - d else it.logs + (d to log))
    }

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
    LaunchedEffect(Unit) { state.checkUpdate(silent = true) }

    val tabs = listOf("Calendar" to "📅", "History" to "📈", "Settings" to "⚙️")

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
                0 -> CalendarScreen(state, openSettings = { tab = 2 })
                1 -> HistoryScreen(state)
                else -> SettingsScreen(state)
            }
        }
    }
}
