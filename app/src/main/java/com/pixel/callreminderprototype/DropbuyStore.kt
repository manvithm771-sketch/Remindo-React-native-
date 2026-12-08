package com.pixel.callreminderprototype

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class DropbuyProduct(
    val id: String,
    val url: String,
    val title: String,
    val imageUrl: String,
    val currentPrice: String,
    val currency: String,
    val targetPrice: String,
    val createdAt: Long,
    val lastCheckedAt: Long = 0L,
    val alerted: Boolean = false,
    val lastCheckError: String = ""
)

object DropbuyStore {
    private const val DATA_FILE = "dropbuy-products"
    private const val UNIQUE_PERIODIC_WORK = "remindo-dropbuy-price-checks"
    private const val UNIQUE_INITIAL_WORK = "remindo-dropbuy-initial-check"
    const val CHECK_INTERVAL_HOURS = 6L

    fun all(context: Context): MutableList<DropbuyProduct> {
        val raw = DurableJsonStore.read(context, DATA_FILE, "[]")
        val result = mutableListOf<DropbuyProduct>()
        try {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").trim()
                val url = item.optString("url").trim()
                val title = item.optString("title").trim()
                val targetPrice = item.optString("targetPrice").trim()
                if (id.isBlank() || !isValidProductUrl(url) || title.isBlank()) continue
                if (targetPrice.toBigDecimalOrNull() == null || targetPrice.toBigDecimalOrNull()!! <= java.math.BigDecimal.ZERO) continue
                result.add(
                    DropbuyProduct(
                        id = id,
                        url = url,
                        title = title,
                        imageUrl = item.optString("imageUrl", ""),
                        currentPrice = item.optString("currentPrice", ""),
                        currency = item.optString("currency", ""),
                        targetPrice = targetPrice,
                        createdAt = item.optLong("createdAt", System.currentTimeMillis()),
                        lastCheckedAt = item.optLong("lastCheckedAt", 0L),
                        alerted = item.optBoolean("alerted", false),
                        lastCheckError = item.optString("lastCheckError", "")
                    )
                )
            }
        } catch (_: Exception) {
            // Keep the last committed file untouched if it cannot be parsed.
        }
        return result
    }

    fun replace(context: Context, raw: String): String {
        return try {
            val incoming = JSONArray(raw)
            val normalized = mutableListOf<DropbuyProduct>()
            for (index in 0 until incoming.length()) {
                val item = incoming.optJSONObject(index) ?: continue
                val id = item.optString("id").trim().take(120)
                val url = item.optString("url").trim().take(4096)
                val title = item.optString("title").trim().take(500)
                val targetPrice = item.optString("targetPrice").trim()
                val target = targetPrice.toBigDecimalOrNull()
                require(id.isNotBlank() && title.isNotBlank() && isValidProductUrl(url)) {
                    "A product needs a valid ID, title and web link."
                }
                require(target != null && target > java.math.BigDecimal.ZERO) {
                    "Each product needs a target price greater than zero."
                }
                val previous = all(context).firstOrNull { it.id == id }
                normalized.add(
                    DropbuyProduct(
                        id = id,
                        url = url,
                        title = title,
                        imageUrl = item.optString("imageUrl", "").take(4096),
                        currentPrice = item.optString("currentPrice", "").take(80),
                        currency = item.optString("currency", "").take(12),
                        targetPrice = target.stripTrailingZeros().toPlainString(),
                        createdAt = item.optLong("createdAt", System.currentTimeMillis()),
                        lastCheckedAt = previous?.lastCheckedAt ?: item.optLong("lastCheckedAt", 0L),
                        alerted = previous?.alerted ?: item.optBoolean("alerted", false),
                        lastCheckError = previous?.lastCheckError ?: item.optString("lastCheckError", "")
                    )
                )
            }
            val uniqueIds = normalized.map { it.id }.toSet()
            require(uniqueIds.size == normalized.size) { "Duplicate product IDs are not allowed." }
            save(context, normalized)
            schedule(context, normalized.isNotEmpty(), runImmediately = true)
            JSONArray().apply { normalized.forEach { put(it.toJson()) } }.toString()
        } catch (error: Exception) {
            JSONObject().put("error", error.message ?: "Unable to save Dropbuy products").toString()
        }
    }

    fun save(context: Context, items: List<DropbuyProduct>) {
        val array = JSONArray()
        items.forEach { array.put(it.toJson()) }
        DurableJsonStore.write(context, DATA_FILE, array.toString())
    }

    @Synchronized
    fun claimTargetAlert(
        context: Context,
        id: String,
        currentPrice: String,
        currency: String,
        checkedAt: Long
    ): Boolean {
        val items = all(context)
        val index = items.indexOfFirst { it.id == id }
        if (index < 0 || items[index].alerted) return false
        items[index] = items[index].copy(
            currentPrice = currentPrice,
            currency = currency.takeIf { it.isNotBlank() } ?: items[index].currency,
            lastCheckedAt = checkedAt,
            alerted = true,
            lastCheckError = ""
        )
        save(context, items)
        return true
    }

    fun updateChecked(
        context: Context,
        id: String,
        currentPrice: String?,
        checkedAt: Long,
        error: String? = null,
        reachedTarget: Boolean = false,
        currency: String? = null
    ): DropbuyProduct? {
        val items = all(context)
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return null
        val old = items[index]
        val updated = old.copy(
            currentPrice = currentPrice ?: old.currentPrice,
            currency = currency?.takeIf { it.isNotBlank() } ?: old.currency,
            lastCheckedAt = checkedAt,
            alerted = old.alerted || reachedTarget,
            lastCheckError = error.orEmpty()
        )
        items[index] = updated
        save(context, items)
        return updated
    }

    fun scheduleAll(context: Context) {
        schedule(context, all(context).isNotEmpty(), runImmediately = false)
    }

    private fun schedule(context: Context, hasProducts: Boolean, runImmediately: Boolean) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        if (!hasProducts) {
            workManager.cancelUniqueWork(UNIQUE_INITIAL_WORK)
            workManager.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val periodic = PeriodicWorkRequestBuilder<DropbuyPriceWorker>(
            CHECK_INTERVAL_HOURS,
            TimeUnit.HOURS,
            1L,
            TimeUnit.HOURS
        ).setConstraints(constraints).build()
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            periodic
        )
        if (runImmediately) {
            val initial = OneTimeWorkRequestBuilder<DropbuyPriceWorker>()
                .setConstraints(constraints)
                .build()
            workManager.enqueueUniqueWork(UNIQUE_INITIAL_WORK, ExistingWorkPolicy.REPLACE, initial)
        }
    }

    private fun isValidProductUrl(raw: String): Boolean {
        return try {
            val uri = android.net.Uri.parse(raw)
            (uri.scheme == "https" || uri.scheme == "http") &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo.isNullOrBlank() &&
                (uri.port == -1 || uri.port == 80 || uri.port == 443)
        } catch (_: Exception) {
            false
        }
    }

    private fun DropbuyProduct.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("url", url)
        put("title", title)
        put("imageUrl", imageUrl)
        put("currentPrice", currentPrice)
        put("currency", currency)
        put("targetPrice", targetPrice)
        put("createdAt", createdAt)
        put("lastCheckedAt", lastCheckedAt)
        put("alerted", alerted)
        put("lastCheckError", lastCheckError)
    }
}
