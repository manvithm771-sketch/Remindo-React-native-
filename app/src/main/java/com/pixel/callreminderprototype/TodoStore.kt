package com.pixel.callreminderprototype

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class TodoItem(
    val id: String,
    val title: String,
    val completed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val dueAt: Long? = null,
    val hasTime: Boolean = false
)

object TodoStore {
    private const val PREFS = "pixel_call_todos"
    private const val KEY_ITEMS = "items"
    private const val DATA_FILE = "todos"

    fun all(context: Context): MutableList<TodoItem> {
        // One-time migration from the previous SharedPreferences store.
        if (!DurableJsonStore.exists(context, DATA_FILE)) {
            val legacy = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_ITEMS, "[]") ?: "[]"
            if (legacy != "[]") DurableJsonStore.write(context, DATA_FILE, legacy)
        }
        val raw = DurableJsonStore.read(context, DATA_FILE, "[]")
        val result = mutableListOf<TodoItem>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val created = o.optLong("createdAt", System.currentTimeMillis())
                result.add(
                    TodoItem(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        completed = o.optBoolean("completed", false),
                        createdAt = created,
                        dueAt = if (o.has("dueAt") && !o.isNull("dueAt")) o.optLong("dueAt") else null,
                        hasTime = o.optBoolean("hasTime", false)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun saveAll(context: Context, items: List<TodoItem>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("completed", item.completed)
                put("createdAt", item.createdAt)
                if (item.dueAt != null) put("dueAt", item.dueAt)
                put("hasTime", item.hasTime)
            })
        }
        DurableJsonStore.write(context, DATA_FILE, array.toString())
    }

    fun scheduleAll(context: Context) {
        all(context).forEach { item ->
            if (item.hasTime && !item.completed) schedule(context, item) else cancel(context, item.id)
        }
    }

    fun schedule(context: Context, item: TodoItem) {
        val dueAt = item.dueAt ?: return
        if (!item.hasTime || item.completed || dueAt <= System.currentTimeMillis()) {
            cancel(context, item.id)
            return
        }
        val alarm = context.getSystemService(android.app.AlarmManager::class.java) ?: return
        val intent = android.content.Intent(context, TodoAlarmReceiver::class.java).apply {
            action = "com.pixel.callreminderprototype.TODO_${item.id}"
            putExtra("id", item.id)
        }
        val pending = android.app.PendingIntent.getBroadcast(
            context, item.id.hashCode(), intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                alarm.canScheduleExactAlarms()
            ) {
                alarm.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, dueAt, pending)
            } else {
                alarm.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, dueAt, pending)
            }
            android.util.Log.i("TodoStore", "Scheduled task notification id=${item.id} at=$dueAt")
        } catch (error: SecurityException) {
            android.util.Log.e("TodoStore", "Could not schedule task notification id=${item.id}", error)
        }
    }

    fun cancel(context: Context, id: String) {
        val intent = android.content.Intent(context, TodoAlarmReceiver::class.java)
            .setAction("com.pixel.callreminderprototype.TODO_$id")
        val pending = android.app.PendingIntent.getBroadcast(
            context, id.hashCode(), intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        context.getSystemService(android.app.AlarmManager::class.java)?.cancel(pending)
        pending.cancel()
    }

    fun add(context: Context, title: String, dueAt: Long? = null, hasTime: Boolean = false) {
        val trimmed = title.trim()
        if (trimmed.isBlank()) return
        val items = all(context)
        val now = System.currentTimeMillis()
        items.add(
            0,
            TodoItem(
                id = UUID.randomUUID().toString(),
                title = trimmed,
                completed = false,
                createdAt = now,
                dueAt = dueAt,
                hasTime = hasTime
            )
        )
        saveAll(context, items)
    }

    fun toggle(context: Context, id: String) {
        val items = all(context).map {
            if (it.id == id) it.copy(completed = !it.completed) else it
        }
        saveAll(context, items)
    }

    fun updateTitle(context: Context, id: String, title: String) {
        val trimmed = title.trim()
        if (trimmed.isBlank()) return
        val items = all(context).map {
            if (it.id == id) it.copy(title = trimmed) else it
        }
        saveAll(context, items)
    }

    fun delete(context: Context, id: String) {
        saveAll(context, all(context).filterNot { it.id == id })
    }

    fun clearCompleted(context: Context) {
        saveAll(context, all(context).filterNot { it.completed })
    }

    fun markCompleted(context: Context, id: String) {
        val items = all(context).map {
            if (it.id == id) it.copy(completed = true) else it
        }
        saveAll(context, items)
    }

    fun markMissed(context: Context, id: String) {
        val missedTime = System.currentTimeMillis() - 36 * 3600 * 1000L
        val items = all(context).map {
            if (it.id == id) {
                it.copy(
                    completed = false,
                    createdAt = missedTime,
                    dueAt = if (it.dueAt != null) missedTime else null
                )
            } else {
                it
            }
        }
        saveAll(context, items)
    }
}
