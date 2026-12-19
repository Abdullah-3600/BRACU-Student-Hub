package com.bracu.studenthub.feature

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.bracu.studenthub.MainActivity
import com.bracu.studenthub.R
import com.bracu.studenthub.StudentHubApp
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

@Serializable
data class Reminder(val key: String, val at: Long, val title: String, val text: String)

@Serializable
private data class ReminderCache(val owner: String, val reminders: List<Reminder>)

/** Keeps the last list of reminders (so they still fire offline) and which ones were already shown. */
object ReminderStore {
    private fun prefs(c: Context) = c.getSharedPreferences("reminder_prefs", Context.MODE_PRIVATE)

    fun save(c: Context, owner: String, list: List<Reminder>) {
        prefs(c).edit().putString("cache", Net.json.encodeToString(ReminderCache(owner, list))).apply()
    }

    fun load(c: Context, owner: String): List<Reminder> = try {
        val text = prefs(c).getString("cache", null)
        val cache = if (text == null) null else Net.json.decodeFromString<ReminderCache>(text)
        if (cache != null && cache.owner == owner) cache.reminders else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    fun sent(c: Context): MutableSet<String> = prefs(c).getStringSet("sent", emptySet())!!.toMutableSet()

    fun saveSent(c: Context, keys: Set<String>) {
        prefs(c).edit().putStringSet("sent", keys.toList().takeLast(300).toSet()).apply()
    }

    fun clear(c: Context) {
        prefs(c).edit().remove("cache").apply()
    }
}

object ReminderScheduler {
    private const val CHANNEL = "deadlines_exams"
    private const val PERIODIC = "reminder-sync"
    private const val NEXT = "reminder-next"

    fun isEnabled(c: Context): Boolean = c.getSharedPreferences("reminder_prefs", Context.MODE_PRIVATE).getBoolean("enabled", true)

    fun setEnabled(c: Context, on: Boolean) {
        c.getSharedPreferences("reminder_prefs", Context.MODE_PRIVATE).edit().putBoolean("enabled", on).apply()
        if (on) ensureScheduled(c) else cancel(c)
    }

    fun ensureChannel(c: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Deadlines and exams", NotificationManager.IMPORTANCE_DEFAULT)
            channel.description = "Reminders the evening before deadlines and exams, and the morning of an exam"
            c.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    /** Safe to call on every app start: refreshes the schedule every 6 hours and right now. */
    fun ensureScheduled(c: Context) {
        if (!isEnabled(c)) return
        ensureChannel(c)
        val wm = WorkManager.getInstance(c)
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<ReminderWorker>(6, TimeUnit.HOURS).build())
        wm.enqueueUniqueWork(NEXT, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ReminderWorker>().build())
    }

    fun scheduleNext(c: Context, atMillis: Long) {
        val delay = (atMillis - System.currentTimeMillis()).coerceAtLeast(0)
        WorkManager.getInstance(c).enqueueUniqueWork(
            NEXT,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build(),
        )
    }

    fun cancel(c: Context) {
        val wm = WorkManager.getInstance(c)
        wm.cancelUniqueWork(PERIODIC)
        wm.cancelUniqueWork(NEXT)
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val app = ctx as StudentHubApp
        if (!app.tokenStore.isLoggedIn || !ReminderScheduler.isEnabled(ctx)) return Result.success()
        val owner = app.tokenStore.email

        val fresh = fetchReminders(app)
        if (fresh != null) ReminderStore.save(ctx, owner, fresh)
        val reminders = fresh ?: ReminderStore.load(ctx, owner)

        val now = System.currentTimeMillis()
        val sent = ReminderStore.sent(ctx)
        reminders
            .filter { it.at <= now && now - it.at < TimeUnit.HOURS.toMillis(8) && it.key !in sent }
            .forEach {
                show(ctx, it)
                sent.add(it.key)
            }
        ReminderStore.saveSent(ctx, sent)

        reminders.filter { it.at > now }.minOfOrNull { it.at }?.let { ReminderScheduler.scheduleNext(ctx, it) }
        return Result.success()
    }

    /** null when the server could not be reached (the cached list is used instead). */
    private suspend fun fetchReminders(app: StudentHubApp): List<Reminder>? {
        val events = (Net.fetch<List<CalEvent>>(app, "GET", "/events") as? FOutcome.Ok)?.value ?: return null
        val slots = (Net.fetch<List<ExamSlot>>(app, "GET", "/me/exams") as? FOutcome.Ok)?.value.orEmpty()
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val out = mutableListOf<Reminder>()

        fun add(key: String, at: java.time.ZonedDateTime, title: String, text: String) {
            val millis = at.toInstant().toEpochMilli()
            if (millis > now - TimeUnit.HOURS.toMillis(8)) out.add(Reminder(key, millis, title, text))
        }

        for (e in events) {
            val at = try { OffsetDateTime.parse(e.eventDate).atZoneSameInstant(zone) } catch (ex: Exception) { continue }
            if (at.toInstant().toEpochMilli() < now) continue
            val eve = at.toLocalDate().minusDays(1).atTime(LocalTime.of(18, 0)).atZone(zone)
            val course = e.courseCode?.takeIf { it.isNotBlank() }?.let { "$it • " } ?: ""
            add("ev-${e.id}-eve", eve, "Due tomorrow: ${e.title}", course + ExamLogic.time(at.hour * 60 + at.minute))
        }

        val exams = ExamLogic.build(applicationContext, slots).visible
        for (x in exams) {
            val start = ExamLogic.startOf(x)?.atZone(zone) ?: continue
            if (start.toInstant().toEpochMilli() < now) continue
            val label = "${x.courseCode} ${ExamLogic.kindLabel(x.kind)} exam"
            val details = "${ExamLogic.time(x.startMin)} - ${ExamLogic.time(x.endMin)} • Room ${x.room}"
            add("ex-${x.id}-eve", start.toLocalDate().minusDays(1).atTime(LocalTime.of(18, 0)).atZone(zone), "Exam tomorrow: $label", details)
            var morning = start.toLocalDate().atTime(LocalTime.of(7, 0)).atZone(zone)
            if (java.time.Duration.between(morning, start).toMinutes() < 60) morning = start.minusMinutes(90)
            add("ex-${x.id}-am", morning, "Exam today: $label", "Starts at ${ExamLogic.time(x.startMin)} in room ${x.room}")
        }
        return out
    }

    private fun show(ctx: Context, r: Reminder) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ReminderScheduler.ensureChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, "deadlines_exams")
            .setSmallIcon(R.drawable.ic_schedule)
            .setContentTitle(r.title)
            .setContentText(r.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(r.text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(r.key.hashCode(), n)
        } catch (e: SecurityException) {
            // permission revoked between the check and the call: nothing to do
        }
    }
}
