package com.haebi.focuslock.data

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.haebi.focuslock.MainActivity
import com.haebi.focuslock.ui.hasNotificationAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val COMPLETE_FOCUS_ACTION = "com.haebi.focuslock.action.COMPLETE_FOCUS"

internal object FocusCompletionAlarm {
    const val CHANNEL = "focuslock_focus_completion"

    fun schedule(context: Context, session: FocusSessionEntity) {
        val deadline = FocusTiming.completionDeadlineMillis(session)
        if (deadline == null) {
            cancel(context, session.id)
            return
        }
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val operation = alarmIntent(context, session.id, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        // Android may defer inexact alarms, including during battery saving.
        manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, operation)
    }

    fun cancel(context: Context, sessionId: String) {
        val operation = alarmIntent(context, sessionId, PendingIntent.FLAG_NO_CREATE) ?: return
        context.getSystemService(AlarmManager::class.java)?.cancel(operation)
        operation.cancel()
    }

    fun ensureChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, "집중 타이머 완료", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    fun notificationsAllowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return hasNotificationAccess(context) && manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun alarmIntent(context: Context, sessionId: String, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, FocusCompletionReceiver::class.java)
                .setAction(COMPLETE_FOCUS_ACTION)
                .setData(Uri.Builder().scheme("focuslock").authority("focus-completion").appendPath(sessionId).build()),
            flags or PendingIntent.FLAG_IMMUTABLE
        )

    fun postCompletion(context: Context, sessionId: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!notificationsAllowed(context)) return
        try {
            ensureChannel(context)
            val openApp = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE
            )
            val notification = Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("집중 시간이 끝났어요")
                .setContentText("FocusLock에서 집중 기록을 확인할 수 있어요.")
                .setContentIntent(openApp)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build()
            manager.notify(sessionId, 1, notification)
        } catch (_: SecurityException) {
            // The ability to post can change while the alarm is being processed.
        }
    }
}

internal class FocusCompletionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != COMPLETE_FOCUS_ACTION) return
        val id = intent.data?.lastPathSegment ?: return
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val result = FocusSessionStore.onDevice(app).finish(id, onlyIfDue = true)
                if (result?.newlyFinished == true) FocusCompletionAlarm.postCompletion(app, id)
            } catch (error: RuntimeException) {
                Log.w("FocusCompletion", "Could not complete the focus session in background.", error)
            } finally {
                pending.finish()
            }
        }
    }
}
