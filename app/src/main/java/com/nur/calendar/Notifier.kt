package com.nur.calendar

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * Local reminders for the prediction flow. Nothing leaves the phone:
 * a background check runs every few hours and shows at most one notification a day.
 */
object Notifier {
    const val CHANNEL = "period_reminders"
    const val ACTION_YES = "com.nur.calendar.ACTION_YES"
    const val ACTION_LATER = "com.nur.calendar.ACTION_LATER"
    const val ID_CONFIRM = 1001
    const val ID_SOON = 1002

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<ReminderWorker>(3, TimeUnit.HOURS).build()
        WorkManager.getInstance(ctx)
            .enqueueUniquePeriodicWork("period-check", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, "Period reminders", NotificationManager.IMPORTANCE_DEFAULT)
            ch.description = "Reminders to confirm your predicted period"
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun hasPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(ctx: Context): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(ctx, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun action(ctx: Context, act: String, code: Int): PendingIntent {
        val i = Intent(ctx, NotifyActionReceiver::class.java).setAction(act)
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    @SuppressLint("MissingPermission")
    private fun show(ctx: Context, id: Int, title: String, text: String, withButtons: Boolean) {
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
        if (withButtons) {
            b.addAction(0, "Yes, correct", action(ctx, ACTION_YES, 1))
            b.addAction(0, "Ask tomorrow", action(ctx, ACTION_LATER, 2))
        }
        NotificationManagerCompat.from(ctx).notify(id, b.build())
    }

    /** Called by the background worker. */
    fun check(ctx: Context) {
        val data = Store(ctx).load()
        if (data.syncRole == "viewer") return
        val now = LocalDateTime.now()
        if (now.hour < 9 || now.hour >= 21) return
        if (!hasPermission(ctx) || !NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
        ensureChannel(ctx)

        val today = now.toLocalDate()
        val fc = Forecast(data, today)
        val prefs = ctx.getSharedPreferences("nur_notify", Context.MODE_PRIVATE)
        val pending = fc.pendingStart
        if (pending != null) {
            val key = today.toString()
            if (prefs.getString("confirm", "") != key) {
                val end = pending.plusDays((fc.periodLength - 1).toLong())
                show(
                    ctx, ID_CONFIRM, "Was the prediction right?",
                    "Your period was predicted to start on $pending and last about ${fc.periodLength} days (until $end). Tap Yes if it started, or open the app to pick another date.",
                    true
                )
                prefs.edit().putString("confirm", key).apply()
            }
        } else {
            NotificationManagerCompat.from(ctx).cancel(ID_CONFIRM)
            val ns = fc.nextStart
            if (ns != null && ns == today.plusDays(1)) {
                val key = ns.toString()
                if (prefs.getString("soon", "") != key) {
                    show(ctx, ID_SOON, "Period expected tomorrow", "Your next period is predicted to start tomorrow ($ns).", false)
                    prefs.edit().putString("soon", key).apply()
                }
            }
        }
    }
}

class ReminderWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        try { Notifier.check(applicationContext) } catch (e: Exception) { /* try again next time */ }
        return Result.success()
    }
}

/** Handles the buttons on the confirmation notification. */
class NotifyActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store(context)
        val d = store.load()
        val today = LocalDate.now()
        val fc = Forecast(d, today)
        when (intent.action) {
            Notifier.ACTION_YES -> fc.pendingStart?.let { start ->
                val days = (0 until fc.periodLength).map { start.plusDays(it.toLong()) }
                store.save(d.copy(periodDays = d.periodDays + days, snoozeUntil = null))
            }
            Notifier.ACTION_LATER -> store.save(d.copy(snoozeUntil = today.plusDays(1)))
        }
        NotificationManagerCompat.from(context).cancel(Notifier.ID_CONFIRM)
    }
}
