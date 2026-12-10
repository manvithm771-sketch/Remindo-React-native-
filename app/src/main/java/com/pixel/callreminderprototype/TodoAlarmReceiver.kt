package com.pixel.callreminderprototype

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Posts a one-time local notification when a timed To-do task becomes due.
 */
class TodoAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                TodoStore.scheduleAll(context)
                return
            }
        }

        val id = intent.getStringExtra("id") ?: return
        val item = TodoStore.all(context).firstOrNull { it.id == id } ?: return
        if (!item.hasTime || item.completed || item.dueAt == null) return
        if (item.dueAt > System.currentTimeMillis()) {
            TodoStore.schedule(context, item)
            return
        }

        ReminderNotification.show(
            context,
            item.title.ifBlank { "To-do task" },
            "Your task is due now.",
            "todo:$id"
        )
        Log.i("TodoAlarm", "Task notification delivered id=$id")
    }
}
