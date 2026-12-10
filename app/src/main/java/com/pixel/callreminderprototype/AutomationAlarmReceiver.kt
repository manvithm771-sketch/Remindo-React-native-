package com.pixel.callreminderprototype

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.util.Log

/**
 * Delivers one daily automation and immediately schedules its next occurrence.
 * Device boot, clock changes, time-zone changes and app updates rebuild all
 * enabled automation alarms from their saved local times.
 */
class AutomationAlarmReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_ID = "automation_id"
        private const val TAG = "DailyAutomation"
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                AutomationStore.scheduleAll(context)
                return
            }
        }

        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val item = AutomationStore.all(context).firstOrNull { it.id == id } ?: return
        if (!item.enabled) return

        // Schedule the next daily occurrence first so one failed action does
        // not silently stop the user's recurring automation.
        AutomationStore.schedule(context, item)

        when (item.type) {
            AutomationStore.TYPE_REMINDER -> deliverReminder(context, item)
            AutomationStore.TYPE_WEATHER -> {
                val pendingResult = goAsync()
                WeatherAlarmReceiver.fetchAndCall(
                    context,
                    item.city,
                    item.language,
                    pendingResult
                )
            }
            else -> Log.w(TAG, "Unknown automation type: ${item.type}")
        }
    }

    private fun buildSpokenMessage(item: AutomationItem): String {
        val title = item.title.trim()
        val detail = item.subtitle.trim()
        return when (item.category.lowercase()) {
            "auto" -> {
                val reminderText = detail.ifBlank { title }
                listOf(reminderText, "Believe in your efforts, move forward.")
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
            }
            "tablets" -> {
                val meal = item.mealTiming.trim()
                val tablet = title.ifBlank { "your tablet" }
                buildString {
                    append("It's time to take your tablet. ")
                    if (meal.isNotBlank()) {
                        append(meal)
                            .append(" ")
                    }
                    append("take ").append(tablet).append(" do not forget")
                    append(". Have a good day, and take care!")
                }
            }
            "hydration" -> {
                val quantity = title.ifBlank { detail }.trim()
                val amount = if (quantity.isBlank()) "some water" else "$quantity of water"
                "Leave your work for a moment and take a refreshing water break. " +
                    "Drink $amount. Then continue your work."
            }
            else -> listOf(title, "Don't push it to tomorrow; you can do it today.")
                .filter { it.isNotBlank() }
                .joinToString(" ")
        }
    }

    private fun deliverReminder(context: Context, item: AutomationItem) {
        val spoken = buildSpokenMessage(item)
        try {
            val handle = PhoneAccountHandle(
                ComponentName(context, ReminderConnectionService::class.java),
                "call_reminder_managed_account"
            )
            val extras = android.os.Bundle().apply {
                putString(ReminderConnectionService.EXTRA_REMINDER_TITLE, item.title)
                putString(
                    ReminderConnectionService.EXTRA_CALLER_NAME,
                    when (item.category.lowercase()) {
                        "tablets" -> "Tablet"
                        "hydration" -> "Water"
                        else -> item.title.trim().ifBlank { "Reminder" }
                    }
                )
                putString(ReminderConnectionService.EXTRA_SPEECH_LANGUAGE, "en")
                putString(ReminderConnectionService.EXTRA_SPOKEN_MESSAGE, spoken)
            }
            ReminderNotification.show(
                context,
                item.title,
                spoken,
                "automation:${item.id}"
            )
            context.getSystemService(TelecomManager::class.java)
                .addNewIncomingCall(handle, extras)
            Log.i(TAG, "Daily reminder call requested: ${item.title}")
        } catch (error: Exception) {
            Log.e(TAG, "Could not request daily reminder call", error)
        }
    }
}
